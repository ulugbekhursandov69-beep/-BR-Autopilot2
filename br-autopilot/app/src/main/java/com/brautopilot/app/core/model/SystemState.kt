package com.brautopilot.app.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class BridgeConnectionState {
    @SerialName("stopped")
    STOPPED,

    @SerialName("listening_local")
    LISTENING_LOCAL,

    @SerialName("connecting_relay")
    CONNECTING_RELAY,

    @SerialName("connected_relay")
    CONNECTED_RELAY,

    @SerialName("error")
    ERROR
}

@Serializable
enum class LoopPhase {
    @SerialName("idle")
    IDLE,

    @SerialName("capturing")
    CAPTURING,

    @SerialName("awaiting_ai")
    AWAITING_AI,

    @SerialName("executing")
    EXECUTING,

    @SerialName("verifying")
    VERIFYING,

    @SerialName("paused")
    PAUSED,

    @SerialName("emergency_stopped")
    EMERGENCY_STOPPED,

    @SerialName("error")
    ERROR
}

@Serializable
data class SystemStatusSnapshot(
    val captureActive: Boolean,
    val accessibilityConnected: Boolean,
    val screenWidth: Int,
    val screenHeight: Int,
    val rotationDegrees: Int,
    val lastFrameId: Long,
    val lastFrameAtMs: Long,
    val localServerRunning: Boolean,
    val localBindAddress: String,
    val localPort: Int,
    val relayState: BridgeConnectionState,
    val relayUrlConfigured: Boolean,
    val aiBackendConfigured: Boolean = false,
    val autonomousRunning: Boolean = false,
    val autonomousGoal: String = "",
    val loopPhase: LoopPhase,
    val emergencyStopped: Boolean,
    val totalCommandsExecuted: Int,
    val totalErrors: Int,
    val activeStepTimeoutMs: Long,
    val appBrand: String = "SALAM_BRAT GAMES",
    val appVersion: String = "2.0.0",
    val externalAiConnectedNote: String = "Внешний ИИ подключается через защищённый backend/relay и OpenAI API. Ключ OpenAI в APK не хранится.",
    val timestampMs: Long
)
