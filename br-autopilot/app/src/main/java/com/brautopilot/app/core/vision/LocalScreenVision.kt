package com.brautopilot.app.core.vision

import android.graphics.BitmapFactory
import com.brautopilot.app.core.model.ScreenFrame
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import kotlin.coroutines.resume

/**
 * Fully on-device OCR. ML Kit's Latin recognizer is bundled in the APK and does not
 * require Google Play services, a network connection, or an API key.
 *
 * Scope is deliberately explicit: this recognizer is for Latin text and digits;
 * it is NOT a Cyrillic/Russian OCR model and must not be presented as one.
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
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    private val mutex = Mutex()

    suspend fun recognize(frame: ScreenFrame): LocalOcrSnapshot = mutex.withLock {
        val bitmap = BitmapFactory.decodeByteArray(frame.jpegBytes, 0, frame.jpegBytes.size)
            ?: return@withLock LocalOcrSnapshot(
                frameId = frame.frameId,
                processedAtMs = System.currentTimeMillis(),
                error = "Не удалось декодировать JPEG кадра."
            )
        try {
            val image = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine { continuation ->
                recognizer.process(image)
                    .addOnSuccessListener { result ->
                        if (continuation.isActive) {
                            continuation.resume(
                                LocalOcrSnapshot(
                                    frameId = frame.frameId,
                                    processedAtMs = System.currentTimeMillis(),
                                    text = result.text,
                                    blockCount = result.textBlocks.size
                                )
                            )
                        }
                    }
                    .addOnFailureListener { error ->
                        if (continuation.isActive) {
                            continuation.resume(
                                LocalOcrSnapshot(
                                    frameId = frame.frameId,
                                    processedAtMs = System.currentTimeMillis(),
                                    error = "${error.javaClass.simpleName}: ${error.message.orEmpty()}"
                                )
                            )
                        }
                    }
            }
        } finally {
            bitmap.recycle()
        }
    }

    override fun close() {
        recognizer.close()
    }
}
