package com.brautopilot.app.service.loop

import com.brautopilot.app.core.geometry.CoordinateMapper
import com.brautopilot.app.core.logging.ActionLogger
import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.CommandResult
import com.brautopilot.app.core.model.CommandStatus
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.LoopPhase
import com.brautopilot.app.core.model.PendingConfirmation
import com.brautopilot.app.core.model.ScreenFrame
import com.brautopilot.app.core.model.ScreenPayload
import com.brautopilot.app.core.model.SystemStatusSnapshot
import com.brautopilot.app.core.security.SafetyGuard
import com.brautopilot.app.core.security.ValidationDecision
import com.brautopilot.app.service.accessibility.GestureExecutor
import com.brautopilot.app.service.capture.ScreenCaptureProvider
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.Base64
import java.util.UUID

/**
 * Coordinates the guarded execution loop:
 * SCREENSHOT -> EXTERNAL AI -> COMMAND -> EXECUTION -> VERIFICATION -> NEXT STEP.
 * Serializes mutating gestures with a Mutex, enforces timeouts, retries transient gesture failures
 * at most once, detects stuck screens, and supports emergency stop + dangerous action confirmation.
 */
class AutonomousLoopController(
    private val gestureExecutor: GestureExecutor,
    private val captureProvider: ScreenCaptureProvider,
    private val safetyGuard: SafetyGuard,
    private val logger: ActionLogger,
    private val timeProvider: TimeProvider,
    private val verifyWaitMs: Long = 350L
) {
    private val executionMutex = Mutex()

    private val _metrics = MutableStateFlow(LoopMetrics())
    val metrics: StateFlow<LoopMetrics> = _metrics.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    fun updateNetworkState(
        localRunning: Boolean,
        bindAddress: String,
        port: Int,
        relayState: com.brautopilot.app.core.model.BridgeConnectionState,
        relayUrlConfigured: Boolean
    ) {
        _metrics.value = _metrics.value.copy(
            localServerRunning = localRunning,
            localBindAddress = bindAddress,
            localPort = port,
            relayState = relayState,
            relayUrlConfigured = relayUrlConfigured
        )
    }

    fun buildStatusSnapshot(): SystemStatusSnapshot {
        val m = _metrics.value
        val (capW, capH, rotation) = captureProvider.getScreenMetrics()
        val accBounds = gestureExecutor.getScreenBounds()
        val width = if (accBounds.widthPx > 0) accBounds.widthPx else capW
        val height = if (accBounds.heightPx > 0) accBounds.heightPx else capH
        val frame = captureProvider.getLatestFrame()

        return SystemStatusSnapshot(
            captureActive = captureProvider.isCaptureActive.value,
            accessibilityConnected = gestureExecutor.isConnected(),
            screenWidth = width,
            screenHeight = height,
            rotationDegrees = rotation,
            lastFrameId = frame?.frameId ?: 0L,
            lastFrameAtMs = frame?.capturedAtMs ?: 0L,
            localServerRunning = m.localServerRunning,
            localBindAddress = m.localBindAddress,
            localPort = m.localPort,
            relayState = m.relayState,
            relayUrlConfigured = m.relayUrlConfigured,
            loopPhase = if (safetyGuard.emergencyStopped) LoopPhase.EMERGENCY_STOPPED else m.phase,
            emergencyStopped = safetyGuard.emergencyStopped,
            totalCommandsExecuted = m.totalCommandsExecuted,
            totalErrors = m.totalErrors,
            activeStepTimeoutMs = safetyGuard.getConfig().maxStepExecutionTimeoutMs,
            timestampMs = timeProvider.nowMs()
        )
    }

    fun triggerEmergencyStop(reason: String) {
        safetyGuard.triggerEmergencyStop()
        _pendingConfirmation.value = null
        _metrics.value = _metrics.value.copy(
            phase = LoopPhase.EMERGENCY_STOPPED,
            lastError = reason
        )
        logger.warn("EmergencyStop", "Аварийная остановка: $reason")
    }

    fun resetEmergencyStop() {
        safetyGuard.resetEmergencyStop()
        _metrics.value = _metrics.value.copy(
            phase = LoopPhase.IDLE,
            stuckWarning = false,
            lastError = null
        )
        logger.info("EmergencyStop", "Аварийная остановка сброшена пользователем.")
    }

    suspend fun approvePendingConfirmation(): CommandResult? {
        val pending = _pendingConfirmation.value ?: return null
        _pendingConfirmation.value = null
        val approved = pending.command.copy(confirmedByUser = true)
        return executeCommand(approved)
    }

    fun rejectPendingConfirmation() {
        val pending = _pendingConfirmation.value ?: return
        _pendingConfirmation.value = null
        logger.info("SafetyGuard", "Пользователь отклонил опасную команду ${pending.commandId}", pending.commandId)
    }

    suspend fun executeCommand(rawCommand: AgentCommand): CommandResult {
        val commandId = rawCommand.id.ifBlank { UUID.randomUUID().toString() }
        val cmd = rawCommand.copy(id = commandId)
        val startedAt = timeProvider.nowMs()

        // Fast-path emergency stop without waiting for mutex
        if (cmd.type == CommandType.EMERGENCY_STOP) {
            triggerEmergencyStop(cmd.note ?: "Команда emergency_stop через API")
            return CommandResult(
                commandId = commandId,
                type = cmd.type,
                status = CommandStatus.EMERGENCY_STOPPED,
                message = "Аварийная остановка активирована.",
                executedAtMs = startedAt,
                durationMs = timeProvider.nowMs() - startedAt,
                statusSnapshot = buildStatusSnapshot()
            )
        }

        // Read-only commands can execute immediately
        if (cmd.type == CommandType.GET_STATUS) {
            return CommandResult(
                commandId = commandId,
                type = cmd.type,
                status = CommandStatus.OK,
                message = "Статус системы получен.",
                executedAtMs = startedAt,
                durationMs = timeProvider.nowMs() - startedAt,
                statusSnapshot = buildStatusSnapshot()
            )
        }

        if (cmd.type == CommandType.GET_SCREEN) {
            return handleGetScreen(cmd, startedAt)
        }

        return executionMutex.withLock {
            when (val decision = safetyGuard.validate(cmd)) {
                is ValidationDecision.Reject -> {
                    val status = if (decision.code == "EMERGENCY_STOPPED") {
                        CommandStatus.EMERGENCY_STOPPED
                    } else {
                        CommandStatus.REJECTED
                    }
                    logger.warn("SafetyGuard", decision.reason, commandId)
                    incrementError(decision.reason)
                    return@withLock CommandResult(
                        commandId = commandId,
                        type = cmd.type,
                        status = status,
                        message = decision.reason,
                        executedAtMs = startedAt,
                        durationMs = timeProvider.nowMs() - startedAt,
                        statusSnapshot = buildStatusSnapshot()
                    )
                }

                is ValidationDecision.NeedsConfirmation -> {
                    _pendingConfirmation.value = PendingConfirmation(
                        commandId = commandId,
                        command = cmd,
                        reason = decision.reason,
                        createdAtMs = startedAt
                    )
                    _metrics.value = _metrics.value.copy(phase = LoopPhase.PAUSED)
                    logger.warn("SafetyGuard", decision.reason, commandId)
                    return@withLock CommandResult(
                        commandId = commandId,
                        type = cmd.type,
                        status = CommandStatus.NEEDS_CONFIRMATION,
                        message = decision.reason,
                        executedAtMs = startedAt,
                        durationMs = timeProvider.nowMs() - startedAt,
                        statusSnapshot = buildStatusSnapshot()
                    )
                }

                ValidationDecision.Allow -> Unit
            }

            if (cmd.type != CommandType.WAIT && !gestureExecutor.isConnected()) {
                val msg = "AccessibilityService не подключён."
                incrementError(msg)
                logger.error("Dispatcher", msg, commandId)
                return@withLock CommandResult(
                    commandId = commandId,
                    type = cmd.type,
                    status = CommandStatus.ERROR,
                    message = msg,
                    executedAtMs = startedAt,
                    durationMs = timeProvider.nowMs() - startedAt,
                    statusSnapshot = buildStatusSnapshot()
                )
            }

            val beforeFrameHash = captureProvider.getLatestFrame()?.sha256
            _metrics.value = _metrics.value.copy(
                phase = LoopPhase.EXECUTING,
                lastCommandSummary = cmd.type.name.lowercase()
            )

            val timeoutMs = safetyGuard.getConfig().maxStepExecutionTimeoutMs
            val result = try {
                withTimeout(timeoutMs) {
                    executeWithSingleRetry(cmd, startedAt, beforeFrameHash)
                }
            } catch (_: TimeoutCancellationException) {
                val msg = "Превышен таймаут выполнения команды (${timeoutMs} мс)."
                incrementError(msg)
                logger.error("Loop", msg, commandId)
                CommandResult(
                    commandId = commandId,
                    type = cmd.type,
                    status = CommandStatus.TIMEOUT,
                    message = msg,
                    executedAtMs = startedAt,
                    durationMs = timeProvider.nowMs() - startedAt,
                    statusSnapshot = buildStatusSnapshot()
                )
            }

            logger.command("Loop", "${cmd.type.name.lowercase()}: ${result.message}", commandId, result.status)
            result
        }
    }

    private suspend fun handleGetScreen(cmd: AgentCommand, startedAt: Long): CommandResult {
        _metrics.value = _metrics.value.copy(phase = LoopPhase.CAPTURING)
        val frame = captureProvider.getLatestFrame()
        if (frame == null) {
            val msg = "Кадр экрана недоступен. Запустите захват экрана через MediaProjection."
            _metrics.value = _metrics.value.copy(phase = LoopPhase.IDLE)
            return CommandResult(
                commandId = cmd.id,
                type = cmd.type,
                status = CommandStatus.ERROR,
                message = msg,
                executedAtMs = startedAt,
                durationMs = timeProvider.nowMs() - startedAt,
                statusSnapshot = buildStatusSnapshot()
            )
        }
        _metrics.value = _metrics.value.copy(phase = LoopPhase.AWAITING_AI)
        return CommandResult(
            commandId = cmd.id,
            type = cmd.type,
            status = CommandStatus.OK,
            message = "Скриншот получен (${frame.width}x${frame.height}).",
            executedAtMs = startedAt,
            durationMs = timeProvider.nowMs() - startedAt,
            screen = frame.toPayload(),
            statusSnapshot = buildStatusSnapshot()
        )
    }

    private suspend fun executeWithSingleRetry(
        cmd: AgentCommand,
        startedAt: Long,
        beforeFrameHash: String?
    ): CommandResult {
        val bounds = gestureExecutor.getScreenBounds()
        var pixelX: Float? = null
        var pixelY: Float? = null
        var pixelX2: Float? = null
        var pixelY2: Float? = null

        var lastFailure: Throwable? = null
        val maxAttempts = if (cmd.type == CommandType.WAIT) 1 else 2

        for (attempt in 1..maxAttempts) {
            if (safetyGuard.emergencyStopped) {
                return CommandResult(
                    commandId = cmd.id,
                    type = cmd.type,
                    status = CommandStatus.EMERGENCY_STOPPED,
                    message = "Команда прервана аварийной остановкой.",
                    executedAtMs = startedAt,
                    durationMs = timeProvider.nowMs() - startedAt,
                    statusSnapshot = buildStatusSnapshot()
                )
            }

            val outcome: Result<Unit> = when (cmd.type) {
                CommandType.TAP -> {
                    val p = CoordinateMapper.toPixelPoint(cmd.x!!, cmd.y!!, bounds)
                    pixelX = p.x
                    pixelY = p.y
                    gestureExecutor.tap(p.x, p.y, cmd.durationMs ?: 50L)
                }

                CommandType.MULTI_TAP -> {
                    val p = CoordinateMapper.toPixelPoint(cmd.x!!, cmd.y!!, bounds)
                    pixelX = p.x
                    pixelY = p.y
                    gestureExecutor.multiTap(p.x, p.y, cmd.count ?: 2, cmd.intervalMs ?: 120L)
                }

                CommandType.SWIPE -> {
                    val p1 = CoordinateMapper.toPixelPoint(cmd.x1!!, cmd.y1!!, bounds)
                    val p2 = CoordinateMapper.toPixelPoint(cmd.x2!!, cmd.y2!!, bounds)
                    pixelX = p1.x
                    pixelY = p1.y
                    pixelX2 = p2.x
                    pixelY2 = p2.y
                    gestureExecutor.swipe(p1.x, p1.y, p2.x, p2.y, cmd.durationMs ?: 300L)
                }

                CommandType.HOLD -> {
                    val p = CoordinateMapper.toPixelPoint(cmd.x!!, cmd.y!!, bounds)
                    pixelX = p.x
                    pixelY = p.y
                    gestureExecutor.hold(p.x, p.y, cmd.durationMs ?: 600L)
                }

                CommandType.BACK -> gestureExecutor.pressBack()

                CommandType.WAIT -> {
                    delay(cmd.durationMs ?: 500L)
                    Result.success(Unit)
                }

                else -> Result.failure(IllegalArgumentException("Unsupported command type: ${cmd.type}"))
            }

            if (outcome.isSuccess) {
                lastFailure = null
                break
            }
            lastFailure = outcome.exceptionOrNull()
            if (attempt < maxAttempts) {
                logger.warn("Loop", "Временный сбой жеста, повторная попытка ($attempt/$maxAttempts): ${lastFailure?.message}", cmd.id)
                delay(180L)
            }
        }

        if (lastFailure != null) {
            val msg = lastFailure.message ?: "Ошибка выполнения жеста"
            incrementError(msg)
            return CommandResult(
                commandId = cmd.id,
                type = cmd.type,
                status = CommandStatus.ERROR,
                message = msg,
                executedAtMs = startedAt,
                durationMs = timeProvider.nowMs() - startedAt,
                pixelX = pixelX,
                pixelY = pixelY,
                pixelX2 = pixelX2,
                pixelY2 = pixelY2,
                statusSnapshot = buildStatusSnapshot()
            )
        }

        // Verification stage: check whether screen content changed after action
        _metrics.value = _metrics.value.copy(phase = LoopPhase.VERIFYING)
        if (verifyWaitMs > 0 && cmd.type != CommandType.WAIT) {
            delay(verifyWaitMs)
        }
        val afterFrame = captureProvider.getLatestFrame()
        val screenChanged = if (beforeFrameHash != null && afterFrame != null) {
            beforeFrameHash != afterFrame.sha256
        } else {
            null
        }
        val stuckDetected = if (screenChanged != null && cmd.type != CommandType.WAIT) {
            safetyGuard.recordScreenVerification(screenChanged)
        } else {
            false
        }

        val current = _metrics.value
        _metrics.value = current.copy(
            phase = if (stuckDetected) LoopPhase.PAUSED else LoopPhase.AWAITING_AI,
            totalCommandsExecuted = current.totalCommandsExecuted + 1,
            stuckWarning = stuckDetected,
            lastError = if (stuckDetected) "Обнаружено возможное зависание экрана: серия действий не изменила кадр." else null
        )

        if (stuckDetected) {
            logger.warn("Loop", "Возможное зависание: экран не менялся после нескольких действий подряд.", cmd.id)
        }

        val msg = when {
            stuckDetected -> "Действие выполнено, но экран не изменился (возможное зависание)."
            screenChanged == true -> "Действие выполнено, изменение экрана подтверждено."
            screenChanged == false -> "Действие выполнено, кадр пока не изменился."
            else -> "Действие выполнено."
        }

        return CommandResult(
            commandId = cmd.id,
            type = cmd.type,
            status = CommandStatus.OK,
            message = msg,
            executedAtMs = startedAt,
            durationMs = timeProvider.nowMs() - startedAt,
            pixelX = pixelX,
            pixelY = pixelY,
            pixelX2 = pixelX2,
            pixelY2 = pixelY2,
            screenChanged = screenChanged,
            screen = if (cmd.expectedChange) afterFrame?.toPayload() else null,
            statusSnapshot = buildStatusSnapshot()
        )
    }

    private fun incrementError(reason: String) {
        val current = _metrics.value
        _metrics.value = current.copy(
            phase = if (safetyGuard.emergencyStopped) LoopPhase.EMERGENCY_STOPPED else LoopPhase.ERROR,
            totalErrors = current.totalErrors + 1,
            lastError = reason
        )
    }

    private fun ScreenFrame.toPayload(): ScreenPayload = ScreenPayload(
        frameId = frameId,
        width = width,
        height = height,
        rotationDegrees = rotationDegrees,
        capturedAtMs = capturedAtMs,
        mimeType = "image/jpeg",
        sha256 = sha256,
        imageBase64 = Base64.getEncoder().encodeToString(jpegBytes)
    )
}
