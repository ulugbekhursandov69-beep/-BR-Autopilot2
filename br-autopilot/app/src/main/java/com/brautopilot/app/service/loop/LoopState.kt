package com.brautopilot.app.service.loop

import com.brautopilot.app.core.model.BridgeConnectionState
import com.brautopilot.app.core.model.LoopPhase

data class LoopMetrics(
    val phase: LoopPhase = LoopPhase.IDLE,
    val totalCommandsExecuted: Int = 0,
    val totalErrors: Int = 0,
    val lastCommandSummary: String = "",
    val lastError: String? = null,
    val stuckWarning: Boolean = false,
    val autonomousRunning: Boolean = false,
    val autonomousGoal: String = "",
    val autonomousStep: Int = 0,
    val aiBackendConfigured: Boolean = false,
    val localServerRunning: Boolean = false,
    val localBindAddress: String = "127.0.0.1",
    val localPort: Int = 8765,
    val relayState: BridgeConnectionState = BridgeConnectionState.STOPPED,
    val relayUrlConfigured: Boolean = false
)
