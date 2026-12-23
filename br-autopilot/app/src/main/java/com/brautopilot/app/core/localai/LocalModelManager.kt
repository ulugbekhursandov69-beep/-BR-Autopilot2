package com.brautopilot.app.core.localai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

enum class ModelState { MISSING, DOWNLOADING, VERIFYING, READY, FAILED }

data class ModelDownloadStatus(
    val state: ModelState = ModelState.MISSING,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = LocalModelManager.MODEL_SIZE_BYTES,
    val message: String = "Локальная модель ещё не загружена."
) {
    val progress: Float
        get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

class LocalModelManager(private val filesDir: File) {
    private val modelFile = File(File(filesDir, "models"), MODEL_FILE_NAME)
    private val partialFile = File(File(filesDir, "models"), "$MODEL_FILE_NAME.part")
    private val _status = MutableStateFlow(ModelDownloadStatus())
    val status: StateFlow<ModelDownloadStatus> = _status.asStateFlow()

    suspend fun ensureModel(): File = withContext(Dispatchers.IO) {
        modelFile.parentFile?.mkdirs()
        if (modelFile.isFile && modelFile.length() == MODEL_SIZE_BYTES &&
            sha256(modelFile).equals(MODEL_SHA256, ignoreCase = true)
        ) {
            _status.value = ModelDownloadStatus(ModelState.READY, MODEL_SIZE_BYTES, MODEL_SIZE_BYTES, "Модель проверена.")
            return@withContext modelFile
        }
        if (modelFile.exists()) modelFile.delete()

        var downloaded = if (partialFile.isFile) partialFile.length() else 0L
        if (downloaded > MODEL_SIZE_BYTES) {
            partialFile.delete()
            downloaded = 0L
        }
        _status.value = ModelDownloadStatus(ModelState.DOWNLOADING, downloaded, MODEL_SIZE_BYTES, "Загрузка SmolVLM2-500M…")

        val connection = (URL(MODEL_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 60_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "BR-Autopilot-LocalAI/3.0")
            if (downloaded > 0L) setRequestProperty("Range", "bytes=$downloaded-")
        }
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw IllegalStateException("Сервер модели вернул HTTP $code.")
            }
            val append = code == HttpURLConnection.HTTP_PARTIAL && downloaded > 0L
            if (!append) downloaded = 0L
            FileOutputStream(partialFile, append).use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                    var lastPublish = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        downloaded += count
                        if (downloaded - lastPublish >= 1_048_576L) {
                            _status.value = ModelDownloadStatus(
                                ModelState.DOWNLOADING, downloaded, MODEL_SIZE_BYTES,
                                "Загружено ${downloaded / 1_048_576} / ${MODEL_SIZE_BYTES / 1_048_576} МБ"
                            )
                            lastPublish = downloaded
                        }
                    }
                    output.fd.sync()
                }
            }
        } finally {
            connection.disconnect()
        }

        if (partialFile.length() != MODEL_SIZE_BYTES) {
            _status.value = ModelDownloadStatus(ModelState.FAILED, partialFile.length(), MODEL_SIZE_BYTES, "Размер модели не совпал. Частичная загрузка сохранена.")
            throw IllegalStateException("Неполная модель: ${partialFile.length()} из $MODEL_SIZE_BYTES байт.")
        }
        _status.value = ModelDownloadStatus(ModelState.VERIFYING, MODEL_SIZE_BYTES, MODEL_SIZE_BYTES, "Проверка SHA-256…")
        val actualHash = sha256(partialFile)
        if (!actualHash.equals(MODEL_SHA256, ignoreCase = true)) {
            partialFile.delete()
            _status.value = ModelDownloadStatus(ModelState.FAILED, 0L, MODEL_SIZE_BYTES, "SHA-256 не совпал. Файл удалён.")
            throw SecurityException("Контрольная сумма модели не совпала.")
        }
        if (!partialFile.renameTo(modelFile)) {
            partialFile.copyTo(modelFile, overwrite = true)
            partialFile.delete()
        }
        _status.value = ModelDownloadStatus(ModelState.READY, MODEL_SIZE_BYTES, MODEL_SIZE_BYTES, "SmolVLM2-500M загружена и проверена.")
        modelFile
    }

    fun readyFile(): File? = modelFile.takeIf { it.isFile && it.length() == MODEL_SIZE_BYTES }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        const val MODEL_FILE_NAME = "SmolVLM2-500M.litertlm"
        const val MODEL_SIZE_BYTES = 363_085_824L
        const val MODEL_SHA256 = "7b432bbc0a5c54ba15ecb2f039a7711c1cfb1fe38badec01397a076b5043f74e"
        const val MODEL_URL = "https://huggingface.co/litert-community/SmolVLM2-500M/resolve/307bf6d/SmolVLM2-500M.litertlm"
    }
}
