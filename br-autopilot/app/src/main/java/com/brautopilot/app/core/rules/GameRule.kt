package com.brautopilot.app.core.rules

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class RuleCategory {
    @SerialName("movement")
    MOVEMENT,

    @SerialName("vehicle")
    VEHICLE,

    @SerialName("gps_map")
    GPS_MAP,

    @SerialName("jobs")
    JOBS,

    @SerialName("menus")
    MENUS,

    @SerialName("npc_dialog")
    NPC_DIALOG,

    @SerialName("trading")
    TRADING,

    @SerialName("quests")
    QUESTS,

    @SerialName("other")
    OTHER
}

@Serializable
data class VerifiedAnchor(
    val label: String,
    val normX: Double,
    val normY: Double,
    val tolerance: Double = 0.03
)

/**
 * Extensible rule template for verified Black Russia UI states and workflows.
 * No fabricated coordinates are shipped by default — users or AI calibration add verified rules.
 */
@Serializable
data class GameRule(
    val id: String,
    val category: RuleCategory,
    val name: String,
    val description: String,
    val expectedScreenSignature: String = "",
    val anchors: List<VerifiedAnchor> = emptyList(),
    val verified: Boolean = false,
    val requiresUserConfirmation: Boolean = false,
    val updatedAtMs: Long = 0L
)
