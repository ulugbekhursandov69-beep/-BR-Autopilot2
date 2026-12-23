package com.brautopilot.app.core.vision

import android.graphics.BitmapFactory
import com.brautopilot.app.core.model.ScreenFrame
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import kotlin.coroutines.resume

data class LocalOcrSnapshot(
    val frameId: Long = 0L,
    val processedAtMs: Long = 0L,
    val text: String = "",
    val blockCount: Int = 0,
    val error: String? = null,
    val russianOcrReady: Boolean = false,
    val warning: String? = null
) {
    val succeeded: Boolean get() = frameId > 0L && error == null
}

/** Bundled Latin OCR plus offline Russian Tesseract OCR; results are cached per frame. */
class LocalScreenVision(filesDir: File) : Closeable {
    private val latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val russianRecognizer = RussianTesseractOcr(filesDir)
    private val mutex = Mutex()
    private var cached: LocalOcrSnapshot? = null
    private val _latest = MutableStateFlow<LocalOcrSnapshot?>(null)
    val latest: StateFlow<LocalOcrSnapshot?> = _latest.asStateFlow()

    suspend fun recognize(frame: ScreenFrame): LocalOcrSnapshot = mutex.withLock {
        cached?.takeIf { it.frameId == frame.frameId }?.let { return@withLock it }
        val bitmap = BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size)
        val snapshot = if (bitmap == null) {
            LocalOcrSnapshot(
                frameId = frame.frameId,
                processedAtMs = System.currentTimeMillis(),
                error = "Не удалось декодировать JPEG кадра."
            )
        } else {
            try {
                val image = InputImage.fromBitmap(bitmap, 0)
                val latin = attempt { recognizeWith(latinRecognizer, image) }
                val russian = attempt {
                    withContext(Dispatchers.IO) { russianRecognizer.recognize(bitmap) }
                }
                val latinText = latin.getOrNull()?.text?.trim().orEmpty()
                val russianText = russian.getOrNull().orEmpty()
                val allText = listOf(latinText, russianText)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString("\\n")
                val failure = latin.exceptionOrNull()
                LocalOcrSnapshot(
                    frameId = frame.frameId,
                    processedAtMs = System.currentTimeMillis(),
                    text = allText,
                    blockCount = (latin.getOrNull()?.textBlocks?.size ?: 0) +
                        russianText.lineSequence().count { it.isNotBlank() },
                    error = if (failure != null && russian.isFailure) {
                        "${failure.javaClass.simpleName}: ${failure.message.orEmpty()}"
                    } else null,
                    russianOcrReady = russian.isSuccess,
                    warning = russian.exceptionOrNull()?.let {
                        "Русский Tesseract OCR пока недоступен: ${it.message ?: it.javaClass.simpleName}. Русский текст может анализировать VLM."
                    }
                )
            } finally {
                bitmap.recycle()
            }
        }
        cached = snapshot
        _latest.value = snapshot
        snapshot
    }

    private suspend fun <T> attempt(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Throwable) {
        Result.failure(error)
    }

    private suspend fun recognizeWith(recognizer: TextRecognizer, image: InputImage) =
        suspendCancellableCoroutine<com.google.mlkit.vision.text.Text> { continuation ->
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (continuation.isActive) continuation.resume(result)
                }
                .addOnFailureListener { error ->
                    if (continuation.isActive) continuation.resumeWith(Result.failure(error))
                }
        }

    override fun close() {
        latinRecognizer.close()
        russianRecognizer.close()
        cached = null
        _latest.value = null
    }
}
