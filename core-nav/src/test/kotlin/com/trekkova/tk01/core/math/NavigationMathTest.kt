package com.trekkova.tk01.core.math

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NavigationMathTest {
    @Test
    fun `distanceMeters returns zero for identical coordinates and accurate WGS84 Vincenty span`() {
        val zero = NavigationMath.distanceMeters(-6.2000, 106.8166, -6.2000, 106.8166)
        assertEquals(0.0, zero, 1e-6)

        // WGS84 ellipsoid 0.001 deg latitude at equator is ~110.574 m (vs 111.319 m along equator)
        val meridional = NavigationMath.distanceMeters(0.0, 0.0, 0.001, 0.0)
        assertEquals(110.574, meridional, 0.05)

        val equatorial = NavigationMath.distanceMeters(0.0, 0.0, 0.0, 0.001)
        assertEquals(111.319, equatorial, 0.05)

        // High-latitude 1 deg longitude span (~55.80 km at 60 deg N)
        val highLat = NavigationMath.distanceMeters(60.0, 0.0, 60.0, 1.0)
        assertEquals(55_800.0, highLat, 5.0)
    }

    @Test
    fun `forwardBearingDeg matches cardinal directions`() {
        assertEquals(0.0, NavigationMath.forwardBearingDeg(0.0, 0.0, 0.01, 0.0), 0.1)
        assertEquals(90.0, NavigationMath.forwardBearingDeg(0.0, 0.0, 0.0, 0.01), 0.1)
        assertEquals(180.0, NavigationMath.forwardBearingDeg(0.01, 0.0, 0.0, 0.0), 0.1)
        assertEquals(270.0, NavigationMath.forwardBearingDeg(0.0, 0.01, 0.0, 0.0), 0.1)
    }

    @Test
    fun `relativeArrowDeg wraps cleanly across 0 and 360`() {
        assertEquals(20.0f, NavigationMath.relativeArrowDeg(10.0, 350.0), 1e-4f)
        assertEquals(340.0f, NavigationMath.relativeArrowDeg(350.0, 10.0), 1e-4f)
        assertEquals(0.0f, NavigationMath.relativeArrowDeg(135.0, 135.0), 1e-4f)
    }

    @Test
    fun `projectToCanvasInto rotates heading-up properly`() {
        val out = FloatArray(2)
        // User at equator facing East (90 deg). Target is ~111.32m due East (0.001 deg lon).
        NavigationMath.projectToCanvasInto(
            latPointDeg = 0.0,
            lonPointDeg = 0.001,
            latUserDeg = 0.0,
            lonUserDeg = 0.0,
            rangeScaleMeters = 250,
            radarRadiusPx = 250f,
            smoothedHeadingDeg = 90.0,
            centerX = 300f,
            centerY = 300f,
            outXY = out,
        )
        // Due East ahead of user must appear at 12 o'clock: x ~ 300, y < 300.
        assertEquals(300f, out[0], 0.5f)
        assertTrue(out[1] < 200f, "Expected target straight ahead (y < 200), got ${out[1]}")

        // Target due North when facing East (90 deg) must appear at 9 o'clock: x < 300, y ~ 300.
        NavigationMath.projectToCanvasInto(
            latPointDeg = 0.001,
            lonPointDeg = 0.0,
            latUserDeg = 0.0,
            lonUserDeg = 0.0,
            rangeScaleMeters = 250,
            radarRadiusPx = 250f,
            smoothedHeadingDeg = 90.0,
            centerX = 300f,
            centerY = 300f,
            outXY = out,
        )
        assertTrue(out[0] < 200f, "Expected North to the left (x < 200), got ${out[0]}")
        assertEquals(300f, out[1], 0.5f)
    }

    @Test
    fun `cardinalLabel maps 8 compass octants`() {
        assertEquals("N", NavigationMath.cardinalLabel(359.0))
        assertEquals("SE", NavigationMath.cardinalLabel(135.0))
        assertEquals("NW", NavigationMath.cardinalLabel(315.0))
    }
}
