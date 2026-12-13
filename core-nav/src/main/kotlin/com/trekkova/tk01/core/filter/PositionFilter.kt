package com.trekkova.tk01.core.filter

import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.GeoFix
import kotlin.math.max

/**
 * Zero-velocity stationary anchor and accuracy-weighted coordinate smoother.
 * Prevents sitting-still indoor/canopy GNSS multipath from making position, distance, and
 * bearing drift wildly across the screen while preserving responsive tracking when moving.
 */
class PositionFilter {
    private var filteredLat: Double? = null
    private var filteredLon: Double? = null
    private var lastUpdateMs: Long = 0L
    private var consecutiveMotionCount: Int = 0
    private var isStationaryLocked: Boolean = true

    /**
     * Filters [rawFix] against the anchored/smoothed position and device motion state.
     * Returns a [FilterOutput] containing the stabilized coordinate and diagnostics.
     */
    fun filter(
        rawFix: GeoFix,
        profile: ActivityProfile,
        deviceMotionStationary: Boolean?,
    ): FilterOutput {
        val prevLat = filteredLat
        val prevLon = filteredLon
        if (prevLat == null || prevLon == null) {
            filteredLat = rawFix.latitude
            filteredLon = rawFix.longitude
            lastUpdateMs = rawFix.timestampEpochMs
            isStationaryLocked = rawFix.speedMps < STATIONARY_SPEED_MPS
            return FilterOutput(
                stabilizedFix = rawFix,
                isStationaryLocked = isStationaryLocked,
                jumpMeters = 0.0,
                rejectedSpike = false,
                derivedCogDeg = null,
            )
        }

        val dtSec = ((rawFix.timestampEpochMs - lastUpdateMs).coerceAtLeast(100L)) / 1000.0
        val jumpMeters = NavigationMath.distanceMeters(prevLat, prevLon, rawFix.latitude, rawFix.longitude)
        val breakoutRadius = max(MIN_BREAKOUT_METERS, rawFix.accuracyMeters * 0.85)

        // Reject physically impossible stationary teleport spikes (multipath bounce > 18 m/s while idle)
        val impliedSpeed = jumpMeters / dtSec
        if (rawFix.speedMps < 0.6f && dtSec < 10.0 && impliedSpeed > MAX_WALK_SPIKE_MPS && jumpMeters > 20.0) {
            return FilterOutput(
                stabilizedFix = rawFix.copy(latitude = prevLat, longitude = prevLon),
                isStationaryLocked = isStationaryLocked,
                jumpMeters = jumpMeters,
                rejectedSpike = true,
                derivedCogDeg = null,
            )
        }

        val sensorSaysStill = deviceMotionStationary == true
        val speedSaysStill = rawFix.speedMps < STATIONARY_SPEED_MPS
        val clearlyMoving = rawFix.speedMps >= MOVING_SPEED_MPS && !sensorSaysStill

        if (clearlyMoving || (jumpMeters >= breakoutRadius && !sensorSaysStill)) {
            consecutiveMotionCount++
        } else if (speedSaysStill && jumpMeters < breakoutRadius) {
            consecutiveMotionCount = 0
        }

        // Unlock stationary pin only on genuine speed OR 2 consecutive displacements beyond uncertainty
        isStationaryLocked = when {
            sensorSaysStill && rawFix.speedMps < 0.7f -> true
            clearlyMoving -> false
            consecutiveMotionCount >= 2 -> false
            else -> isStationaryLocked || (speedSaysStill && jumpMeters < breakoutRadius)
        }

        val alpha = when {
            // While anchored still, suppress >95% of indoor/canopy multipath jitter
            isStationaryLocked -> if (rawFix.accuracyMeters <= profile.maxAccuracyMeters) 0.04 else 0.02
            rawFix.accuracyMeters <= 5.0f -> 0.97
            rawFix.accuracyMeters <= 8.0f -> 0.85
            rawFix.accuracyMeters <= profile.maxAccuracyMeters -> 0.65
            else -> 0.25
        }

        val nextLat = prevLat + alpha * (rawFix.latitude - prevLat)
        val nextLon = prevLon + alpha * (rawFix.longitude - prevLon)

        // Derive displacement Course-Over-Ground when truly moving and step is significant
        val derivedCog = if (!isStationaryLocked && jumpMeters >= 4.0) {
            NavigationMath.forwardBearingDeg(prevLat, prevLon, nextLat, nextLon)
        } else {
            null
        }

        filteredLat = nextLat
        filteredLon = nextLon
        lastUpdateMs = rawFix.timestampEpochMs

        val effectiveSpeed = if (isStationaryLocked && rawFix.speedMps < 0.5f) 0f else rawFix.speedMps
        return FilterOutput(
            stabilizedFix = rawFix.copy(
                latitude = nextLat,
                longitude = nextLon,
                speedMps = effectiveSpeed,
            ),
            isStationaryLocked = isStationaryLocked,
            jumpMeters = jumpMeters,
            rejectedSpike = false,
            derivedCogDeg = derivedCog,
        )
    }

    fun reset() {
        filteredLat = null
        filteredLon = null
        lastUpdateMs = 0L
        consecutiveMotionCount = 0
        isStationaryLocked = true
    }

    data class FilterOutput(
        val stabilizedFix: GeoFix,
        val isStationaryLocked: Boolean,
        val jumpMeters: Double,
        val rejectedSpike: Boolean,
        val derivedCogDeg: Double?,
    )

    companion object {
        private const val STATIONARY_SPEED_MPS = 0.45f
        private const val MOVING_SPEED_MPS = 0.80f
        private const val MIN_BREAKOUT_METERS = 8.0
        private const val MAX_WALK_SPIKE_MPS = 12.0
    }
}
