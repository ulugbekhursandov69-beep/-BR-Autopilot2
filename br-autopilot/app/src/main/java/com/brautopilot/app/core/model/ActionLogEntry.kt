package com.brautopilot.app.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class LogLevel {
    @SerialName("info")
    INFO,

    @SerialName("warn")
    WARN,

    @SerialName("error")
    ERROR,

    @SerialName("command")
    COMMAND
}

@Serializable
data class ActionLogEntry(
    val id: Long,
    val timestampMs: Long,
    val level: LogLevel,
    val source: String,
    val message: String,
    val commandId: String? = null,
    val frameId: Long? = null,
    val aiDecision: String? = null,
    val commandSummary: String? = null,
    val errorDetail: String? = null,
    val resultStatus: CommandStatus? = null
)
