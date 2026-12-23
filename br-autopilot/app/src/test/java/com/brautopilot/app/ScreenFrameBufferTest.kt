package com.brautopilot.app

import com.brautopilot.app.core.model.ScreenFrame
import com.brautopilot.app.service.capture.ScreenFrameBuffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenFrameBufferTest {

    private fun frame(id: Long, w: Int = 720, h: Int = 1280, rot: Int = 0) = ScreenFrame(
        frameId = id,
        width = w,
        height = h,
        rotationDegrees = rot,
        capturedAtMs = 1000L + id,
        jpegBytes = byteArrayOf(1, 2, 3),
        sha256 = "sha-$id"
    )

    @Test
    fun tracksMetricsAndIgnoresZeroOverwrite() {
        val buffer = ScreenFrameBuffer()
        buffer.updateMetrics(1080, 2400, 0)
        assertEquals(Triple(1080, 2400, 0), buffer.getScreenMetrics())

        // Zero updates must not wipe known display size
        buffer.updateMetrics(0, 0, 90)
        assertEquals(Triple(1080, 2400, 90), buffer.getScreenMetrics())
    }

    @Test
    fun clearsLastErrorOnCaptureActivationAndFramePublish() {
        val buffer = ScreenFrameBuffer()
        buffer.setError("Test MediaProjection failure")
        assertEquals("Test MediaProjection failure", buffer.lastError.value)

        buffer.setCaptureActive(true)
        assertTrue(buffer.isCaptureActive.value)
        assertNull(buffer.lastError.value)

        buffer.setError("Transient frame error")
        buffer.publishFrame(frame(id = 7L, rot = 90))
        assertEquals(7L, buffer.getLatestFrame()?.frameId)
        assertEquals(90, buffer.getScreenMetrics().third)
        assertNull(buffer.lastError.value)
    }

    @Test
    fun clearResetsActiveStateFrameAndError() {
        val buffer = ScreenFrameBuffer()
        buffer.setCaptureActive(true)
        buffer.publishFrame(frame(3L))
        buffer.setError("Some error")

        buffer.clear()
        assertFalse(buffer.isCaptureActive.value)
        assertNull(buffer.getLatestFrame())
        assertNull(buffer.lastError.value)
    }
}
