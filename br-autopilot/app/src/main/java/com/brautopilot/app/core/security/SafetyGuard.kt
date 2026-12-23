package com.brautopilot.app.core.security

import com.brautopilot.app.core.geometry.CoordinateMapper
import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.RiskLevel
import com.brautopilot.app.util.TimeProvider

data class SafetyConfig(
    val minDurationMs: Long = 20L,
    val maxGestureDurationMs: Long = 5_000L,
    val maxWaitDurationMs: Long = 10_000L,
    val maxMultiTapCount: Int = 5,
    val minMultiTapIntervalMs: Long = 40L,
    val maxMultiTapIntervalMs: Long = 2_000L,
    val maxDragHoldMs: Long = 2_000L,
    val maxSequenceSteps: Int = 10,
    val maxCommandsPerMinute: Int = 60,
    val maxConsecutiveUnchangedActions: Int = 8,
    val maxStepExecutionTimeoutMs: Long = 15_000L,
    val requireConfirmationForDangerous: Boolean = true
)

sealed class ValidationDecision {
    data object Allow : ValidationDecision()
    data class Reject(val reason: String, val code: String) : ValidationDecision()
    data class NeedsConfirmation(val reason: String) : ValidationDecision()
}

/**
 * Validates incoming AI commands against coordinate bounds, duration limits,
 * drag/sequence rules, rate limits, dangerous-action policy, and emergency stop state.
 */
class SafetyGuard(
    private val config: SafetyConfig = SafetyConfig(),
    private val timeProvider: TimeProvider
) {
    private val recentActionTimestamps = ArrayDeque<Long>()
    private var consecutiveUnchangedCount = 0

    @Volatile
    private var dynamicConfig: SafetyConfig = config

    @Volatile
    var emergencyStopped: Boolean = false
        private set

    fun triggerEmergencyStop() {
        emergencyStopped = true
    }

    fun resetEmergencyStop() {
        emergencyStopped = false
        synchronized(this) {
            consecutiveUnchangedCount = 0
            recentActionTimestamps.clear()
        }
    }

    fun updateConfig(
        maxConsecutiveUnchangedActions: Int? = null,
        requireConfirmationForDangerous: Boolean? = null,
        maxCommandsPerMinute: Int? = null
    ) {
        synchronized(this) {
            dynamicConfig = dynamicConfig.copy(
                maxConsecutiveUnchangedActions = maxConsecutiveUnchangedActions?.coerceIn(2, 50)
                    ?: dynamicConfig.maxConsecutiveUnchangedActions,
                requireConfirmationForDangerous = requireConfirmationForDangerous
                    ?: dynamicConfig.requireConfirmationForDangerous,
                maxCommandsPerMinute = maxCommandsPerMinute?.coerceIn(5, 180)
                    ?: dynamicConfig.maxCommandsPerMinute
            )
        }
    }

    fun getConfig(): SafetyConfig = dynamicConfig

    @Synchronized
    fun recordScreenVerification(screenChanged: Boolean): Boolean {
        if (screenChanged) {
            consecutiveUnchangedCount = 0
            return false
        }
        consecutiveUnchangedCount += 1
        return consecutiveUnchangedCount >= dynamicConfig.maxConsecutiveUnchangedActions
    }

    @Synchronized
    fun validate(command: AgentCommand): ValidationDecision {
        val cfg = dynamicConfig
        if (command.type == CommandType.EMERGENCY_STOP) {
            return ValidationDecision.Allow
        }

        if (command.type == CommandType.GET_STATUS || command.type == CommandType.GET_SCREEN) {
            return ValidationDecision.Allow
        }

        if (emergencyStopped) {
            return ValidationDecision.Reject(
                reason = "Активна аварийная остановка. Сбросьте блокировку вручную в приложении.",
                code = "EMERGENCY_STOPPED"
            )
        }

        val hasDangerousSubStep = command.type == CommandType.SEQUENCE &&
            command.steps.any { it.riskLevel == RiskLevel.DANGEROUS }

        if (cfg.requireConfirmationForDangerous &&
            (command.riskLevel == RiskLevel.DANGEROUS || hasDangerousSubStep) &&
            !command.confirmedByUser
        ) {
            val detail = command.note?.takeIf { it.isNotBlank() } ?: command.type.name.lowercase()
            return ValidationDecision.NeedsConfirmation(
                reason = "Опасное действие ($detail) требует ручного подтверждения пользователя."
            )
        }

        // Validate parameters per command type (recursive for SEQUENCE)
        val paramError = validateParameters(command, cfg, depth = 0)
        if (paramError != null) {
            return ValidationDecision.Reject(paramError, "INVALID_PARAMS")
        }

        // Rate limiting for mutating input commands
        val now = timeProvider.nowMs()
        val windowStart = now - 60_000L
        while (recentActionTimestamps.isNotEmpty() && recentActionTimestamps.first() < windowStart) {
            recentActionTimestamps.removeFirst()
        }
        if (recentActionTimestamps.size >= cfg.maxCommandsPerMinute) {
            return ValidationDecision.Reject(
                reason = "Превышен лимит частоты команд (${cfg.maxCommandsPerMinute}/мин).",
                code = "RATE_LIMITED"
            )
        }
        recentActionTimestamps.addLast(now)
        return ValidationDecision.Allow
    }

    private fun validateParameters(cmd: AgentCommand, cfg: SafetyConfig, depth: Int): String? {
        return when (cmd.type) {
            CommandType.TAP -> {
                val x = cmd.x ?: return "Отсутствует координата x"
                val y = cmd.y ?: return "Отсутствует координата y"
                if (!CoordinateMapper.isNormalized(x) || !CoordinateMapper.isNormalized(y)) {
                    "Координаты tap(x, y) должны быть в диапазоне [0.0, 1.0]"
                } else null
            }

            CommandType.MULTI_TAP -> {
                val x = cmd.x ?: return "Отсутствует координата x"
                val y = cmd.y ?: return "Отсутствует координата y"
                if (!CoordinateMapper.isNormalized(x) || !CoordinateMapper.isNormalized(y)) {
                    return "Координаты multi_tap(x, y) должны быть в диапазоне [0.0, 1.0]"
                }
                val count = cmd.count ?: 2
                if (count !in 2..cfg.maxMultiTapCount) {
                    return "count должен быть в диапазоне [2, ${cfg.maxMultiTapCount}]"
                }
                val interval = cmd.intervalMs ?: 120L
                if (interval !in cfg.minMultiTapIntervalMs..cfg.maxMultiTapIntervalMs) {
                    return "intervalMs должен быть в диапазоне [${cfg.minMultiTapIntervalMs}, ${cfg.maxMultiTapIntervalMs}]"
                }
                null
            }

            CommandType.SWIPE -> {
                val x1 = cmd.x1 ?: return "Отсутствует x1"
                val y1 = cmd.y1 ?: return "Отсутствует y1"
                val x2 = cmd.x2 ?: return "Отсутствует x2"
                val y2 = cmd.y2 ?: return "Отсутствует y2"
                if (!CoordinateMapper.isNormalized(x1) || !CoordinateMapper.isNormalized(y1) ||
                    !CoordinateMapper.isNormalized(x2) || !CoordinateMapper.isNormalized(y2)
                ) {
                    return "Координаты swipe(x1, y1, x2, y2) должны быть в диапазоне [0.0, 1.0]"
                }
                val duration = cmd.durationMs ?: 300L
                if (duration !in cfg.minDurationMs..cfg.maxGestureDurationMs) {
                    return "durationMs должен быть в диапазоне [${cfg.minDurationMs}, ${cfg.maxGestureDurationMs}]"
                }
                null
            }

            CommandType.DRAG -> {
                val x1 = cmd.x1 ?: return "Отсутствует x1"
                val y1 = cmd.y1 ?: return "Отсутствует y1"
                val x2 = cmd.x2 ?: return "Отсутствует x2"
                val y2 = cmd.y2 ?: return "Отсутствует y2"
                if (!CoordinateMapper.isNormalized(x1) || !CoordinateMapper.isNormalized(y1) ||
                    !CoordinateMapper.isNormalized(x2) || !CoordinateMapper.isNormalized(y2)
                ) {
                    return "Координаты drag(x1, y1, x2, y2) должны быть в диапазоне [0.0, 1.0]"
                }
                val holdBefore = cmd.holdBeforeDragMs ?: 260L
                if (holdBefore !in cfg.minDurationMs..cfg.maxDragHoldMs) {
                    return "holdBeforeDragMs должен быть в диапазоне [${cfg.minDurationMs}, ${cfg.maxDragHoldMs}]"
                }
                val moveDuration = cmd.durationMs ?: 550L
                if (moveDuration !in cfg.minDurationMs..cfg.maxGestureDurationMs) {
                    return "durationMs для drag должен быть в диапазоне [${cfg.minDurationMs}, ${cfg.maxGestureDurationMs}]"
                }
                null
            }

            CommandType.HOLD -> {
                val x = cmd.x ?: return "Отсутствует координата x"
                val y = cmd.y ?: return "Отсутствует координата y"
                if (!CoordinateMapper.isNormalized(x) || !CoordinateMapper.isNormalized(y)) {
                    return "Координаты hold(x, y) должны быть в диапазоне [0.0, 1.0]"
                }
                val duration = cmd.durationMs ?: 600L
                if (duration !in cfg.minDurationMs..cfg.maxGestureDurationMs) {
                    return "durationMs должен быть в диапазоне [${cfg.minDurationMs}, ${cfg.maxGestureDurationMs}]"
                }
                null
            }

            CommandType.WAIT -> {
                val duration = cmd.durationMs ?: 500L
                if (duration !in 0L..cfg.maxWaitDurationMs) {
                    return "durationMs для wait должен быть в диапазоне [0, ${cfg.maxWaitDurationMs}]"
                }
                null
            }

            CommandType.SEQUENCE -> {
                if (depth > 0) {
                    return "Вложенные команды sequence запрещены."
                }
                if (cmd.steps.isEmpty()) {
                    return "Команда sequence не содержит шагов."
                }
                if (cmd.steps.size > cfg.maxSequenceSteps) {
                    return "Количество шагов sequence превышает лимит (${cfg.maxSequenceSteps})."
                }
                for ((index, step) in cmd.steps.withIndex()) {
                    if (step.type == CommandType.SEQUENCE ||
                        step.type == CommandType.EMERGENCY_STOP ||
                        step.type == CommandType.GET_SCREEN ||
                        step.type == CommandType.GET_STATUS
                    ) {
                        return "Шаг #${index + 1} (${step.type.name.lowercase()}) недопустим внутри sequence."
                    }
                    val stepError = validateParameters(step, cfg, depth = 1)
                    if (stepError != null) {
                        return "Ошибка в шаге #${index + 1} (${step.type.name.lowercase()}): $stepError"
                    }
                }
                null
            }

            CommandType.BACK,
            CommandType.GET_SCREEN,
            CommandType.GET_STATUS,
            CommandType.EMERGENCY_STOP -> null
        }
    }
}
