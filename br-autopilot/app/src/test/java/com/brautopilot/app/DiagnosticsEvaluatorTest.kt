package com.brautopilot.app

import com.brautopilot.app.core.diagnostics.DiagStatus
import com.brautopilot.app.core.diagnostics.DiagnosticsEvaluator
import com.brautopilot.app.core.diagnostics.DiagnosticsInput
import com.brautopilot.app.core.diagnostics.GestureTestRecord
import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticsEvaluatorTest {

    @Test
    fun producesAll13ItemsWithHonestStatuses() {
        val items = DiagnosticsEvaluator.evaluate(
            DiagnosticsInput(
                captureActive = false,
                lastFrameId = 0L,
                captureError = null,
                accessibilityConnected = true,
                accessibilityEnabledInSettings = true,
                tapTest = GestureTestRecord(DiagStatus.WORKING, "ok"),
                swipeTest = GestureTestRecord(),
                holdTest = GestureTestRecord(),
                dragTest = GestureTestRecord(),
                backTest = GestureTestRecord(),
                backendUrlConfigured = false,
                backendReachable = null,
                backendError = null,
                backendLatencyMs = 0L,
                openaiConfiguredOnBackend = null,
                internetAvailable = true,
                autonomousControllerReady = true,
                emergencyStopped = false,
                storageOk = true,
                storageError = null
            )
        )
        assertEquals(13, items.size)
        assertEquals(DiagStatus.NEEDS_PERMISSION, items.first { it.id == "media_projection" }.status)
        assertEquals(DiagStatus.WORKING, items.first { it.id == "accessibility" }.status)
        assertEquals(DiagStatus.NOT_CONFIGURED, items.first { it.id == "backend" }.status)
        assertEquals(DiagStatus.NOT_CONFIGURED, items.first { it.id == "openai" }.status)
        assertEquals(DiagStatus.WORKING, items.first { it.id == "internet" }.status)
    }
}
