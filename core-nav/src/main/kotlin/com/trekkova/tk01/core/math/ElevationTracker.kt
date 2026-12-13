package com.trekkova.tk01.core.math

import kotlin.math.abs

/**
 * Hysteresis deadband elevation accumulator and fixed 60-point circular sparkline buffer.
 * Suppresses GNSS vertical jitter (+-3.5m) or barometric drift (+-1.5m).
 */
class ElevationTracker(
    private val sparklineCapacity: Int = SPARKLINE_CAPACITY,
) {
    private val ringBuffer = FloatArray(sparklineCapacity)
    private var writeIndex: Int = 0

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

    fun update(altitudeMeters: Double, hasBarometer: Boolean): Boolean {
        currentAltitudeMeters = altitudeMeters
        val anchor = anchorAltitudeMeters
        if (anchor == null) {
            anchorAltitudeMeters = altitudeMeters
            pushSample(altitudeMeters.toFloat())
            return true
        }

        val deadband = if (hasBarometer) BAROMETER_DEADBAND_METERS else GNSS_DEADBAND_METERS
        val delta = altitudeMeters - anchor
        if (abs(delta) < deadband) {
            return false
        }

        if (delta > 0.0) {
            totalAscentMeters += delta.toFloat()
        } else {
            totalDescentMeters += (-delta).toFloat()
        }
        anchorAltitudeMeters = altitudeMeters
        pushSample(altitudeMeters.toFloat())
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
        const val SPARKLINE_CAPACITY: Int = 60
    }
}
