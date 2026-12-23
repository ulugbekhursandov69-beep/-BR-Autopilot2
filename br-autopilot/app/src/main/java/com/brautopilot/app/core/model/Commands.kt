package com.brautopilot.app.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class CommandType {
    @SerialName("tap")
    TAP,

    @SerialName("multi_tap")
    MULTI_TAP,

    @SerialName("swipe")
    SWIPE,

    @SerialName("drag")
    DRAG,

    @SerialName("hold")
    HOLD,

    @SerialName("back")
    BACK,

    @SerialName("wait")
    WAIT,

    @SerialName("sequence")
    SEQUENCE,

    @SerialName("get_screen")
    GET_SCREEN,

    @SerialName("get_status")
    GET_STATUS,

    @SerialName("emergency_stop")
    EMERGENCY_STOP
}

@Serializable
enum class RiskLevel {
    @SerialName("normal")
    NORMAL,

    @SerialName("dangerous")
    DANGEROUS
}

/**
 * Unified command payload accepted by HTTP, WebSocket, WSS relay, Backend AI client, and Test Lab.
 * All screen coordinates (x, y, x1, y1, x2, y2) are normalized to [0.0, 1.0].
 */
@Serializable
data class AgentCommand(
    val id: String = "",
    val type: CommandType,
    val x: Double? = null,
    val y: Double? = null,
    val x1: Double? = null,
    val y1: Double? = null,
    val x2: Double? = null,
    val y2: Double? = null,
    val durationMs: Long? = null,
    val holdBeforeDragMs: Long? = null,
    val count: Int? = null,
    val intervalMs: Long? = null,
    val steps: List<AgentCommand> = emptyList(),
    val note: String? = null,
    val reasoning: String? = null,
    val expectedChange: Boolean = false,
    val riskLevel: RiskLevel = RiskLevel.NORMAL,
    val confirmedByUser: Boolean = false,
    val requestedAtMs: Long? = null
)

@Serializable
enum class CommandStatus {
    @SerialName("ok")
    OK,

    @SerialName("error")
    ERROR,

    @SerialName("rejected")
    REJECTED,

    @SerialName("needs_confirmation")
    NEEDS_CONFIRMATION,

    @SerialName("timeout")
    TIMEOUT,

    @SerialName("emergency_stopped")
    EMERGENCY_STOPPED
}

@Serializable
data class CommandResult(
    val commandId: String,
    val type: CommandType,
    val status: CommandStatus,
    val message: String,
    val executedAtMs: Long,
    val durationMs: Long,
    val frameId: Long? = null,
    val aiDecision: String? = null,
    val pixelX: Float? = null,
    val pixelY: Float? = null,
    val pixelX2: Float? = null,
    val pixelY2: Float? = null,
    val screenChanged: Boolean? = null,
    val screen: ScreenPayload? = null,
    val statusSnapshot: SystemStatusSnapshot? = null
)

@Serializable
data class ScreenPayload(
    val frameId: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val capturedAtMs: Long,
    val mimeType: String,
    val sha256: String,
    val imageBase64: String
)

@Serializable
data class ApiErrorResponse(
    val error: String,
    val code: String
)

@Serializable
data class PendingConfirmation(
    val commandId: String,
    val command: AgentCommand,
    val reason: String,
    val createdAtMs: Long
)

@Serializable
data class RelayEnvelope(
    val event: String,
    val command: AgentCommand? = null,
    val result: CommandResult? = null,
    val status: SystemStatusSnapshot? = null,
    val screen: ScreenPayload? = null,
    val timestampMs: Long = 0L
)
