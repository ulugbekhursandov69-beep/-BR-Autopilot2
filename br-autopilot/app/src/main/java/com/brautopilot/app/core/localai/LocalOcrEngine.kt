package com.brautopilot.app.core.localai

import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/** Offline bundled Latin OCR for digits and Latin UI labels; Cyrillic remains handled by the VLM. */
class LocalOcrEngine {
    private val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    suspend fun recognize(jpeg: ByteArray): String = withContext(Dispatchers.Default) {
        val bitmap = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) ?: return@withContext ""
        try {
            val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
            result.textBlocks.joinToString("\n") { block ->
                block.lines.joinToString(" ") { it.text }
            }.take(2_000)
        } finally {
            bitmap.recycle()
        }
    }

    fun close() = recognizer.close()
}
