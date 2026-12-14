package com.trekkova.tk01.core.filter

import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.GeoFix
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Zero-allocation 2D Local-ENU Kalman Filter with Zero-Velocity Update (ZVU) hard-lock.
 *
 * - Converts lat/lon into local East-North meters `(x, y)` relative to a local origin.
 * - Scales measurement variance dynamically `R = (accuracy * 0.5)^2` so poor fixes are
 *   automatically discounted while sharp 3-5m fixes track responsively.
 * - When ZVU detects stationary state (accelerometer variance OR `speed < 0.45 m/s`), forces
 *   velocity `(vx, vy) = (0, 0)` and hard-locks `(x, y)` with ZERO creep unless a strictly
 *   higher-accuracy fix refines the anchor (`accuracy < anchoredAccuracy * 0.75`).
 */
class KalmanPositionFilter {
    private var originLat: Double = 0.0
    private var originLon: Double = 0.0
    private var cosOriginLat: Double = 1.0
    private var initialized: Boolean = false

    // State vector in local ENU meters & m/s
    private var x: Double = 0.0
    private var y: Double = 0.0
    private var vx: Double = 0.0
    private var vy: Double = 0.0

    // Isotropic 2x2 covariance per axis (pPos, pCov, pVel)
    private var pPos: Double = 100.0
    private var pCov: Double = 0.0
    private var pVel: Double = 1.0

    private var lastTimestampMs: Long = 0L
    private var anchoredAccuracyMeters: Float = 999f
    private var consecutiveMotionCount: Int = 0
    private var isStationaryLocked: Boolean = true

    fun filter(
        rawFix: GeoFix,
        profile: ActivityProfile,
        deviceMotionStationary: Boolean?,
    ): FilterOutput {
        if (!initialized) {
            initializeAt(rawFix)
            return FilterOutput(
                stabilizedFix = rawFix.copy(
                    speedMps = if (isStationaryLocked) 0f else rawFix.speedMps,
                ),
                estimatedAccuracyMeters = rawFix.accuracyMeters,
                isStationaryLocked = isStationaryLocked,
                jumpMeters = 0.0,
                rejectedSpike = false,
                derivedCogDeg = null,
            )
        }

        val dtSec = ((rawFix.timestampEpochMs - lastTimestampMs).coerceAtLeast(100L)) / 1000.0
        val zx = (rawFix.longitude - originLon) * METERS_PER_DEG_LON * cosOriginLat
        val zy = (rawFix.latitude - originLat) * METERS_PER_DEG_LAT
        val jumpMeters = hypot(zx - x, zy - y)

        // Re-anchor local tangent plane if user moved > 50km
        if (hypot(x, y) > 50_000.0) {
            initializeAt(rawFix)
            return FilterOutput(
                stabilizedFix = rawFix,
                estimatedAccuracyMeters = rawFix.accuracyMeters,
                isStationaryLocked = isStationaryLocked,
                jumpMeters = 0.0,
                rejectedSpike = false,
                derivedCogDeg = null,
            )
        }

        // Outlier gate: reject physically impossible multipath teleports while stationary/walking
        val impliedSpeed = jumpMeters / dtSec
        if (rawFix.speedMps < 0.7f && dtSec < 10.0 && impliedSpeed > MAX_IDLE_SPIKE_MPS && jumpMeters > 18.0) {
            return buildOutput(
                rawFix = rawFix,
                jumpMeters = jumpMeters,
                rejectedSpike = true,
                derivedCogDeg = null,
            )
        }

        val breakoutRadius = max(MIN_BREAKOUT_METERS, rawFix.accuracyMeters * 0.90)
        val sensorSaysStill = deviceMotionStationary == true
        val speedSaysStill = rawFix.speedMps < STATIONARY_SPEED_MPS
        val clearlyMoving = rawFix.speedMps >= MOVING_SPEED_MPS && !sensorSaysStill

        if (clearlyMoving || (jumpMeters >= breakoutRadius && !sensorSaysStill)) {
            consecutiveMotionCount++
        } else if (speedSaysStill && jumpMeters < breakoutRadius) {
            consecutiveMotionCount = 0
        }

        isStationaryLocked = when {
            sensorSaysStill && rawFix.speedMps < 0.80f -> true
            clearlyMoving -> false
            consecutiveMotionCount >= 2 -> false
            else -> isStationaryLocked || (speedSaysStill && jumpMeters < breakoutRadius)
        }

        lastTimestampMs = rawFix.timestampEpochMs

        if (isStationaryLocked) {
            // Zero-Velocity Update (ZVU): clamp velocity strictly to 0.0
            vx = 0.0
            vy = 0.0
            pVel = 0.0
            pCov = 0.0

            // Hard-freeze position while sitting still unless accuracy improved substantially
            // (e.g., cold start 50m tightening down to 8m).
            val improvedSignificantly = rawFix.accuracyMeters > 0f &&
                rawFix.accuracyMeters < anchoredAccuracyMeters * 0.75f
            if (improvedSignificantly) {
                val r = measurementVariance(rawFix.accuracyMeters)
                val k = pPos / (pPos + r)
                x += k * (zx - x)
                y += k * (zy - y)
                pPos *= (1.0 - k)
                anchoredAccuracyMeters = rawFix.accuracyMeters
            }

            return buildOutput(
                rawFix = rawFix,
                jumpMeters = jumpMeters,
                rejectedSpike = false,
                derivedCogDeg = null,
            )
        }

        // Moving: 2D constant-velocity Kalman predict + dynamic-R update
        val dt = dtSec.coerceAtMost(10.0)
        val qAccel = when (profile) {
            ActivityProfile.RIDE -> 4.0
            ActivityProfile.HIKE -> 2.0
            ActivityProfile.FISH -> 1.8
        }

        // Predict state & covariance
        val xPred = x + vx * dt
        val yPred = y + vy * dt
        val p00 = pPos + 2.0 * dt * pCov + dt * dt * pVel + (qAccel * dt * dt * dt) / 3.0
        val p01 = pCov + dt * pVel + (qAccel * dt * dt) / 2.0
        val p11 = pVel + qAccel * dt

        // Dynamic R scaled to reported GPS accuracy^2 (sharp fixes track rapidly; poor fixes smooth)
        val r = measurementVariance(rawFix.accuracyMeters)
        val s = p00 + r
        val kPos = (p00 / s).coerceIn(if (rawFix.accuracyMeters <= 5.0f) 0.96 else 0.15, 0.98)
        val kVel = p01 / s

        val innovX = zx - xPred
        val innovY = zy - yPred

        val prevX = x
        val prevY = y
        x = xPred + kPos * innovX
        y = yPred + kPos * innovY
        vx += kVel * innovX
        vy += kVel * innovY

        pPos = ((1.0 - kPos) * p00).coerceAtLeast(1.0)
        pCov = (1.0 - kPos) * p01
        pVel = (p11 - kVel * p01).coerceAtLeast(0.05)
        anchoredAccuracyMeters = rawFix.accuracyMeters

        // Derive Course-Over-Ground from Kalman velocity or filtered step when clearly moving
        val kalmanSpeed = hypot(vx, vy)
        val stepDist = hypot(x - prevX, y - prevY)
        val derivedCog = when {
            kalmanSpeed >= 0.7 -> NavigationMath.normalizeDegrees(Math.toDegrees(kotlin.math.atan2(vx, vy)))
            stepDist >= 3.5 -> NavigationMath.normalizeDegrees(Math.toDegrees(kotlin.math.atan2(x - prevX, y - prevY)))
            else -> null
        }

        return buildOutput(
            rawFix = rawFix,
            jumpMeters = jumpMeters,
            rejectedSpike = false,
            derivedCogDeg = derivedCog,
        )
    }

    fun reset() {
        initialized = false
        x = 0.0
        y = 0.0
        vx = 0.0
        vy = 0.0
        pPos = 100.0
        pCov = 0.0
        pVel = 1.0
        lastTimestampMs = 0L
        anchoredAccuracyMeters = 999f
        consecutiveMotionCount = 0
        isStationaryLocked = true
    }

    private fun initializeAt(fix: GeoFix) {
        originLat = fix.latitude
        originLon = fix.longitude
        cosOriginLat = cos(Math.toRadians(originLat)).coerceAtLeast(1e-6)
        x = 0.0
        y = 0.0
        vx = 0.0
        vy = 0.0
        pPos = measurementVariance(fix.accuracyMeters)
        pCov = 0.0
        pVel = 1.0
        lastTimestampMs = fix.timestampEpochMs
        anchoredAccuracyMeters = fix.accuracyMeters
        consecutiveMotionCount = 0
        isStationaryLocked = fix.speedMps < STATIONARY_SPEED_MPS
        initialized = true
    }

    private fun buildOutput(
        rawFix: GeoFix,
        jumpMeters: Double,
        rejectedSpike: Boolean,
        derivedCogDeg: Double?,
    ): FilterOutput {
        val lat = originLat + (y / METERS_PER_DEG_LAT)
        val lon = originLon + (x / (METERS_PER_DEG_LON * cosOriginLat))
        val effectiveSpeed = if (isStationaryLocked) 0f else rawFix.speedMps
        val estAcc = if (isStationaryLocked) {
            anchoredAccuracyMeters
        } else {
            minOf(rawFix.accuracyMeters, sqrt(pPos).toFloat().coerceAtLeast(rawFix.accuracyMeters * 0.5f))
        }
        return FilterOutput(
            stabilizedFix = rawFix.copy(
                latitude = lat,
                longitude = lon,
                accuracyMeters = estAcc,
                speedMps = effectiveSpeed,
            ),
            estimatedAccuracyMeters = estAcc,
            isStationaryLocked = isStationaryLocked,
            jumpMeters = jumpMeters,
            rejectedSpike = rejectedSpike,
            derivedCogDeg = derivedCogDeg,
        )
    }

    private fun measurementVariance(accuracyMeters: Float): Double {
        val sigma = accuracyMeters.coerceAtLeast(1.5f) * 0.5
        return sigma * sigma
    }

    data class FilterOutput(
        val stabilizedFix: GeoFix,
        val estimatedAccuracyMeters: Float,
        val isStationaryLocked: Boolean,
        val jumpMeters: Double,
        val rejectedSpike: Boolean,
        val derivedCogDeg: Double?,
    )

    companion object {
        private const val METERS_PER_DEG_LAT = 111_132.0
        private const val METERS_PER_DEG_LON = 111_320.0
        private const val STATIONARY_SPEED_MPS = 0.45f
        private const val MOVING_SPEED_MPS = 0.80f
        private const val MIN_BREAKOUT_METERS = 8.0
        private const val MAX_IDLE_SPIKE_MPS = 12.0
    }
}
