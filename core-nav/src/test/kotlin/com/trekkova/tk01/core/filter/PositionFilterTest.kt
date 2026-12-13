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

class PositionFilterTest {
    @Test
    fun `stationary phone indoors holds anchor without crazy drift`() {
        val filter = PositionFilter()
        val baseLat = -0.044596
        val baseLon = 109.325285
        val random = Random(99)

        val first = filter.filter(
            rawFix = GeoFix(baseLat, baseLon, 26.7, 12.9f, 0.0f, 0f, 1_000L),
            profile = ActivityProfile.FISH,
            deviceMotionStationary = true,
        )
        assertTrue(first.isStationaryLocked)

        var maxDriftMeters = 0.0
        for (i in 1..40) {
            val angle = random.nextDouble(0.0, 2.0 * Math.PI)
            val r = random.nextDouble(2.0, 12.0)
            val lat = baseLat + (r * cos(angle)) / 111_132.0
            val lon = baseLon + (r * sin(angle)) / (111_320.0 * cos(Math.toRadians(baseLat)))

            val out = filter.filter(
                rawFix = GeoFix(lat, lon, 26.7, 11.5f, 0.1f, 0f, 1_000L + i * 2_000L),
                profile = ActivityProfile.FISH,
                deviceMotionStationary = true,
            )
            assertTrue(out.isStationaryLocked)
            val drift = NavigationMath.distanceMeters(baseLat, baseLon, out.stabilizedFix.latitude, out.stabilizedFix.longitude)
            if (drift > maxDriftMeters) maxDriftMeters = drift
            assertEquals(0.0f, out.stabilizedFix.speedMps, 1e-4f)
        }

        // Despite 12m indoor multipath swings, anchored position drifts less than 1.5m total
        assertTrue(maxDriftMeters < 1.5, "Expected < 1.5m stationary drift, got $maxDriftMeters")
    }

    @Test
    fun `impossible multipath jump while idle is rejected`() {
        val filter = PositionFilter()
        val baseLat = -6.2000
        val baseLon = 106.8166
        filter.filter(GeoFix(baseLat, baseLon, 20.0, 6.0f, 0.0f, 0f, 1_000L), ActivityProfile.HIKE, true)

        // Sudden 60m teleport in 2 seconds while speed=0.2 m/s
        val spike = filter.filter(
            GeoFix(baseLat + 0.00055, baseLon, 20.0, 8.0f, 0.2f, 0f, 3_000L),
            ActivityProfile.HIKE,
            deviceMotionStationary = true,
        )
        assertTrue(spike.rejectedSpike)
        assertEquals(baseLat, spike.stabilizedFix.latitude, 1e-9)
    }

    @Test
    fun `walking unlocks stationary filter and derives displacement COG`() {
        val filter = PositionFilter()
        val baseLat = -6.2000
        val baseLon = 106.8166
        filter.filter(GeoFix(baseLat, baseLon, 20.0, 5.0f, 0.0f, 0f, 1_000L), ActivityProfile.HIKE, true)

        // User starts walking North at 1.4 m/s (~11m step)
        val walking = filter.filter(
            GeoFix(baseLat + 0.0001, baseLon, 20.0, 4.5f, 1.4f, 0f, 9_000L),
            ActivityProfile.HIKE,
            deviceMotionStationary = false,
        )
        assertFalse(walking.isStationaryLocked)
        assertNotNull(walking.derivedCogDeg)
        assertEquals(0.0, walking.derivedCogDeg ?: -1.0, 2.0)
    }
}
