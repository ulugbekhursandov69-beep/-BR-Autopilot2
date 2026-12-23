package com.brautopilot.app.core.vision

import android.graphics.BitmapFactory
import com.brautopilot.app.core.model.ScreenFrame
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import kotlin.coroutines.resume

/**
 * Bundled, on-device Latin OCR for digits and Latin labels. This is not a Cyrillic OCR model.
 * A single-frame cache lets the diagnostics collector and local agent share one OCR pass.
 */
data class LocalOcrSnapshot(
    val frameId: Long = 0L,
    val processedAtMs: Long = 0L,
    val text: String = "",
    val blockCount: Int = 0,
    val error: String? = null
) {
    val succeeded: Boolean get() = frameId > 0L && error == null
}

class LocalScreenVision : Closeable {
    private val latinRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val cyrillicRecognizer = TextRecognition.getClient(CyrillicTextRecognizerOptions.Builder().build())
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
                val latin = runCatching { recognizeWith(latinRecognizer, image) }
                val cyrillic = runCatching { recognizeWith(cyrillicRecognizer, image) }
                val successful = listOfNotNull(latin.getOrNull(), cyrillic.getOrNull())
                if (successful.isEmpty()) {
                    val error = latin.exceptionOrNull() ?: cyrillic.exceptionOrNull()
                    LocalOcrSnapshot(
                        frameId = frame.frameId,
                        processedAtMs = System.currentTimeMillis(),
                        error = "${error?.javaClass?.simpleName}: ${error?.message.orEmpty()}"
                    )
                } else {
                    val combinedText = successful.map { it.text.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\\n")
                    LocalOcrSnapshot(
                        frameId = frame.frameId,
                        processedAtMs = System.currentTimeMillis(),
                        text = combinedText,
                        blockCount = successful.sumOf { it.textBlocks.size }
                    )
                }
            } finally {
                bitmap.recycle()
            }
        }
        cached = snapshot
        _latest.value = snapshot
        snapshot
    }


    private suspend fun recognizeWith(recognizer: TextRecognizer, image: InputImage): Text =
        suspendCancellableCoroutine { continuation ->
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
        cyrillicRecognizer.close()
        cached = null
        _latest.value = null
    }
}
