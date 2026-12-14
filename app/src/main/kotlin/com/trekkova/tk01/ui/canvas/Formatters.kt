package com.trekkova.tk01.ui.canvas

import com.trekkova.tk01.core.math.NavigationMath
import java.util.Locale
import kotlin.math.roundToInt

/** Monospace tabular formatting helpers for LCD telemetry readouts. */
object Formatters {
    fun formatDistance(meters: Double?): String {
        if (meters == null) return "---"
        return if (meters >= 1_000.0) {
            String.format(Locale.US, "%.2f km", meters / 1_000.0)
        } else {
            "${meters.roundToInt()}m"
        }
    }

    fun formatTotalDistanceKm(meters: Float): String {
        return String.format(Locale.US, "%.2f km", meters / 1_000f)
    }

    fun formatBearing(deg: Double?): String {
        if (deg == null) return "---"
        val rounded = ((deg.roundToInt() % 360) + 360) % 360
        return "${rounded}° ${NavigationMath.cardinalLabel(deg)}"
    }

    fun formatHeading(deg: Double): String {
        val rounded = ((deg.roundToInt() % 360) + 360) % 360
        return "${rounded}° ${NavigationMath.cardinalLabel(deg)}"
    }

    fun formatEta(seconds: Long?): String {
        if (seconds == null || seconds <= 0L) return "--m --s"
        val hrs = seconds / 3600L
        val mins = (seconds % 3600L) / 60L
        val secs = seconds % 60L
        return if (hrs > 0L) {
            String.format(Locale.US, "%02dh %02dm", hrs, mins)
        } else {
            String.format(Locale.US, "%02dm %02ds", mins, secs)
        }
    }

    fun formatSpeedKmh(speedMps: Float?): String {
        if (speedMps == null) return "--.- km/h"
        return String.format(Locale.US, "%.1f km/h", speedMps * 3.6f)
    }

    fun formatElevation(meters: Double?): String {
        if (meters == null) return "---m"
        return "${meters.roundToInt()}m"
    }

    fun formatAccuracy(accuracyMeters: Float?): String {
        if (accuracyMeters == null) return "--.-m"
        return if (accuracyMeters >= 10f) {
            "${accuracyMeters.roundToInt()}m"
        } else {
            String.format(Locale.US, "%.1fm", accuracyMeters)
        }
    }
}
