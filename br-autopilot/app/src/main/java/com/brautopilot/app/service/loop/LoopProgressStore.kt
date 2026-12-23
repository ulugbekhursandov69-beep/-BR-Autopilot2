package com.brautopilot.app.service.loop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class LoopProgressSnapshot(
    val goal: String = "",
    val stepIndex: Int = 0,
    val lastSummary: String = "",
    val lastCommandType: String = "",
    val totalCommandsExecuted: Int = 0,
    val totalErrors: Int = 0,
    val updatedAtMs: Long = 0L
)

interface LoopProgressStorage {
    fun load(): LoopProgressSnapshot?
    fun save(snapshot: LoopProgressSnapshot)
}

class FileLoopProgressStorage(private val file: File) : LoopProgressStorage {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    override fun load(): LoopProgressSnapshot? {
        if (!file.exists()) return null
        return runCatching {
            json.decodeFromString(LoopProgressSnapshot.serializer(), file.readText())
        }.getOrNull()
    }

    override fun save(snapshot: LoopProgressSnapshot) {
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.encodeToString(LoopProgressSnapshot.serializer(), snapshot))
            if (!temp.renameTo(file)) {
                file.writeText(json.encodeToString(LoopProgressSnapshot.serializer(), snapshot))
                temp.delete()
            }
        }
    }
}
