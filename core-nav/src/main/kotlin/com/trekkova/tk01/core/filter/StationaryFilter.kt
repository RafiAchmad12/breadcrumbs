package com.trekkova.tk01.core.filter

import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.BreadcrumbPoint
import com.trekkova.tk01.core.model.GeoFix
import kotlin.math.max

/**
 * Prevents stationary GPS "bird's nest" dot clouds by gating breadcrumbs on profile step minimum,
 * scaled horizontal uncertainty (`accuracy * 0.8`), and stationary-lock status.
 */
object StationaryFilter {
    fun requiredStepMeters(accuracyMeters: Float, profile: ActivityProfile): Double {
        return max(profile.minStepMeters.toDouble(), (accuracyMeters * 0.8f).toDouble())
    }

    fun shouldAppendBreadcrumb(
        candidate: GeoFix,
        lastBreadcrumb: BreadcrumbPoint?,
        profile: ActivityProfile,
        isStationaryLocked: Boolean = false,
    ): Boolean {
        if (!AccuracyGate.accepts(candidate, profile)) return false
        if (lastBreadcrumb == null) return true
        if (isStationaryLocked && candidate.speedMps < ActivityProfile.IDLE_SPEED_THRESHOLD_MPS) {
            return false
        }

        val stepMeters = NavigationMath.distanceMeters(
            lat1Deg = lastBreadcrumb.latitude,
            lon1Deg = lastBreadcrumb.longitude,
            lat2Deg = candidate.latitude,
            lon2Deg = candidate.longitude,
        )
        return stepMeters >= requiredStepMeters(candidate.accuracyMeters, profile)
    }
}
