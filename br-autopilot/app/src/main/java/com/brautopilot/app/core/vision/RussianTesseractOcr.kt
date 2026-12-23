package com.brautopilot.app.core.vision

import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Offline Russian OCR backed by Tesseract 5.5.1. The Apache-2.0 rus fast model
 * is downloaded once, pinned to a repository commit and verified by SHA-256.
 */
class RussianTesseractOcr(private val filesDir: File) : AutoCloseable {
    private val root = File(filesDir, "tesseract")
    private val tessdata = File(root, "tessdata")
    private val model = File(tessdata, "rus.traineddata")
    private val partial = File(tessdata, "rus.traineddata.part")
    private var api: TessBaseAPI? = null
    private var retryAfterMs = 0L

    suspend fun recognize(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val active = api ?: initialize()
        active.setImage(bitmap)
        active.getUTF8Text().orEmpty().trim()
    }

    private suspend fun initialize(): TessBaseAPI {
        val now = System.currentTimeMillis()
        check(now >= retryAfterMs) { "Русская OCR-модель временно недоступна; повторная попытка позже." }
        tessdata.mkdirs()
        if (!model.isFile || sha256(model) != MODEL_SHA256) {
            model.delete()
            downloadModel()
        }
        val candidate = TessBaseAPI()
        if (!candidate.init(root.absolutePath, "rus", TessBaseAPI.OEM_LSTM_ONLY)) {
            candidate.recycle()
            retryAfterMs = System.currentTimeMillis() + RETRY_DELAY_MS
            throw IllegalStateException("Tesseract не смог загрузить русскую языковую модель.")
        }
        api = candidate
        return candidate
    }

    private suspend fun downloadModel() = withContext(Dispatchers.IO) {
        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "BR-Autopilot-LocalOCR/3.0")
        }
        try {
            check(connection.responseCode == HttpURLConnection.HTTP_OK) {
                "Сервер русской OCR-модели вернул HTTP ${connection.responseCode}."
            }
            FileOutputStream(partial).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        check(total <= MAX_MODEL_BYTES) { "Файл русской OCR-модели неожиданно велик." }
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
        } catch (error: Throwable) {
            retryAfterMs = System.currentTimeMillis() + RETRY_DELAY_MS
            throw error
        } finally {
            connection.disconnect()
        }
        if (sha256(partial) != MODEL_SHA256) {
            partial.delete()
            retryAfterMs = System.currentTimeMillis() + RETRY_DELAY_MS
            throw SecurityException("SHA-256 русской OCR-модели не совпал.")
        }
        if (!partial.renameTo(model)) {
            partial.copyTo(model, overwrite = true)
            partial.delete()
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    override fun close() {
        api?.recycle()
        api = null
    }

    companion object {
        private const val MODEL_URL =
            "https://huggingface.co/lm-kit/tessdata-fast/resolve/83ff76b97461395f257255720bf7f3957606dbb5/rus.traineddata"
        private const val MODEL_SHA256 = "e16e5e036cce1d9ec2b00063cf8b54472625b9e14d893a169e2b0dedeb4df225"
        private const val MAX_MODEL_BYTES = 8L * 1024L * 1024L
        private const val RETRY_DELAY_MS = 30_000L
    }
}
