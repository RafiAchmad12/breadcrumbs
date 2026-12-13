package com.trekkova.tk01.core.filter

import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.BreadcrumbPoint
import com.trekkova.tk01.core.model.GeoFix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class StationaryAndAccuracyFilterTest {
    @Test
    fun `accuracy gate rejects multipath spikes beyond profile threshold`() {
        val badFix = GeoFix(0.0, 0.0, 10.0, accuracyMeters = 14.5f, speedMps = 1.0f, bearingDeg = 0f, timestampEpochMs = 1000L)
        assertFalse(AccuracyGate.accepts(badFix, ActivityProfile.FISH))
        assertTrue(AccuracyGate.accepts(badFix, ActivityProfile.HIKE))
        assertTrue(AccuracyGate.accepts(badFix, ActivityProfile.RIDE))
    }

    @Test
    fun `50 noisy fixes within 4m span produce at most 1 breadcrumb`() {
        val baseLat = -6.2000
        val baseLon = 106.8166
        val random = Random(42)
        val accepted = mutableListOf<BreadcrumbPoint>()

        for (i in 0 until 50) {
            val angle = random.nextDouble(0.0, 2.0 * Math.PI)
            // 2.0m radius -> 4.0m total jitter span across any two fixes
            val radiusMeters = random.nextDouble(0.0, 2.0)
            val dLat = (radiusMeters * cos(angle)) / 111_132.0
            val dLon = (radiusMeters * sin(angle)) / (111_320.0 * cos(Math.toRadians(baseLat)))

            val fix = GeoFix(
                latitude = baseLat + dLat,
                longitude = baseLon + dLon,
                altitudeMeters = 25.0,
                accuracyMeters = 5.0f,
                speedMps = 0.2f,
                bearingDeg = 0f,
                timestampEpochMs = 1_000L + i * 1_000L,
            )

            if (StationaryFilter.shouldAppendBreadcrumb(fix, accepted.lastOrNull(), ActivityProfile.FISH)) {
                accepted += BreadcrumbPoint(
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    altitudeMeters = fix.altitudeMeters,
                    accuracyMeters = fix.accuracyMeters,
                    speedMps = fix.speedMps,
                    timestampEpochMs = fix.timestampEpochMs,
                )
            }
        }

        assertTrue(accepted.size <= 1, "Expected <= 1 breadcrumb for 4m jitter cloud, got ${accepted.size}")
        assertEquals(1, accepted.size)
    }

    @Test
    fun `scaled accuracy gate rejects step smaller than accuracy times 0_6`() {
        val first = BreadcrumbPoint(-6.2000, 106.8166, 20.0, 12.0f, 0.8f, 1000L)
        // ~6.67m North > minStepMeters(6.0m), but < accuracy(12.0f) * 0.6f = 7.2m
        val noisyStep = GeoFix(-6.19994, 106.8166, 20.0, 12.0f, 0.8f, 0f, 4000L)
        assertFalse(StationaryFilter.shouldAppendBreadcrumb(noisyStep, first, ActivityProfile.FISH))
    }

    @Test
    fun `legitimate step beyond scaled accuracy threshold appends breadcrumb`() {
        val first = BreadcrumbPoint(-6.2000, 106.8166, 20.0, 5.0f, 1.2f, 1000L)
        // ~11.1m North exceeds FISH minStepMeters=6.0 and accuracy*0.6=3.0
        val moved = GeoFix(-6.1999, 106.8166, 20.0, 5.0f, 1.2f, 0f, 5000L)
        assertTrue(StationaryFilter.shouldAppendBreadcrumb(moved, first, ActivityProfile.FISH))
    }
}
