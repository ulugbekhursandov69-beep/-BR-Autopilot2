package com.brautopilot.app.core.logging

import com.brautopilot.app.core.model.ActionLogEntry
import com.brautopilot.app.core.model.CommandStatus
import com.brautopilot.app.core.model.LogLevel
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong

class ActionLogger(
    private val timeProvider: TimeProvider,
    private val maxEntries: Int = 600
) {
    private val idCounter = AtomicLong(1L)
    private val lock = Any()
    private val buffer = ArrayDeque<ActionLogEntry>(maxEntries)
    private val _entries = MutableStateFlow<List<ActionLogEntry>>(emptyList())
    val entries: StateFlow<List<ActionLogEntry>> = _entries.asStateFlow()

    fun info(source: String, message: String, commandId: String? = null) =
        append(LogLevel.INFO, source, message, commandId, null, null, null, null, null)

    fun warn(source: String, message: String, commandId: String? = null) =
        append(LogLevel.WARN, source, message, commandId, null, null, null, null, null)

    fun error(source: String, message: String, commandId: String? = null, errorDetail: String? = null) =
        append(LogLevel.ERROR, source, message, commandId, null, null, null, errorDetail ?: message, CommandStatus.ERROR)

    fun command(
        source: String,
        message: String,
        commandId: String?,
        status: CommandStatus?,
        frameId: Long? = null,
        aiDecision: String? = null,
        commandSummary: String? = null,
        errorDetail: String? = null
    ) = append(LogLevel.COMMAND, source, message, commandId, frameId, aiDecision, commandSummary, errorDetail, status)

    fun clear() {
        synchronized(lock) {
            buffer.clear()
            _entries.value = emptyList()
        }
    }

    private fun append(
        level: LogLevel,
        source: String,
        message: String,
        commandId: String?,
        frameId: Long?,
        aiDecision: String?,
        commandSummary: String?,
        errorDetail: String?,
        status: CommandStatus?
    ) {
        val entry = ActionLogEntry(
            id = idCounter.getAndIncrement(),
            timestampMs = timeProvider.nowMs(),
            level = level,
            source = source,
            message = message,
            commandId = commandId,
            frameId = frameId,
            aiDecision = aiDecision,
            commandSummary = commandSummary,
            errorDetail = errorDetail,
            resultStatus = status
        )
        synchronized(lock) {
            if (buffer.size >= maxEntries) {
                buffer.removeFirst()
            }
            buffer.addLast(entry)
            _entries.value = buffer.toList().asReversed()
        }
    }
}
