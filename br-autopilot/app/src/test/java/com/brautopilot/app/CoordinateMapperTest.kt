package com.brautopilot.app

import com.brautopilot.app.core.geometry.CoordinateMapper
import com.brautopilot.app.core.geometry.ScreenBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoordinateMapperTest {

    @Test
    fun mapsNormalizedCornersAndCenterAccurately() {
        val bounds = ScreenBounds(widthPx = 1080, heightPx = 2400)

        val topLeft = CoordinateMapper.toPixelPoint(0.0, 0.0, bounds)
        assertEquals(0f, topLeft.x, 0.001f)
        assertEquals(0f, topLeft.y, 0.001f)

        val bottomRight = CoordinateMapper.toPixelPoint(1.0, 1.0, bounds)
        assertEquals(1079f, bottomRight.x, 0.001f)
        assertEquals(2399f, bottomRight.y, 0.001f)

        val center = CoordinateMapper.toPixelPoint(0.5, 0.5, bounds)
        assertEquals(540f, center.x, 0.001f)
        assertEquals(1200f, center.y, 0.001f)
    }

    @Test
    fun worksInLandscapeOrientation() {
        val landscape = ScreenBounds(widthPx = 2400, heightPx = 1080)
        val point = CoordinateMapper.toPixelPoint(0.25, 0.75, landscape)
        assertEquals(600f, point.x, 0.5f)
        assertEquals(809f, point.y, 0.5f)
    }

    @Test
    fun roundTripsPixelToNormalizedCoordinates() {
        val bounds = ScreenBounds(widthPx = 1080, heightPx = 2400)
        val (nx, ny) = CoordinateMapper.toNormalizedPoint(540f, 1200f, bounds)
        assertEquals(0.5, nx, 0.002)
        assertEquals(0.5, ny, 0.002)
    }

    @Test
    fun rejectsOutOfBoundsOrNonFiniteCoordinates() {
        assertFalse(CoordinateMapper.isNormalized(-0.01))
        assertFalse(CoordinateMapper.isNormalized(1.01))
        assertFalse(CoordinateMapper.isNormalized(Double.NaN))
        assertFalse(CoordinateMapper.isNormalized(Double.POSITIVE_INFINITY))
        assertTrue(CoordinateMapper.isNormalized(0.0))
        assertTrue(CoordinateMapper.isNormalized(1.0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun throwsOnInvalidScreenBounds() {
        CoordinateMapper.toPixelPoint(0.5, 0.5, ScreenBounds(0, 1080))
    }
}
