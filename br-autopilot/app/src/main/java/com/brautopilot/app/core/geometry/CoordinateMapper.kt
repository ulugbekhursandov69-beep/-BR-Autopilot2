package com.brautopilot.app.core.geometry

import kotlin.math.roundToInt

data class ScreenBounds(
    val widthPx: Int,
    val heightPx: Int
) {
    val isValid: Boolean
        get() = widthPx > 0 && heightPx > 0
}

data class PixelPoint(
    val x: Float,
    val y: Float
)

/**
 * Converts resolution-independent normalized coordinates [0.0, 1.0]
 * into concrete device pixel coordinates.
 */
object CoordinateMapper {
    fun isNormalized(value: Double): Boolean =
        value.isFinite() && value in 0.0..1.0

    fun toPixelPoint(normX: Double, normY: Double, bounds: ScreenBounds): PixelPoint {
        require(bounds.isValid) { "Invalid screen bounds: ${bounds.widthPx}x${bounds.heightPx}" }
        require(isNormalized(normX)) { "Normalized x must be within [0, 1], got $normX" }
        require(isNormalized(normY)) { "Normalized y must be within [0, 1], got $normY" }

        val maxX = (bounds.widthPx - 1).coerceAtLeast(0).toDouble()
        val maxY = (bounds.heightPx - 1).coerceAtLeast(0).toDouble()
        val px = (normX * maxX).roundToInt().toFloat()
        val py = (normY * maxY).roundToInt().toFloat()
        return PixelPoint(px, py)
    }

    fun toNormalizedPoint(pixelX: Float, pixelY: Float, bounds: ScreenBounds): Pair<Double, Double> {
        require(bounds.isValid) { "Invalid screen bounds: ${bounds.widthPx}x${bounds.heightPx}" }
        val maxX = (bounds.widthPx - 1).coerceAtLeast(1).toDouble()
        val maxY = (bounds.heightPx - 1).coerceAtLeast(1).toDouble()
        val nx = (pixelX.toDouble() / maxX).coerceIn(0.0, 1.0)
        val ny = (pixelY.toDouble() / maxY).coerceIn(0.0, 1.0)
        return nx to ny
    }
}
