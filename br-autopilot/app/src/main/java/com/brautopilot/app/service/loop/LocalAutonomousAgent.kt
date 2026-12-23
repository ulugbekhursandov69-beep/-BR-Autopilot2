package com.brautopilot.app.service.loop

import com.brautopilot.app.core.localai.DeviceLoadMonitor
import com.brautopilot.app.core.localai.LocalDecisionEngine
import com.brautopilot.app.core.localai.LocalExperienceStore
import com.brautopilot.app.core.vision.LocalScreenVision
import com.brautopilot.app.core.rules.GameRuleRepository
import com.brautopilot.app.core.localai.LocalVisionEngine
import com.brautopilot.app.core.security.SafetyGuard
import com.brautopilot.app.core.model.CommandStatus
import com.brautopilot.app.service.accessibility.GestureExecutor
import com.brautopilot.app.service.capture.ScreenCaptureProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

data class LocalAgentStatus(
    val running: Boolean = false,
    val phase: String = "Ожидание",
    val goal: String = "",
    val step: Int = 0,
    val observation: String = "",
    val currentTask: String = "",
    val lastAction: String = "",
    val lastResult: String = "",
    val error: String? = null,
    val lastInferenceMs: Long = 0L,
    val averageInferenceMs: Long = 0L,
    val availableRamMb: Long = 0L,
    val processRamMb: Long = 0L,
    val cpuUsagePercent: Float = 0f,
    val thermalStatus: Int = 0,
    val experiences: Long = 0L,
    val successfulExperiences: Long = 0L
)

class LocalAutonomousAgent(
    private val capture: ScreenCaptureProvider,
    private val gestures: GestureExecutor,
    private val loopController: AutonomousLoopController,
    private val safetyGuard: SafetyGuard,
    private val vision: LocalVisionEngine,
    private val decisionEngine: LocalDecisionEngine,
    private val memory: LocalExperienceStore,
    private val ocr: LocalScreenVision,
    private val loadMonitor: DeviceLoadMonitor,
    private val ruleRepository: GameRuleRepository
) {
    private val active = AtomicBoolean(false)
    private var job: Job? = null
    private val _status = MutableStateFlow(LocalAgentStatus())
    val status: StateFlow<LocalAgentStatus> = _status.asStateFlow()

    fun start(scope: CoroutineScope, goal: String): Result<Unit> {
        val cleanGoal = goal.trim().take(300)
        if (cleanGoal.isBlank()) return Result.failure(IllegalArgumentException("Укажи игровую цель."))
        if (!vision.isReady()) return Result.failure(IllegalStateException("Сначала загрузи и запусти локальную модель."))
        if (!capture.isCaptureActive.value || capture.getLatestFrame() == null) {
            return Result.failure(IllegalStateException("Сначала включи захват экрана и дождись первого кадра."))
        }
        if (!gestures.isConnected()) return Result.failure(IllegalStateException("Включи Accessibility Service."))
        if (loopController.buildStatusSnapshot().emergencyStopped) {
            return Result.failure(IllegalStateException("Сбрось аварийную остановку перед запуском."))
        }
        if (job?.isCompleted == false) return Result.failure(IllegalStateException("Предыдущая сессия ещё завершает остановку."))
        if (!active.compareAndSet(false, true)) return Result.failure(IllegalStateException("Локальный агент уже работает."))

        val previousDangerousConfirmation = safetyGuard.getConfig().requireConfirmationForDangerous
        safetyGuard.updateConfig(requireConfirmationForDangerous = true)
        _status.value = LocalAgentStatus(running = true, phase = "Подготовка", goal = cleanGoal)
        job = scope.launch {
            val startedAt = System.currentTimeMillis()
            var step = 0
            var failures = 0
            var unchanged = 0
            var observationOnlyCount = 0
            var totalInferenceMs = 0L
            var inferenceCount = 0
            var previousFeedback: String? = null
            var lastFrameId = -1L
            try {
                while (isActive && active.get() && !loopController.buildStatusSnapshot().emergencyStopped) {
                    if (step >= MAX_STEPS || System.currentTimeMillis() - startedAt >= MAX_SESSION_MS) {
                        update(phase = "Пауза: достигнут лимит сессии")
                        break
                    }
                    val load = loadMonitor.snapshot()
                    _status.value = _status.value.copy(
                        availableRamMb = load.availableRamBytes / (1024L * 1024L),
                        thermalStatus = load.thermalStatus,
                        processRamMb = load.processRamMb,
                        cpuUsagePercent = load.cpuUsagePercent
                    )
                    if (load.shouldPauseInference) {
                        update(phase = "Пауза: высокая нагрузка / нехватка RAM")
                        delay(load.recommendedDelayMs)
                        continue
                    }
                    if (!capture.isCaptureActive.value || !gestures.isConnected()) {
                        update(phase = "Пауза: потеря захвата экрана или Accessibility")
                        delay(1_500L)
                        continue
                    }

                    val frame = capture.getLatestFrame()
                    if (frame == null || frame.frameId == lastFrameId) {
                        update(phase = "Ожидание нового кадра")
                        delay(500L)
                        continue
                    }
                    lastFrameId = frame.frameId
                    update(phase = "Анализ экрана")

                    val ocrText = ocr.recognize(frame).text
                    val prompt = decisionEngine.buildPrompt(
                        goal = cleanGoal,
                        previousFeedback = previousFeedback,
                        recentExperience = memory.recent(cleanGoal),
                        ocrText = ocrText,
                        step = step + 1,
                        verifiedRules = ruleRepository.rules.value
                            .filter { it.verified }
                            .sortedByDescending { it.confidence }
                            .take(12)
                            .map { rule ->
                                "${rule.category.labelRu}: ${rule.name} — ${rule.description} (уверенность ${"%.2f".format(rule.confidence)})"
                            }
                    )
                    val inferenceStarted = System.nanoTime()
                    val raw = vision.analyzeJpeg(frame.jpegBytes, prompt)
                    val inferenceMs = (System.nanoTime() - inferenceStarted) / 1_000_000L
                    totalInferenceMs += inferenceMs
                    inferenceCount++
                    val average = totalInferenceMs / inferenceCount
                    val parsed = decisionEngine.parse(raw, ocrText)
                    if (parsed.isFailure) {
                        failures++
                        val error = parsed.exceptionOrNull()?.message ?: "Ответ модели не распознан."
                        memory.record(cleanGoal, raw.take(600), null, "parse_error:$error", frame.sha256, inferenceMs)
                        _status.value = _status.value.copy(
                            phase = "Повторный анализ",
                            error = error,
                            lastInferenceMs = inferenceMs,
                            averageInferenceMs = average
                        )
                        previousFeedback = "Ответ не прошёл проверку структуры. Не выполняй действие."
                        if (failures >= MAX_FAILURES) {
                            update(phase = "Остановлено: слишком много ошибок анализа")
                            break
                        }
                        delay(load.recommendedDelayMs)
                        continue
                    }

                    val decision = parsed.getOrThrow()
                    _status.value = _status.value.copy(
                        observation = decision.observation,
                        currentTask = decision.task,
                        lastInferenceMs = inferenceMs,
                        averageInferenceMs = average,
                        error = null
                    )
                    if (decision.goalComplete) {
                        memory.record(cleanGoal, decision.observation, null, "success:goal_complete", frame.sha256, inferenceMs)
                        update(phase = "Цель завершена")
                        break
                    }
                    val command = decision.command
                    if (command == null) {
                        observationOnlyCount++
                        memory.record(cleanGoal, decision.observation, null, "observe_only", frame.sha256, inferenceMs)
                        previousFeedback = "Наблюдение принято. Команда не выдана; продолжи анализ без догадок."
                        update(phase = "Недостаточно уверенности — повторное наблюдение")
                        if (observationOnlyCount >= MAX_OBSERVATION_ONLY) {
                            update(phase = "Пауза: модель не нашла безопасного действия")
                            break
                        }
                        delay(load.recommendedDelayMs)
                        continue
                    }
                    observationOnlyCount = 0

                    update(
                        phase = "Проверка безопасности",
                        lastAction = command.type.name.lowercase()
                    )
                    val result = loopController.executeCommand(
                        command.copy(reasoning = decision.observation),
                        sourceFrameId = frame.frameId,
                        aiDecision = "Локальная SmolVLM2: ${decision.observation}"
                    )
                    step++
                    val outcome = when {
                        result.status == CommandStatus.NEEDS_CONFIRMATION -> "needs_confirmation"
                        result.status == CommandStatus.OK && result.screenChanged == true -> "success:screen_changed"
                        result.status == CommandStatus.OK -> "uncertain:no_screen_change"
                        else -> "failed:${result.status.name.lowercase()}"
                    }
                    memory.record(cleanGoal, decision.observation, command, outcome, frame.sha256, inferenceMs)
                    val stats = memory.stats()
                    _status.value = _status.value.copy(
                        step = step,
                        lastResult = result.message,
                        experiences = stats.first,
                        successfulExperiences = stats.second
                    )

                    when (result.status) {
                        CommandStatus.NEEDS_CONFIRMATION -> {
                            previousFeedback = "Действие требует ручного подтверждения; автоматическое продолжение остановлено."
                            update(phase = "Ожидается ручное подтверждение")
                            break
                        }
                        CommandStatus.EMERGENCY_STOPPED -> {
                            update(phase = "Аварийная остановка")
                            break
                        }
                        CommandStatus.OK -> {
                            failures = 0
                            unchanged = if (result.screenChanged == true) 0 else unchanged + 1
                            previousFeedback = "Команда ${command.type.name.lowercase()}: ${result.message}; screenChanged=${result.screenChanged}."
                            update(phase = "Проверка результата")
                            if (unchanged >= MAX_UNCHANGED_ACTIONS) {
                                update(phase = "Пауза: обнаружено повторение без прогресса")
                                break
                            }
                        }
                        else -> {
                            failures++
                            previousFeedback = "Действие не выполнено: ${result.message}. Выбери другой безопасный вариант."
                            if (failures >= MAX_FAILURES) {
                                update(phase = "Остановлено: слишком много ошибок действий")
                                break
                            }
                        }
                    }
                    delay(load.recommendedDelayMs)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Throwable) {
                update(phase = "Ошибка локального агента", error = error.message ?: error.javaClass.simpleName)
            } finally {
                active.set(false)
                safetyGuard.updateConfig(requireConfirmationForDangerous = previousDangerousConfirmation)
                _status.value = _status.value.copy(running = false)
            }
        }
        return Result.success(Unit)
    }

    fun stop(reason: String = "Остановлено пользователем") {
        active.set(false)
        job?.cancel()
        job = null
        _status.value = _status.value.copy(running = false, phase = reason)
    }

    private fun update(phase: String, error: String? = null, lastAction: String? = null) {
        _status.value = _status.value.copy(
            phase = phase,
            error = error,
            lastAction = lastAction ?: _status.value.lastAction
        )
    }

    companion object {
        private const val MAX_STEPS = 150
        private const val MAX_SESSION_MS = 90 * 60 * 1_000L
        private const val MAX_FAILURES = 4
        private const val MAX_UNCHANGED_ACTIONS = 4
        private const val MAX_OBSERVATION_ONLY = 6
    }
}
