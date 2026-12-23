package com.brautopilot.app.core.localai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Offline multimodal inference. CPU is deliberately selected as the safe default:
 * Mali GPU delegation is not claimed until it has been measured on the target handset.
 */
class LocalVisionEngine(private val context: Context) {
    private val mutex = Mutex()
    private var engine: Engine? = null
    private val initialized = AtomicBoolean(false)

    suspend fun initialize(modelFile: File) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (initialized.get()) return@withLock
            check(modelFile.isFile && modelFile.length() == LocalModelManager.MODEL_SIZE_BYTES) {
                "Проверенный файл модели отсутствует."
            }
            val config = EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                visionBackend = Backend.CPU(),
                cacheDir = context.cacheDir.absolutePath
            )
            val candidate = Engine(config)
            try {
                candidate.initialize()
                engine = candidate
                initialized.set(true)
            } catch (error: Throwable) {
                candidate.close()
                throw error
            }
        }
    }

    suspend fun analyzeJpeg(jpeg: ByteArray, prompt: String): String = withContext(Dispatchers.IO) {
        require(jpeg.isNotEmpty()) { "Пустой кадр экрана." }
        mutex.withLock {
            val active = checkNotNull(engine) { "Локальная модель ещё не запущена." }
            val image = File(context.cacheDir, "local-ai-frame.jpg")
            image.writeBytes(jpeg)
            try {
                active.createConversation().use { conversation ->
                    val response = conversation.sendMessage(
                        Contents.of(
                            Content.Text(prompt),
                            Content.ImageFile(image.absolutePath)
                        )
                    )
                    response.toString()
                }
            } finally {
                image.delete()
            }
        }
    }

    suspend fun close() = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching { engine?.close() }
            engine = null
            initialized.set(false)
        }
    }

    fun isReady(): Boolean = initialized.get()
}
