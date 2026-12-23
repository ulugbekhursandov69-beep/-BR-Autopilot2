package com.brautopilot.app

import com.brautopilot.app.core.model.AgentCommand
import com.brautopilot.app.core.model.CommandType
import com.brautopilot.app.core.model.RiskLevel
import com.brautopilot.app.core.security.SafetyGuard
import com.brautopilot.app.core.security.ValidationDecision
import com.brautopilot.app.util.TimeProvider
import org.junit.Assert.assertTrue
import org.junit.Test

private class SimpleClock : TimeProvider {
    override fun nowMs(): Long = 10_000L
}

class SequenceCommandTest {

    @Test
    fun validatesDragAndRejectsInvalidHoldDuration() {
        val guard = SafetyGuard(timeProvider = SimpleClock())
        val valid = AgentCommand(
            type = CommandType.DRAG,
            x1 = 0.2,
            y1 = 0.3,
            x2 = 0.7,
            y2 = 0.6,
            holdBeforeDragMs = 250L,
            durationMs = 500L
        )
        assertTrue(guard.validate(valid) is ValidationDecision.Allow)

        val invalidHold = valid.copy(holdBeforeDragMs = 5_000L)
        assertTrue(guard.validate(invalidHold) is ValidationDecision.Reject)
    }

    @Test
    fun validatesSequenceRejectsNestedAndFlagsDangerousSubStep() {
        val guard = SafetyGuard(timeProvider = SimpleClock())
        val okSeq = AgentCommand(
            type = CommandType.SEQUENCE,
            steps = listOf(
                AgentCommand(type = CommandType.TAP, x = 0.5, y = 0.5),
                AgentCommand(type = CommandType.WAIT, durationMs = 200L),
                AgentCommand(type = CommandType.DRAG, x1 = 0.3, y1 = 0.5, x2 = 0.7, y2 = 0.5)
            )
        )
        assertTrue(guard.validate(okSeq) is ValidationDecision.Allow)

        val nested = AgentCommand(
            type = CommandType.SEQUENCE,
            steps = listOf(okSeq)
        )
        assertTrue(guard.validate(nested) is ValidationDecision.Reject)

        val dangerousSeq = AgentCommand(
            type = CommandType.SEQUENCE,
            steps = listOf(
                AgentCommand(type = CommandType.TAP, x = 0.5, y = 0.5, riskLevel = RiskLevel.DANGEROUS)
            )
        )
        assertTrue(guard.validate(dangerousSeq) is ValidationDecision.NeedsConfirmation)
    }
}
