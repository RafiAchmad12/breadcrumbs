package com.trekkova.tk01.core.math

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Oil-damped circular exponential moving average (sin/cos unit-vector filter)
 * preventing 359° <-> 0° linear wrap-around glitches.
 */
class CircularSmoother(
    private val alpha: Float = DEFAULT_ALPHA,
) {
    private var sinAcc: Double = 0.0
    private var cosAcc: Double = 1.0
    private var initialized: Boolean = false

    val currentHeadingDeg: Double
        get() = NavigationMath.normalizeDegrees(Math.toDegrees(atan2(sinAcc, cosAcc)))

    fun update(rawHeadingDeg: Double): Double {
        val normalized = NavigationMath.normalizeDegrees(rawHeadingDeg)
        if (initialized) {
            // 0.35 deg micro-jitter deadband prevents needle twitching while resting
            val diff = kotlin.math.abs(((normalized - currentHeadingDeg + 540.0) % 360.0) - 180.0)
            if (diff < HEADING_DEADBAND_DEG) {
                return currentHeadingDeg
            }
        }

        val rad = Math.toRadians(normalized)
        val sinSample = sin(rad)
        val cosSample = cos(rad)

        if (!initialized) {
            sinAcc = sinSample
            cosAcc = cosSample
            initialized = true
        } else {
            val a = alpha.toDouble()
            sinAcc += a * (sinSample - sinAcc)
            cosAcc += a * (cosSample - cosAcc)
        }
        return currentHeadingDeg
    }

    fun reset() {
        sinAcc = 0.0
        cosAcc = 1.0
        initialized = false
    }

    companion object {
        const val DEFAULT_ALPHA: Float = 0.15f
        const val HEADING_DEADBAND_DEG: Double = 0.35
    }
}
