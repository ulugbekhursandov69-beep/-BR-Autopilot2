package com.brautopilot.app.service.accessibility

import com.brautopilot.app.core.geometry.ScreenBounds

interface GestureExecutor {
    fun isConnected(): Boolean
    fun getScreenBounds(): ScreenBounds
    suspend fun tap(x: Float, y: Float, durationMs: Long = 50L): Result<Unit>
    suspend fun multiTap(x: Float, y: Float, count: Int, intervalMs: Long): Result<Unit>
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Result<Unit>
    suspend fun drag(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        holdBeforeDragMs: Long = 260L,
        moveDurationMs: Long = 550L
    ): Result<Unit>
    suspend fun hold(x: Float, y: Float, durationMs: Long): Result<Unit>
    suspend fun pressBack(): Result<Unit>
}
