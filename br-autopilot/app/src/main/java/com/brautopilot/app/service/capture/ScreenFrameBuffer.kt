package com.brautopilot.app.service.capture

import com.brautopilot.app.core.model.ScreenFrame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

interface ScreenCaptureProvider {
    val isCaptureActive: StateFlow<Boolean>
    val latestFrame: StateFlow<ScreenFrame?>
    val lastError: StateFlow<String?>
    fun getLatestFrame(): ScreenFrame?
    fun getScreenMetrics(): Triple<Int, Int, Int> // width, height, rotationDegrees
}

/**
 * Thread-safe latest-frame buffer populated by MediaProjectionCaptureService.
 */
class ScreenFrameBuffer : ScreenCaptureProvider {
    private val _isCaptureActive = MutableStateFlow(false)
    override val isCaptureActive: StateFlow<Boolean> = _isCaptureActive.asStateFlow()

    private val _latestFrame = MutableStateFlow<ScreenFrame?>(null)
    override val latestFrame: StateFlow<ScreenFrame?> = _latestFrame.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    @Volatile
    private var screenWidth: Int = 0

    @Volatile
    private var screenHeight: Int = 0

    @Volatile
    private var rotationDegrees: Int = 0

    fun setCaptureActive(active: Boolean) {
        _isCaptureActive.value = active
        if (active) {
            _lastError.value = null
        }
    }

    fun setError(message: String?) {
        _lastError.value = message
    }

    fun updateMetrics(width: Int, height: Int, rotationDeg: Int) {
        if (width > 0 && height > 0) {
            screenWidth = width
            screenHeight = height
        }
        rotationDegrees = rotationDeg
    }

    fun publishFrame(frame: ScreenFrame) {
        if (frame.width > 0 && frame.height > 0 && screenWidth == 0) {
            screenWidth = frame.width
            screenHeight = frame.height
        }
        rotationDegrees = frame.rotationDegrees
        _lastError.value = null
        _latestFrame.value = frame
    }

    override fun getLatestFrame(): ScreenFrame? = _latestFrame.value

    override fun getScreenMetrics(): Triple<Int, Int, Int> =
        Triple(screenWidth, screenHeight, rotationDegrees)

    fun clear() {
        _latestFrame.value = null
        _isCaptureActive.value = false
        _lastError.value = null
    }
}
