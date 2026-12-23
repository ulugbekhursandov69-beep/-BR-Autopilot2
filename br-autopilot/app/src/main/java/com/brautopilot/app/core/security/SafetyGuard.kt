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
    val maxCommandsPerMinute: Int = 60,
    val maxConsecutiveUnchangedActions: Int = 8,
    val maxStepExecutionTimeoutMs: Long = 12_000L,
    val requireConfirmationForDangerous: Boolean = true
)

sealed class ValidationDecision {
    data object Allow : ValidationDecision()
    data class Reject(val reason: String, val code: String) : ValidationDecision()
    data class NeedsConfirmation(val reason: String) : ValidationDecision()
}

/**
 * Validates incoming AI commands against coordinate bounds, duration limits,
 * rate limits, dangerous-action policy, and emergency stop state.
 */
class SafetyGuard(
    private val config: SafetyConfig = SafetyConfig(),
    private val timeProvider: TimeProvider
) {
    private val recentActionTimestamps = ArrayDeque<Long>()
    private var consecutiveUnchangedCount = 0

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

    fun getConfig(): SafetyConfig = config

    @Synchronized
    fun recordScreenVerification(screenChanged: Boolean): Boolean {
        if (screenChanged) {
            consecutiveUnchangedCount = 0
            return false
        }
        consecutiveUnchangedCount += 1
        return consecutiveUnchangedCount >= config.maxConsecutiveUnchangedActions
    }

    @Synchronized
    fun validate(command: AgentCommand): ValidationDecision {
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

        if (config.requireConfirmationForDangerous &&
            command.riskLevel == RiskLevel.DANGEROUS &&
            !command.confirmedByUser
        ) {
            val detail = command.note?.takeIf { it.isNotBlank() } ?: command.type.name.lowercase()
            return ValidationDecision.NeedsConfirmation(
                reason = "Опасное действие ($detail) требует ручного подтверждения пользователя."
            )
        }

        // Validate parameters per command type
        val paramError = validateParameters(command)
        if (paramError != null) {
            return ValidationDecision.Reject(paramError, "INVALID_PARAMS")
        }

        // Rate limiting for mutating input commands
        val now = timeProvider.nowMs()
        val windowStart = now - 60_000L
        while (recentActionTimestamps.isNotEmpty() && recentActionTimestamps.first() < windowStart) {
            recentActionTimestamps.removeFirst()
        }
        if (recentActionTimestamps.size >= config.maxCommandsPerMinute) {
            return ValidationDecision.Reject(
                reason = "Превышен лимит частоты команд (${config.maxCommandsPerMinute}/мин).",
                code = "RATE_LIMITED"
            )
        }
        recentActionTimestamps.addLast(now)
        return ValidationDecision.Allow
    }

    private fun validateParameters(cmd: AgentCommand): String? {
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
                if (count !in 2..config.maxMultiTapCount) {
                    return "count должен быть в диапазоне [2, ${config.maxMultiTapCount}]"
                }
                val interval = cmd.intervalMs ?: 120L
                if (interval !in config.minMultiTapIntervalMs..config.maxMultiTapIntervalMs) {
                    return "intervalMs должен быть в диапазоне [${config.minMultiTapIntervalMs}, ${config.maxMultiTapIntervalMs}]"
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
                if (duration !in config.minDurationMs..config.maxGestureDurationMs) {
                    return "durationMs должен быть в диапазоне [${config.minDurationMs}, ${config.maxGestureDurationMs}]"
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
                if (duration !in config.minDurationMs..config.maxGestureDurationMs) {
                    return "durationMs должен быть в диапазоне [${config.minDurationMs}, ${config.maxGestureDurationMs}]"
                }
                null
            }

            CommandType.WAIT -> {
                val duration = cmd.durationMs ?: 500L
                if (duration !in 0L..config.maxWaitDurationMs) {
                    return "durationMs для wait должен быть в диапазоне [0, ${config.maxWaitDurationMs}]"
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
