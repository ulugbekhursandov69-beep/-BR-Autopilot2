package com.brautopilot.app.service.loop

import com.brautopilot.app.core.ai.ApiBudgetTracker
import com.brautopilot.app.core.ai.BackendAiClient
import com.brautopilot.app.core.ai.BudgetDecision
import com.brautopilot.app.core.ai.VerificationReportRequest
import com.brautopilot.app.core.geometry.CoordinateMapper
import com.brautopilot.app.core.logging.ActionLogger
import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.BridgeConnectionState
import com.brautopilot.app.core.model.CommandResult
import com.brautopilot.app.core.model.CommandStatus
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.LoopPhase
import com.brautopilot.app.core.model.PendingConfirmation
import com.brautopilot.app.core.model.ScreenFrame
import com.brautopilot.app.core.model.ScreenPayload
import com.brautopilot.app.core.model.SystemStatusSnapshot
import com.brautopilot.app.core.rules.GameRuleRepository
import com.brautopilot.app.core.security.SafetyGuard
import com.brautopilot.app.core.security.ValidationDecision
import com.brautopilot.app.core.settings.AppSettings
import com.brautopilot.app.service.accessibility.GestureExecutor
import com.brautopilot.app.service.capture.ScreenCaptureProvider
import com.brautopilot.app.util.TimeProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import java.util.Base64
import java.util.UUID

/**
 * Coordinates the guarded execution loop:
 * SCREEN -> ANALYSIS -> DECISION -> SAFETY -> ACTION -> VERIFICATION -> NEXT STEP.
 * Supports single commands (HTTP/WSS/TestLab) AND full goal-driven autonomous loops via BackendAiClient.
 */
class AutonomousLoopController(
    private val gestureExecutor: GestureExecutor,
    private val captureProvider: ScreenCaptureProvider,
    private val safetyGuard: SafetyGuard,
    private val logger: ActionLogger,
    private val timeProvider: TimeProvider,
    private val verifyWaitMs: Long = 350L,
    private val progressStorage: LoopProgressStorage? = null
) {
    private val executionMutex = Mutex()
    private var autonomousJob: Job? = null

    private val initialProgress = progressStorage?.load()
    private val _metrics = MutableStateFlow(
        LoopMetrics(
            totalCommandsExecuted = initialProgress?.totalCommandsExecuted ?: 0,
            totalErrors = initialProgress?.totalErrors ?: 0,
            lastCommandSummary = initialProgress?.lastSummary.orEmpty(),
            autonomousGoal = initialProgress?.goal.orEmpty(),
            autonomousStep = initialProgress?.stepIndex ?: 0
        )
    )
    val metrics: StateFlow<LoopMetrics> = _metrics.asStateFlow()

    private val _pendingConfirmation = MutableStateFlow<PendingConfirmation?>(null)
    val pendingConfirmation: StateFlow<PendingConfirmation?> = _pendingConfirmation.asStateFlow()

    fun updateNetworkState(
        localRunning: Boolean,
        bindAddress: String,
        port: Int,
        relayState: BridgeConnectionState,
        relayUrlConfigured: Boolean,
        aiBackendConfigured: Boolean = _metrics.value.aiBackendConfigured
    ) {
        _metrics.value = _metrics.value.copy(
            localServerRunning = localRunning,
            localBindAddress = bindAddress,
            localPort = port,
            relayState = relayState,
            relayUrlConfigured = relayUrlConfigured,
            aiBackendConfigured = aiBackendConfigured
        )
    }

    fun setAiBackendConfigured(configured: Boolean) {
        _metrics.value = _metrics.value.copy(aiBackendConfigured = configured)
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
            aiBackendConfigured = m.aiBackendConfigured,
            autonomousRunning = m.autonomousRunning,
            autonomousGoal = m.autonomousGoal,
            loopPhase = if (safetyGuard.emergencyStopped) LoopPhase.EMERGENCY_STOPPED else m.phase,
            emergencyStopped = safetyGuard.emergencyStopped,
            totalCommandsExecuted = m.totalCommandsExecuted,
            totalErrors = m.totalErrors,
            activeStepTimeoutMs = safetyGuard.getConfig().maxStepExecutionTimeoutMs,
            timestampMs = timeProvider.nowMs()
        )
    }

    fun startAutonomousLoop(
        scope: CoroutineScope,
        goal: String,
        settings: AppSettings,
        backendToken: String,
        aiClient: BackendAiClient,
        budgetTracker: ApiBudgetTracker,
        ruleRepository: GameRuleRepository
    ): Result<Unit> {
        val cleanGoal = goal.trim()
        if (cleanGoal.isEmpty()) {
            return Result.failure(IllegalArgumentException("Укажите цель для автономного режима."))
        }
        if (safetyGuard.emergencyStopped) {
            return Result.failure(IllegalStateException("Сначала сбросьте аварийную остановку."))
        }
        if (settings.backendUrl.isBlank()) {
            return Result.failure(IllegalStateException("URL AI backend не настроен. Откройте вкладку «Настр.»."))
        }
        if (!captureProvider.isCaptureActive.value) {
            return Result.failure(IllegalStateException("Запустите захват экрана (MediaProjection)."))
        }
        if (!gestureExecutor.isConnected()) {
            return Result.failure(IllegalStateException("Включите службу жестов (AccessibilityService)."))
        }

        autonomousJob?.cancel()
        safetyGuard.updateConfig(
            maxConsecutiveUnchangedActions = settings.stuckThreshold,
            requireConfirmationForDangerous = settings.requireDangerousConfirm
        )

        _metrics.value = _metrics.value.copy(
            autonomousRunning = true,
            autonomousGoal = cleanGoal,
            autonomousStep = 0,
            phase = LoopPhase.CAPTURING,
            stuckWarning = false,
            lastError = null
        )
        logger.info("Autopilot", "Запуск автономного цикла. Цель: $cleanGoal")

        autonomousJob = scope.launch {
            val startedAtMs = timeProvider.nowMs()
            val maxDurationMs = settings.maxLoopDurationSec * 1_000L
            var consecutiveErrors = 0
            var previousFeedback: String? = null
            var step = 0

            try {
                while (isActive && !safetyGuard.emergencyStopped) {
                    if (step >= settings.maxLoopSteps) {
                        stopAutonomousWithNote("Достигнут лимит шагов (${settings.maxLoopSteps}).")
                        break
                    }
                    if (timeProvider.nowMs() - startedAtMs >= maxDurationMs) {
                        stopAutonomousWithNote("Достигнут лимит времени (${settings.maxLoopDurationSec} с).")
                        break
                    }

                    val budget = budgetTracker.canSpend(settings.maxDailyRequests, settings.maxDailyCostUsd)
                    if (budget is BudgetDecision.Blocked) {
                        stopAutonomousWithNote(budget.reason)
                        break
                    }

                    // 1. SCREEN
                    _metrics.value = _metrics.value.copy(phase = LoopPhase.CAPTURING, autonomousStep = step + 1)
                    val frame = captureProvider.getLatestFrame()
                    if (frame == null) {
                        consecutiveErrors++
                        previousFeedback = "Кадр экрана пока недоступен."
                        if (consecutiveErrors >= settings.maxConsecutiveErrors) {
                            stopAutonomousWithNote("Нет кадров экрана ($consecutiveErrors попытки подряд).")
                            break
                        }
                        delay(700L)
                        continue
                    }

                    // 2. ANALYSIS / DECISION via Backend AI Proxy
                    _metrics.value = _metrics.value.copy(phase = LoopPhase.AWAITING_AI)
                    val aiResult = aiClient.analyzeScreen(
                        rawUrl = settings.backendUrl,
                        authToken = backendToken,
                        goal = cleanGoal,
                        model = settings.modelName,
                        frame = frame.toPayload(),
                        rules = ruleRepository.rules.value,
                        previousFeedback = previousFeedback,
                        stepIndex = step + 1
                    )

                    if (aiResult.isFailure) {
                        consecutiveErrors++
                        val errMsg = aiResult.exceptionOrNull()?.message ?: "Ошибка AI backend"
                        logger.error("Autopilot", "Шаг ${step + 1}: ошибка анализа ИИ: $errMsg", errorDetail = errMsg)
                        previousFeedback = "Ошибка запроса к ИИ: $errMsg"
                        if (consecutiveErrors >= settings.maxConsecutiveErrors) {
                            stopAutonomousWithNote("Превышен лимит ошибок подряд: $errMsg")
                            break
                        }
                        delay(1_200L)
                        continue
                    }

                    val decision = aiResult.getOrThrow()
                    budgetTracker.recordUsage(decision.estimatedCostUsd)
                    step++

                    if (decision.goalComplete) {
                        val summary = decision.summary.ifBlank { "ИИ подтвердил достижение цели." }
                        logger.info("Autopilot", "Цель достигнута на шаге $step: $summary")
                        persistProgress(cleanGoal, step, summary, "goal_complete")
                        stopAutonomousWithNote(summary)
                        break
                    }

                    val cmd = decision.command
                    if (cmd == null) {
                        consecutiveErrors++
                        previousFeedback = "ИИ не вернул команду действия (${decision.summary})."
                        if (consecutiveErrors >= settings.maxConsecutiveErrors) {
                            stopAutonomousWithNote("ИИ несколько раз не вернул исполнимую команду.")
                            break
                        }
                        delay(700L)
                        continue
                    }

                    // 3. SAFETY + ACTION + VERIFICATION
                    val enrichedCmd = cmd.copy(
                        reasoning = cmd.reasoning?.takeIf { it.isNotBlank() } ?: decision.summary
                    )
                    val cmdResult = executeCommand(enrichedCmd, sourceFrameId = frame.frameId, aiDecision = decision.summary)

                    // Update knowledge base confidence if AI linked a verified rule
                    decision.matchedRuleId?.takeIf { it.isNotBlank() }?.let { ruleId ->
                        ruleRepository.recordOutcome(ruleId, cmdResult.status == CommandStatus.OK && cmdResult.screenChanged != false)
                    }

                    // Fire-and-forget verification report to backend
                    runCatching {
                        aiClient.reportVerification(
                            settings.backendUrl,
                            backendToken,
                            VerificationReportRequest(
                                frameId = frame.frameId,
                                commandId = cmdResult.commandId,
                                commandType = cmdResult.type.name.lowercase(),
                                status = cmdResult.status.name.lowercase(),
                                screenChanged = cmdResult.screenChanged,
                                message = cmdResult.message,
                                matchedRuleId = decision.matchedRuleId
                            )
                        )
                    }

                    persistProgress(cleanGoal, step, cmdResult.message, cmdResult.type.name.lowercase())

                    when (cmdResult.status) {
                        CommandStatus.OK -> {
                            consecutiveErrors = 0
                            previousFeedback = "Шаг $step (${cmdResult.type.name.lowercase()}): ${cmdResult.message}, screenChanged=${cmdResult.screenChanged}"
                            if (_metrics.value.stuckWarning) {
                                stopAutonomousWithNote("Обнаружено зависание экрана — цикл поставлен на паузу.")
                                break
                            }
                        }
                        CommandStatus.NEEDS_CONFIRMATION -> {
                            stopAutonomousWithNote("Ожидается ручное подтверждение опасного действия.")
                            break
                        }
                        CommandStatus.EMERGENCY_STOPPED -> {
                            stopAutonomousWithNote("Цикл прерван аварийной остановкой.")
                            break
                        }
                        else -> {
                            consecutiveErrors++
                            previousFeedback = "Ошибка шага $step: ${cmdResult.message}"
                            if (consecutiveErrors >= settings.maxConsecutiveErrors) {
                                stopAutonomousWithNote("Превышен лимит ошибок выполнения: ${cmdResult.message}")
                                break
                            }
                        }
                    }

                    delay(350L)
                }
            } catch (_: CancellationException) {
                logger.info("Autopilot", "Автономный цикл остановлен.")
            } finally {
                _metrics.value = _metrics.value.copy(
                    autonomousRunning = false,
                    phase = if (safetyGuard.emergencyStopped) LoopPhase.EMERGENCY_STOPPED else LoopPhase.IDLE
                )
            }
        }
        return Result.success(Unit)
    }

    fun stopAutonomousLoop(reason: String = "Остановлено пользователем") {
        autonomousJob?.cancel()
        autonomousJob = null
        val cur = _metrics.value
        if (cur.autonomousRunning) {
            logger.info("Autopilot", "Автономный цикл остановлен: $reason")
        }
        _metrics.value = cur.copy(
            autonomousRunning = false,
            phase = if (safetyGuard.emergencyStopped) LoopPhase.EMERGENCY_STOPPED else LoopPhase.IDLE,
            lastCommandSummary = reason
        )
    }

    private fun stopAutonomousWithNote(note: String) {
        logger.info("Autopilot", note)
        _metrics.value = _metrics.value.copy(
            autonomousRunning = false,
            lastCommandSummary = note,
            phase = if (safetyGuard.emergencyStopped) LoopPhase.EMERGENCY_STOPPED else LoopPhase.PAUSED
        )
    }

    fun triggerEmergencyStop(reason: String) {
        safetyGuard.triggerEmergencyStop()
        autonomousJob?.cancel()
        autonomousJob = null
        _pendingConfirmation.value = null
        _metrics.value = _metrics.value.copy(
            autonomousRunning = false,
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

    suspend fun executeCommand(
        rawCommand: AgentCommand,
        sourceFrameId: Long? = null,
        aiDecision: String? = null
    ): CommandResult {
        val commandId = rawCommand.id.ifBlank { UUID.randomUUID().toString() }
        val cmd = rawCommand.copy(id = commandId)
        val startedAt = timeProvider.nowMs()
        val effectiveFrameId = sourceFrameId ?: captureProvider.getLatestFrame()?.frameId
        val effectiveDecision = aiDecision ?: cmd.reasoning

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
                frameId = effectiveFrameId,
                aiDecision = effectiveDecision,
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
                frameId = effectiveFrameId,
                aiDecision = effectiveDecision,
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
                        frameId = effectiveFrameId,
                        aiDecision = effectiveDecision,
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
                        frameId = effectiveFrameId,
                        aiDecision = effectiveDecision,
                        statusSnapshot = buildStatusSnapshot()
                    )
                }

                ValidationDecision.Allow -> Unit
            }

            val requiresAccessibility = when (cmd.type) {
                CommandType.WAIT -> false
                CommandType.SEQUENCE -> cmd.steps.any { it.type != CommandType.WAIT }
                else -> true
            }
            if (requiresAccessibility && !gestureExecutor.isConnected()) {
                val msg = "AccessibilityService не подключён."
                incrementError(msg)
                logger.error("Dispatcher", msg, commandId, errorDetail = msg)
                return@withLock CommandResult(
                    commandId = commandId,
                    type = cmd.type,
                    status = CommandStatus.ERROR,
                    message = msg,
                    executedAtMs = startedAt,
                    durationMs = timeProvider.nowMs() - startedAt,
                    frameId = effectiveFrameId,
                    aiDecision = effectiveDecision,
                    statusSnapshot = buildStatusSnapshot()
                )
            }

            val beforeFrameHash = captureProvider.getLatestFrame()?.sha256
            val summary = summarizeCommand(cmd)
            _metrics.value = _metrics.value.copy(
                phase = LoopPhase.EXECUTING,
                lastCommandSummary = summary
            )

            val timeoutMs = safetyGuard.getConfig().maxStepExecutionTimeoutMs
            val result = try {
                withTimeout(timeoutMs) {
                    executeWithSingleRetry(cmd, startedAt, beforeFrameHash, effectiveFrameId, effectiveDecision)
                }
            } catch (_: TimeoutCancellationException) {
                val msg = "Превышен таймаут выполнения команды (${timeoutMs} мс)."
                incrementError(msg)
                logger.error("Loop", msg, commandId, errorDetail = msg)
                CommandResult(
                    commandId = commandId,
                    type = cmd.type,
                    status = CommandStatus.TIMEOUT,
                    message = msg,
                    executedAtMs = startedAt,
                    durationMs = timeProvider.nowMs() - startedAt,
                    frameId = effectiveFrameId,
                    aiDecision = effectiveDecision,
                    statusSnapshot = buildStatusSnapshot()
                )
            }

            logger.command(
                source = "Loop",
                message = "$summary: ${result.message}",
                commandId = commandId,
                status = result.status,
                frameId = effectiveFrameId,
                aiDecision = effectiveDecision,
                commandSummary = summary,
                errorDetail = if (result.status == CommandStatus.OK) null else result.message
            )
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
            frameId = frame.frameId,
            screen = frame.toPayload(),
            statusSnapshot = buildStatusSnapshot()
        )
    }

    private suspend fun executeWithSingleRetry(
        cmd: AgentCommand,
        startedAt: Long,
        beforeFrameHash: String?,
        frameId: Long?,
        aiDecision: String?
    ): CommandResult {
        val bounds = gestureExecutor.getScreenBounds()
        var pixelX: Float? = null
        var pixelY: Float? = null
        var pixelX2: Float? = null
        var pixelY2: Float? = null

        var lastFailure: Throwable? = null
        val maxAttempts = if (cmd.type == CommandType.WAIT || cmd.type == CommandType.SEQUENCE) 1 else 2

        for (attempt in 1..maxAttempts) {
            if (safetyGuard.emergencyStopped) {
                return CommandResult(
                    commandId = cmd.id,
                    type = cmd.type,
                    status = CommandStatus.EMERGENCY_STOPPED,
                    message = "Команда прервана аварийной остановкой.",
                    executedAtMs = startedAt,
                    durationMs = timeProvider.nowMs() - startedAt,
                    frameId = frameId,
                    aiDecision = aiDecision,
                    statusSnapshot = buildStatusSnapshot()
                )
            }

            val outcome: Result<Unit> = executePrimitive(cmd, bounds) { x1, y1, x2, y2 ->
                pixelX = x1
                pixelY = y1
                pixelX2 = x2
                pixelY2 = y2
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
                frameId = frameId,
                aiDecision = aiDecision,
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
        val nextTotal = current.totalCommandsExecuted + 1
        _metrics.value = current.copy(
            phase = if (stuckDetected) LoopPhase.PAUSED else LoopPhase.AWAITING_AI,
            totalCommandsExecuted = nextTotal,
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
            frameId = frameId,
            aiDecision = aiDecision,
            pixelX = pixelX,
            pixelY = pixelY,
            pixelX2 = pixelX2,
            pixelY2 = pixelY2,
            screenChanged = screenChanged,
            screen = if (cmd.expectedChange) afterFrame?.toPayload() else null,
            statusSnapshot = buildStatusSnapshot()
        )
    }

    private suspend fun executePrimitive(
        cmd: AgentCommand,
        bounds: com.brautopilot.app.core.geometry.ScreenBounds,
        onPixels: (Float?, Float?, Float?, Float?) -> Unit
    ): Result<Unit> {
        return when (cmd.type) {
        CommandType.TAP -> {
            val p = CoordinateMapper.toPixelPoint(cmd.x!!, cmd.y!!, bounds)
            onPixels(p.x, p.y, null, null)
            gestureExecutor.tap(p.x, p.y, cmd.durationMs ?: 50L)
        }

        CommandType.MULTI_TAP -> {
            val p = CoordinateMapper.toPixelPoint(cmd.x!!, cmd.y!!, bounds)
            onPixels(p.x, p.y, null, null)
            gestureExecutor.multiTap(p.x, p.y, cmd.count ?: 2, cmd.intervalMs ?: 120L)
        }

        CommandType.SWIPE -> {
            val p1 = CoordinateMapper.toPixelPoint(cmd.x1!!, cmd.y1!!, bounds)
            val p2 = CoordinateMapper.toPixelPoint(cmd.x2!!, cmd.y2!!, bounds)
            onPixels(p1.x, p1.y, p2.x, p2.y)
            gestureExecutor.swipe(p1.x, p1.y, p2.x, p2.y, cmd.durationMs ?: 300L)
        }

        CommandType.DRAG -> {
            val p1 = CoordinateMapper.toPixelPoint(cmd.x1!!, cmd.y1!!, bounds)
            val p2 = CoordinateMapper.toPixelPoint(cmd.x2!!, cmd.y2!!, bounds)
            onPixels(p1.x, p1.y, p2.x, p2.y)
            gestureExecutor.drag(
                p1.x,
                p1.y,
                p2.x,
                p2.y,
                cmd.holdBeforeDragMs ?: 260L,
                cmd.durationMs ?: 550L
            )
        }

        CommandType.HOLD -> {
            val p = CoordinateMapper.toPixelPoint(cmd.x!!, cmd.y!!, bounds)
            onPixels(p.x, p.y, null, null)
            gestureExecutor.hold(p.x, p.y, cmd.durationMs ?: 600L)
        }

        CommandType.BACK -> gestureExecutor.pressBack()

        CommandType.WAIT -> {
            delay(cmd.durationMs ?: 500L)
            Result.success(Unit)
        }

        CommandType.SEQUENCE -> {
            for ((idx, step) in cmd.steps.withIndex()) {
                if (safetyGuard.emergencyStopped) {
                    return Result.failure(IllegalStateException("Последовательность прервана аварийной остановкой на шаге #${idx + 1}"))
                }
                val stepOutcome = executePrimitive(step, bounds) { _, _, _, _ -> }
                if (stepOutcome.isFailure) {
                    return Result.failure(
                        IllegalStateException("Сбой шага #${idx + 1} (${step.type.name.lowercase()}): ${stepOutcome.exceptionOrNull()?.message}")
                    )
                }
            }
            Result.success(Unit)
        }

        else -> Result.failure(IllegalArgumentException("Unsupported command type: ${cmd.type}"))
        }
    }

    private fun summarizeCommand(cmd: AgentCommand): String = when (cmd.type) {
        CommandType.TAP -> "tap(${fmt(cmd.x)}, ${fmt(cmd.y)})"
        CommandType.MULTI_TAP -> "multi_tap(${fmt(cmd.x)}, ${fmt(cmd.y)}, x${cmd.count ?: 2})"
        CommandType.SWIPE -> "swipe(${fmt(cmd.x1)},${fmt(cmd.y1)}→${fmt(cmd.x2)},${fmt(cmd.y2)})"
        CommandType.DRAG -> "drag(${fmt(cmd.x1)},${fmt(cmd.y1)}→${fmt(cmd.x2)},${fmt(cmd.y2)})"
        CommandType.HOLD -> "hold(${fmt(cmd.x)}, ${fmt(cmd.y)}, ${cmd.durationMs ?: 600}мс)"
        CommandType.WAIT -> "wait(${cmd.durationMs ?: 500}мс)"
        CommandType.SEQUENCE -> "sequence(${cmd.steps.size} шагов)"
        else -> cmd.type.name.lowercase()
    }

    private fun fmt(v: Double?): String = if (v == null) "?" else "%.2f".format(v)

    private fun persistProgress(goal: String, step: Int, summary: String, commandType: String) {
        val m = _metrics.value
        progressStorage?.save(
            LoopProgressSnapshot(
                goal = goal,
                stepIndex = step,
                lastSummary = summary,
                lastCommandType = commandType,
                totalCommandsExecuted = m.totalCommandsExecuted,
                totalErrors = m.totalErrors,
                updatedAtMs = timeProvider.nowMs()
            )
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
