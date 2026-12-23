package com.brautopilot.app.core.localai

import android.os.StatFs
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

enum class LocalModelProfile(
    val title: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val revision: String,
    val description: String
) {
    QWEN2_VL_2B(
        title = "Qwen2-VL-2B · максимум качества · 1,78 ГБ",
        fileName = "Qwen2-VL-2B.litertlm",
        sizeBytes = 1_783_424_544L,
        sha256 = "cf481776bcb16fe539a38c924a67fc213bb5ee55e6fa600729f060e64849066b",
        revision = "98723e7d59acce5f56befd5c25164510e1fe790a",
        description = "Мультиязычная VLM 2B, анализ изображения и OCR; нагрузка на RAM/CPU выше."
    ),
    SMOLVLM2_500M(
        title = "SmolVLM2-500M · облегчённая · 363 МБ",
        fileName = "SmolVLM2-500M.litertlm",
        sizeBytes = 363_085_824L,
        sha256 = "7b432bbc0a5c54ba15ecb2f039a7711c1cfb1fe38badec01397a076b5043f74e",
        revision = "307bf6d",
        description = "Компактная VLM; ниже требования к памяти, но заметно слабее рассуждает."
    );

    val downloadUrl: String
        get() = "https://huggingface.co/litert-community/${if (this == QWEN2_VL_2B) "Qwen2-VL-2B" else "SmolVLM2-500M"}/resolve/$revision/$fileName"
}

enum class ModelState { MISSING, DOWNLOADING, VERIFYING, READY, FAILED }

data class ModelDownloadStatus(
    val profile: LocalModelProfile = LocalModelProfile.SMOLVLM2_500M,
    val state: ModelState = ModelState.MISSING,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = profile.sizeBytes,
    val message: String = "Локальная модель ещё не загружена."
) {
    val progress: Float
        get() = if (totalBytes <= 0L) 0f else (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
}

class LocalModelManager(private val filesDir: File) {
    @Volatile private var selectedProfile: LocalModelProfile = LocalModelProfile.SMOLVLM2_500M
    private fun modelFile(profile: LocalModelProfile) = File(File(filesDir, "models"), profile.fileName)
    private fun partialFile(profile: LocalModelProfile) = File(File(filesDir, "models"), "${profile.fileName}.part")

    private val _status = MutableStateFlow(ModelDownloadStatus())
    val status: StateFlow<ModelDownloadStatus> = _status.asStateFlow()

    fun currentProfile(): LocalModelProfile = selectedProfile

    @Synchronized
    fun selectProfile(profile: LocalModelProfile): Result<Unit> {
        if (_status.value.state == ModelState.DOWNLOADING || _status.value.state == ModelState.VERIFYING) {
            return Result.failure(IllegalStateException("Дождись завершения загрузки модели."))
        }
        selectedProfile = profile
        val file = modelFile(profile)
        _status.value = if (file.isFile && file.length() == profile.sizeBytes) {
            ModelDownloadStatus(profile, ModelState.MISSING, 0L, profile.sizeBytes, "Файл выбранной модели найден; требуется проверка SHA-256 и запуск.")
        } else {
            ModelDownloadStatus(profile, ModelState.MISSING, 0L, profile.sizeBytes, "Выбрана модель: ${profile.title}.")
        }
        return Result.success(Unit)
    }

    suspend fun ensureModel(): File = withContext(Dispatchers.IO) {
        val profile = selectedProfile
        val target = modelFile(profile)
        val partial = partialFile(profile)
        target.parentFile?.mkdirs()
        val requiredStorage = profile.sizeBytes + 256L * 1024L * 1024L
        val availableStorage = StatFs(filesDir.absolutePath).availableBytes
        if (availableStorage < requiredStorage) {
            throw IllegalStateException("Недостаточно места: нужно не менее ${requiredStorage / 1_048_576} МБ, доступно ${availableStorage / 1_048_576} МБ.")
        }
        if (target.isFile && target.length() == profile.sizeBytes &&
            sha256(target).equals(profile.sha256, ignoreCase = true)
        ) {
            _status.value = ModelDownloadStatus(profile, ModelState.READY, profile.sizeBytes, profile.sizeBytes, "Модель проверена: ${profile.title}.")
            return@withContext target
        }
        if (target.exists()) target.delete()

        var downloaded = if (partial.isFile) partial.length() else 0L
        if (downloaded > profile.sizeBytes) {
            partial.delete()
            downloaded = 0L
        }
        if (downloaded == profile.sizeBytes && sha256(partial).equals(profile.sha256, ignoreCase = true)) {
            if (!partial.renameTo(target)) {
                partial.copyTo(target, overwrite = true)
                partial.delete()
            }
            _status.value = ModelDownloadStatus(profile, ModelState.READY, profile.sizeBytes, profile.sizeBytes, "Загрузка ранее завершилась; SHA-256 проверен.")
            return@withContext target
        }
        if (downloaded == profile.sizeBytes) {
            partial.delete()
            downloaded = 0L
        }
        _status.value = ModelDownloadStatus(profile, ModelState.DOWNLOADING, downloaded, profile.sizeBytes, "Загрузка ${profile.title}…")

        try {
            val connection = (URL(profile.downloadUrl).openConnection() as HttpURLConnection).apply {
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
                FileOutputStream(partial, append).use { output ->
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE * 8)
                        var lastPublish = downloaded
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            output.write(buffer, 0, count)
                            downloaded += count
                            if (downloaded - lastPublish >= 1_048_576L) {
                                _status.value = ModelDownloadStatus(
                                    profile, ModelState.DOWNLOADING, downloaded, profile.sizeBytes,
                                    "Загружено ${downloaded / 1_048_576} / ${profile.sizeBytes / 1_048_576} МБ"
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
        } catch (error: Throwable) {
            _status.value = ModelDownloadStatus(
                profile, ModelState.FAILED, partial.length(), profile.sizeBytes,
                "Загрузка прервана: ${error.message ?: error.javaClass.simpleName}. Можно продолжить."
            )
            throw error
        }

        if (partial.length() != profile.sizeBytes) {
            _status.value = ModelDownloadStatus(profile, ModelState.FAILED, partial.length(), profile.sizeBytes, "Размер модели не совпал. Частичная загрузка сохранена.")
            throw IllegalStateException("Неполная модель: ${partial.length()} из ${profile.sizeBytes} байт.")
        }
        _status.value = ModelDownloadStatus(profile, ModelState.VERIFYING, profile.sizeBytes, profile.sizeBytes, "Проверка SHA-256…")
        val actualHash = sha256(partial)
        if (!actualHash.equals(profile.sha256, ignoreCase = true)) {
            partial.delete()
            _status.value = ModelDownloadStatus(profile, ModelState.FAILED, 0L, profile.sizeBytes, "SHA-256 не совпал. Файл удалён.")
            throw SecurityException("Контрольная сумма модели не совпала.")
        }
        if (!partial.renameTo(target)) {
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }
        _status.value = ModelDownloadStatus(profile, ModelState.READY, profile.sizeBytes, profile.sizeBytes, "Модель загружена и SHA-256 проверен.")
        target
    }

    fun readyFile(): File? {
        val profile = selectedProfile
        return modelFile(profile).takeIf { it.isFile && it.length() == profile.sizeBytes }
    }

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
}
