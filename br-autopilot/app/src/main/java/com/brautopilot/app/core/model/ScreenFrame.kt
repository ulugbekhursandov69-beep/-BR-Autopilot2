package com.brautopilot.app.core.model

data class ScreenFrame(
    val frameId: Long,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val capturedAtMs: Long,
    val jpegBytes: ByteArray,
    val sha256: String
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ScreenFrame) return false
        return frameId == other.frameId &&
            width == other.width &&
            height == other.height &&
            rotationDegrees == other.rotationDegrees &&
            capturedAtMs == other.capturedAtMs &&
            sha256 == other.sha256
    }

    override fun hashCode(): Int {
        var result = frameId.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + rotationDegrees
        result = 31 * result + capturedAtMs.hashCode()
        result = 31 * result + sha256.hashCode()
        return result
    }
}
