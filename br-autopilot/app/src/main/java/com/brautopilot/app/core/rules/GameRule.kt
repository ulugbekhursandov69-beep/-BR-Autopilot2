package com.brautopilot.app.core.rules

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class RuleCategory(val labelRu: String) {
    @SerialName("interface")
    INTERFACE("Интерфейс"),

    @SerialName("gps_map")
    GPS_MAP("GPS и карта"),

    @SerialName("movement")
    MOVEMENT("Передвижение"),

    @SerialName("vehicle")
    VEHICLE("Транспорт"),

    @SerialName("jobs")
    JOBS("Работы"),

    @SerialName("earning")
    EARNING("Заработок"),

    @SerialName("shops")
    SHOPS("Магазины"),

    @SerialName("inventory")
    INVENTORY("Инвентарь"),

    @SerialName("menus")
    MENUS("Меню"),

    @SerialName("npc_dialog")
    NPC_DIALOG("Диалоги NPC"),

    @SerialName("trading")
    TRADING("Торговля"),

    @SerialName("quests")
    QUESTS("Квесты"),

    @SerialName("objects")
    OBJECTS("Объекты"),

    @SerialName("other")
    OTHER("Другое")
}

@Serializable
data class VerifiedAnchor(
    val label: String,
    val normX: Double,
    val normY: Double,
    val tolerance: Double = 0.03
)

/**
 * Extensible knowledge base entry for verified Black Russia UI states and workflows.
 * No fabricated coordinates or mechanics are shipped — rules are added by the user
 * or calibrated against real screenshots and tracked with outcome confidence.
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
    val confidence: Double = 0.5,
    val attempts: Int = 0,
    val successes: Int = 0,
    val lastVerifiedAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)
