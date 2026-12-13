package com.trekkova.tk01.core.math

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ElevationTrackerTest {
    @Test
    fun `plus-minus 2m GNSS elevation noise yields 0m ascent and 0m descent`() {
        val tracker = ElevationTracker()
        tracker.update(100.0, hasBarometer = false)

        val noisySamples = listOf(101.8, 98.3, 102.0, 98.1, 100.5, 99.0, 101.9, 98.2)
        for (alt in noisySamples) {
            assertFalse(tracker.update(alt, hasBarometer = false))
        }

        assertEquals(0f, tracker.totalAscentMeters, 1e-4f)
        assertEquals(0f, tracker.totalDescentMeters, 1e-4f)
        assertEquals(1, tracker.count)
    }

    @Test
    fun `crossing 3_5m GNSS and 1_5m barometer deadbands updates totals and sparkline`() {
        val tracker = ElevationTracker()
        tracker.update(100.0, hasBarometer = false)

        assertTrue(tracker.update(104.0, hasBarometer = false))
        assertEquals(4.0f, tracker.totalAscentMeters, 1e-4f)
        assertEquals(0f, tracker.totalDescentMeters, 1e-4f)

        // 2.0m drop ignored on GNSS-only, accepted when barometer active
        assertFalse(tracker.update(102.0, hasBarometer = false))
        assertTrue(tracker.update(102.0, hasBarometer = true))
        assertEquals(2.0f, tracker.totalDescentMeters, 1e-4f)
    }

    @Test
    fun `sparkline ring buffer preserves latest 60 points in order`() {
        val tracker = ElevationTracker()
        for (i in 0 until 75) {
            tracker.update(i * 5.0, hasBarometer = false)
        }
        assertEquals(60, tracker.count)

        val dest = FloatArray(60)
        val copied = tracker.copySparklineInto(dest)
        assertEquals(60, copied)
        assertEquals(15 * 5.0f, dest[0], 1e-4f)
        assertEquals(74 * 5.0f, dest[59], 1e-4f)
    }

    @Test
    fun `noisy GNSS vAcc above 10m and wild spikes above 25m are damped`() {
        val tracker = ElevationTracker()
        tracker.update(26.7, hasBarometer = false, verticalAccuracyMeters = 15.6f)

        // Simulate realistic Galaxy A07 indoor vAcc=15.6m vertical noise (+-5m) and a vAcc=34m spike
        assertFalse(tracker.update(31.5, hasBarometer = false, verticalAccuracyMeters = 15.6f))
        assertFalse(tracker.update(22.0, hasBarometer = false, verticalAccuracyMeters = 15.6f))
        assertFalse(tracker.update(55.0, hasBarometer = false, verticalAccuracyMeters = 34.2f))

        assertEquals(0f, tracker.totalAscentMeters, 1e-4f)
        assertEquals(0f, tracker.totalDescentMeters, 1e-4f)
    }
}
