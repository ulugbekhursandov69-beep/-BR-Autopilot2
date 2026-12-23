package com.brautopilot.app

import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.RiskLevel
import com.brautopilot.app.core.security.SafetyConfig
import com.brautopilot.app.core.security.SafetyGuard
import com.brautopilot.app.core.security.ValidationDecision
import com.brautopilot.app.util.TimeProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeClock(var currentMs: Long = 1_000L) : TimeProvider {
    override fun nowMs(): Long = currentMs
}

class SafetyGuardTest {

    @Test
    fun allowsValidNormalizedTapAndRejectsOutOfRange() {
        val guard = SafetyGuard(timeProvider = FakeClock())
        assertTrue(guard.validate(AgentCommand(type = CommandType.TAP, x = 0.5, y = 0.5)) is ValidationDecision.Allow)
        assertTrue(guard.validate(AgentCommand(type = CommandType.TAP, x = 1.5, y = 0.5)) is ValidationDecision.Reject)
    }

    @Test
    fun requiresConfirmationForDangerousActionsUntilApproved() {
        val guard = SafetyGuard(timeProvider = FakeClock())
        val dangerous = AgentCommand(
            type = CommandType.TAP,
            x = 0.5,
            y = 0.5,
            riskLevel = RiskLevel.DANGEROUS,
            confirmedByUser = false,
            note = "Подтверждение покупки"
        )
        assertTrue(guard.validate(dangerous) is ValidationDecision.NeedsConfirmation)
        assertTrue(guard.validate(dangerous.copy(confirmedByUser = true)) is ValidationDecision.Allow)
    }

    @Test
    fun enforcesEmergencyStopAndAllowsOnlyReadOrStopCommands() {
        val guard = SafetyGuard(timeProvider = FakeClock())
        guard.triggerEmergencyStop()

        assertTrue(guard.validate(AgentCommand(type = CommandType.TAP, x = 0.5, y = 0.5)) is ValidationDecision.Reject)
        assertTrue(guard.validate(AgentCommand(type = CommandType.GET_STATUS)) is ValidationDecision.Allow)
        assertTrue(guard.validate(AgentCommand(type = CommandType.GET_SCREEN)) is ValidationDecision.Allow)
        assertTrue(guard.validate(AgentCommand(type = CommandType.EMERGENCY_STOP)) is ValidationDecision.Allow)

        guard.resetEmergencyStop()
        assertTrue(guard.validate(AgentCommand(type = CommandType.TAP, x = 0.5, y = 0.5)) is ValidationDecision.Allow)
    }

    @Test
    fun enforcesRateLimitAndResetsAfterWindow() {
        val clock = FakeClock(10_000L)
        val guard = SafetyGuard(SafetyConfig(maxCommandsPerMinute = 2), clock)

        assertTrue(guard.validate(AgentCommand(type = CommandType.BACK)) is ValidationDecision.Allow)
        assertTrue(guard.validate(AgentCommand(type = CommandType.BACK)) is ValidationDecision.Allow)
        assertTrue(guard.validate(AgentCommand(type = CommandType.BACK)) is ValidationDecision.Reject)

        clock.currentMs += 61_000L
        assertTrue(guard.validate(AgentCommand(type = CommandType.BACK)) is ValidationDecision.Allow)
    }

    @Test
    fun detectsStuckScreenAfterConsecutiveUnchangedActions() {
        val guard = SafetyGuard(SafetyConfig(maxConsecutiveUnchangedActions = 3), FakeClock())
        assertFalse(guard.recordScreenVerification(false))
        assertFalse(guard.recordScreenVerification(false))
        assertTrue(guard.recordScreenVerification(false))
        assertFalse(guard.recordScreenVerification(true))
    }
}
