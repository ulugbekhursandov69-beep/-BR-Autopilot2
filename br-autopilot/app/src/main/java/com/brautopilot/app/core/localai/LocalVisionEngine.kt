package com.brautopilot.app.core.localai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One serialized owner thread for all LiteRT-LM calls. CPU is deliberately selected:
 * the Mali GPU path has not been qualified on the target TECNO handset.
 */
class LocalVisionEngine(private val context: Context) {
    private val runtimeDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "BR-LiteRT-Runtime")
    }.asCoroutineDispatcher()
    private val mutex = Mutex()
    private var engine: Engine? = null
    private val initialized = AtomicBoolean(false)

    suspend fun initialize(modelFile: File) = withContext(runtimeDispatcher) {
        mutex.withLock {
            if (initialized.get()) return@withLock
            check(modelFile.isFile && modelFile.length() > 0L) {
                "Проверенный файл модели отсутствует."
            }
            val config = EngineConfig(
                modelPath = modelFile.absolutePath,
                backend = Backend.CPU(),
                visionBackend = Backend.CPU(),
                cacheDir = context.cacheDir.absolutePath
            )
            val candidate = Engine(config)
            // Do not close candidate if initialize() fails: LiteRT-LM documents that as invalid.
            candidate.initialize()
            engine = candidate
            initialized.set(true)
        }
    }

    suspend fun analyzeJpeg(jpeg: ByteArray, prompt: String): String = withContext(runtimeDispatcher) {
        require(jpeg.isNotEmpty()) { "Пустой кадр экрана." }
        mutex.withLock {
            val active = checkNotNull(engine) { "Локальная модель ещё не запущена." }
            val image = File(context.cacheDir, "local-ai-frame.jpg")
            image.writeBytes(jpeg)
            try {
                active.createConversation().use { conversation ->
                    val response = conversation.sendMessage(
                        Contents.of(
                            Content.ImageFile(image.absolutePath),
                            Content.Text(prompt)
                        )
                    )
                    response.toString()
                }
            } finally {
                image.delete()
            }
        }
    }

    suspend fun close() = withContext(runtimeDispatcher) {
        mutex.withLock {
            val old = engine
            engine = null
            initialized.set(false)
            old?.close()
        }
    }

    suspend fun shutdown() {
        close()
        runtimeDispatcher.close()
    }

    fun isReady(): Boolean = initialized.get()
}
