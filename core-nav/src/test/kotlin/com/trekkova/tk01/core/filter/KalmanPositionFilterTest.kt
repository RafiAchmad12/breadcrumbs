package com.trekkova.tk01.core.filter

import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.GeoFix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class KalmanPositionFilterTest {
    @Test
    fun `stationary ZVU hard-locks position to zero drift under 13m indoor multipath`() {
        val filter = KalmanPositionFilter()
        val baseLat = -0.044564
        val baseLon = 109.325216
        val random = Random(99)

        val first = filter.filter(
            rawFix = GeoFix(baseLat, baseLon, 24.0, 12.9f, 0.0f, 0f, 1_000L),
            profile = ActivityProfile.FISH,
            deviceMotionStationary = true,
        )
        assertTrue(first.isStationaryLocked)

        for (i in 1..60) {
            val angle = random.nextDouble(0.0, 2.0 * Math.PI)
            val r = random.nextDouble(2.0, 12.0)
            val lat = baseLat + (r * cos(angle)) / 111_132.0
            val lon = baseLon + (r * sin(angle)) / (111_320.0 * cos(Math.toRadians(baseLat)))

            val out = filter.filter(
                rawFix = GeoFix(lat, lon, 24.0, 12.6f + (i % 3) * 0.4f, 0.0f, 0f, 1_000L + i * 2_000L),
                profile = ActivityProfile.FISH,
                deviceMotionStationary = true,
            )
            assertTrue(out.isStationaryLocked)
            val drift = NavigationMath.distanceMeters(
                baseLat,
                baseLon,
                out.stabilizedFix.latitude,
                out.stabilizedFix.longitude,
            )
            assertEquals(0.0, drift, 1e-6, "Position crept while stationary at step $i: $drift m")
            assertEquals(0.0f, out.stabilizedFix.speedMps, 1e-6f)
        }
    }

    @Test
    fun `cold start coarse anchor refines once significantly sharper fix arrives`() {
        val filter = KalmanPositionFilter()
        filter.filter(GeoFix(-6.2000, 106.8166, 20.0, 50.0f, 0f, 0f, 1_000L), ActivityProfile.FISH, true)

        val refined = filter.filter(
            GeoFix(-6.1999, 106.8166, 20.0, 4.0f, 0f, 0f, 5_000L),
            ActivityProfile.FISH,
            deviceMotionStationary = true,
        )
        assertTrue(refined.isStationaryLocked)
        assertTrue(refined.stabilizedFix.latitude > -6.19995, "Expected anchor to refine toward 4m fix")
    }

    @Test
    fun `impossible multipath jump while idle is rejected`() {
        val filter = KalmanPositionFilter()
        val baseLat = -6.2000
        val baseLon = 106.8166
        filter.filter(GeoFix(baseLat, baseLon, 20.0, 6.0f, 0.0f, 0f, 1_000L), ActivityProfile.HIKE, true)

        val spike = filter.filter(
            GeoFix(baseLat + 0.00055, baseLon, 20.0, 8.0f, 0.2f, 0f, 3_000L),
            ActivityProfile.HIKE,
            deviceMotionStationary = true,
        )
        assertTrue(spike.rejectedSpike)
        assertEquals(baseLat, spike.stabilizedFix.latitude, 1e-9)
    }

    @Test
    fun `walking unlocks ZVU and derives accurate Kalman COG heading`() {
        val filter = KalmanPositionFilter()
        val baseLat = -6.2000
        val baseLon = 106.8166
        filter.filter(GeoFix(baseLat, baseLon, 20.0, 5.0f, 0.0f, 0f, 1_000L), ActivityProfile.HIKE, true)

        // Walk due East at 1.4 m/s (~11m step)
        val walking = filter.filter(
            GeoFix(baseLat, baseLon + 0.0001, 20.0, 4.0f, 1.4f, 0f, 9_000L),
            ActivityProfile.HIKE,
            deviceMotionStationary = false,
        )
        assertFalse(walking.isStationaryLocked)
        assertNotNull(walking.derivedCogDeg)
        assertEquals(90.0, walking.derivedCogDeg ?: -1.0, 2.5)
    }
}
