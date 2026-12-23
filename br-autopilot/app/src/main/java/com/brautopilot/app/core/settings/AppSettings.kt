package com.brautopilot.app.core.settings

import kotlinx.serialization.Serializable

@Serializable
data class AppSettings(
    val backendUrl: String = "",
    val modelName: String = "gpt-4.1-mini",
    val maxDailyRequests: Int = 120,
    val maxDailyCostUsd: Double = 1.50,
    val captureMaxEdgePx: Int = 1024,
    val captureJpegQuality: Int = 72,
    val captureIntervalMs: Long = 350L,
    val maxLoopSteps: Int = 25,
    val maxLoopDurationSec: Int = 300,
    val maxConsecutiveErrors: Int = 4,
    val stuckThreshold: Int = 8,
    val requireDangerousConfirm: Boolean = true
) {
    fun sanitized(): AppSettings = copy(
        backendUrl = backendUrl.trim().trimEnd('/'),
        modelName = modelName.trim().ifBlank { "gpt-4.1-mini" },
        maxDailyRequests = maxDailyRequests.coerceIn(1, 5_000),
        maxDailyCostUsd = maxDailyCostUsd.coerceIn(0.01, 500.0),
        captureMaxEdgePx = captureMaxEdgePx.coerceIn(480, 1920),
        captureJpegQuality = captureJpegQuality.coerceIn(35, 95),
        captureIntervalMs = captureIntervalMs.coerceIn(150L, 5_000L),
        maxLoopSteps = maxLoopSteps.coerceIn(1, 500),
        maxLoopDurationSec = maxLoopDurationSec.coerceIn(15, 7_200),
        maxConsecutiveErrors = maxConsecutiveErrors.coerceIn(1, 20),
        stuckThreshold = stuckThreshold.coerceIn(2, 50)
    )

    companion object {
        val AVAILABLE_MODELS = listOf(
            "gpt-4.1-mini",
            "gpt-4.1",
            "gpt-4o-mini",
            "gpt-4o"
        )
    }
}
