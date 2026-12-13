package com.trekkova.tk01.core.math

import kotlin.math.abs
import kotlin.math.max

/**
 * Hysteresis deadband elevation accumulator and fixed 60-point circular sparkline buffer.
 * Smooths raw GNSS altitude noise and scales deadband using vertical accuracy (`vAcc`) when
 * barometric pressure is unavailable.
 */
class ElevationTracker(
    private val sparklineCapacity: Int = SPARKLINE_CAPACITY,
) {
    private val ringBuffer = FloatArray(sparklineCapacity)
    private var writeIndex: Int = 0
    private var smoothedAltitudeMeters: Double? = null

    var count: Int = 0
        private set

    var anchorAltitudeMeters: Double? = null
        private set

    var totalAscentMeters: Float = 0f
        private set

    var totalDescentMeters: Float = 0f
        private set

    var currentAltitudeMeters: Double? = null
        private set

    fun update(
        altitudeMeters: Double,
        hasBarometer: Boolean,
        verticalAccuracyMeters: Float = 0f,
    ): Boolean {
        // Reject wildly noisy GNSS vertical readings (> 25m vAcc) from corrupting ascent/descent
        if (!hasBarometer && verticalAccuracyMeters > MAX_GNSS_VACC_METERS) {
            return false
        }

        val isNoisyGnss = !hasBarometer && verticalAccuracyMeters > NOISY_GNSS_VACC_METERS
        val filteredAlt = if (isNoisyGnss) {
            val prevSmoothed = smoothedAltitudeMeters
            if (prevSmoothed == null) altitudeMeters else prevSmoothed + 0.25 * (altitudeMeters - prevSmoothed)
        } else {
            altitudeMeters
        }
        smoothedAltitudeMeters = filteredAlt
        currentAltitudeMeters = filteredAlt

        val anchor = anchorAltitudeMeters
        if (anchor == null) {
            anchorAltitudeMeters = filteredAlt
            pushSample(filteredAlt.toFloat())
            return true
        }

        val deadband = when {
            hasBarometer -> BAROMETER_DEADBAND_METERS
            isNoisyGnss -> max(GNSS_DEADBAND_METERS, verticalAccuracyMeters * 0.45)
            else -> GNSS_DEADBAND_METERS
        }
        val delta = filteredAlt - anchor
        if (abs(delta) < deadband) {
            return false
        }

        if (delta > 0.0) {
            totalAscentMeters += delta.toFloat()
        } else {
            totalDescentMeters += (-delta).toFloat()
        }
        anchorAltitudeMeters = filteredAlt
        pushSample(filteredAlt.toFloat())
        return true
    }

    /** Copies ordered samples (oldest to newest) into [dest] and returns copied sample count. */
    fun copySparklineInto(dest: FloatArray): Int {
        val n = minOf(count, dest.size)
        val oldestIndex = if (count < sparklineCapacity) 0 else writeIndex
        for (i in 0 until n) {
            dest[i] = ringBuffer[(oldestIndex + i) % sparklineCapacity]
        }
        return n
    }

    fun restore(
        anchorAltitude: Double?,
        ascentMeters: Float,
        descentMeters: Float,
    ) {
        anchorAltitudeMeters = anchorAltitude
        smoothedAltitudeMeters = anchorAltitude
        currentAltitudeMeters = anchorAltitude
        totalAscentMeters = ascentMeters
        totalDescentMeters = descentMeters
        writeIndex = 0
        count = 0
        if (anchorAltitude != null) {
            pushSample(anchorAltitude.toFloat())
        }
    }

    fun reset() {
        anchorAltitudeMeters = null
        smoothedAltitudeMeters = null
        currentAltitudeMeters = null
        totalAscentMeters = 0f
        totalDescentMeters = 0f
        writeIndex = 0
        count = 0
    }

    private fun pushSample(value: Float) {
        ringBuffer[writeIndex] = value
        writeIndex = (writeIndex + 1) % sparklineCapacity
        if (count < sparklineCapacity) {
            count++
        }
    }

    companion object {
        const val GNSS_DEADBAND_METERS: Double = 3.5
        const val BAROMETER_DEADBAND_METERS: Double = 1.5
        const val NOISY_GNSS_VACC_METERS: Float = 10.0f
        const val MAX_GNSS_VACC_METERS: Float = 25.0f
        const val SPARKLINE_CAPACITY: Int = 60
    }
}
