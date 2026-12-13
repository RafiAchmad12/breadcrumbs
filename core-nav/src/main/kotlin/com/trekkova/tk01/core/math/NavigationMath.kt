package com.trekkova.tk01.core.math

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Pure Kotlin geodesic, bearing, and Heading-Up planar radar projection math. */
object NavigationMath {
    const val EARTH_RADIUS_METERS: Double = 6_371_000.0
    private const val METERS_PER_DEG_LAT: Double = 111_132.0
    private const val METERS_PER_DEG_LON_AT_EQUATOR: Double = 111_320.0
    private val CARDINALS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /** Computes surface distance in meters between two WGS84 coordinates using Haversine. */
    fun distanceMeters(
        lat1Deg: Double,
        lon1Deg: Double,
        lat2Deg: Double,
        lon2Deg: Double,
    ): Double {
        val phi1 = Math.toRadians(lat1Deg)
        val phi2 = Math.toRadians(lat2Deg)
        val dPhi = Math.toRadians(lat2Deg - lat1Deg)
        val dLambda = Math.toRadians(lon2Deg - lon1Deg)

        val sinHalfPhi = sin(dPhi * 0.5)
        val sinHalfLambda = sin(dLambda * 0.5)
        val a = sinHalfPhi * sinHalfPhi +
            cos(phi1) * cos(phi2) * sinHalfLambda * sinHalfLambda
        val clampedA = a.coerceIn(0.0, 1.0)
        val c = 2.0 * atan2(sqrt(clampedA), sqrt(1.0 - clampedA))
        return EARTH_RADIUS_METERS * c
    }

    /** Computes forward azimuth in degrees `[0.0, 360.0)` clockwise from True North. */
    fun forwardBearingDeg(
        lat1Deg: Double,
        lon1Deg: Double,
        lat2Deg: Double,
        lon2Deg: Double,
    ): Double {
        val phi1 = Math.toRadians(lat1Deg)
        val phi2 = Math.toRadians(lat2Deg)
        val dLambda = Math.toRadians(lon2Deg - lon1Deg)

        val y = sin(dLambda) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLambda)
        val theta = atan2(y, x)
        return normalizeDegrees(Math.toDegrees(theta))
    }

    /** Computes arrow angle `[0f, 360f)` relative to user heading (`0°` = straight up). */
    fun relativeArrowDeg(targetBearingDeg: Double, smoothedHeadingDeg: Double): Float {
        return normalizeDegrees(targetBearingDeg - smoothedHeadingDeg).toFloat()
    }

    /** Returns local North offset in meters of `(latPoint)` relative to `(latUser)`. */
    fun localNorthMeters(latPointDeg: Double, latUserDeg: Double): Double {
        return (latPointDeg - latUserDeg) * METERS_PER_DEG_LAT
    }

    /** Returns local East offset in meters of `(lonPoint)` relative to `(latUser, lonUser)`. */
    fun localEastMeters(lonPointDeg: Double, lonUserDeg: Double, latUserDeg: Double): Double {
        return (lonPointDeg - lonUserDeg) * METERS_PER_DEG_LON_AT_EQUATOR * cos(Math.toRadians(latUserDeg))
    }

    /**
     * Projects a geographic coordinate into Heading-Up screen pixels and writes `(x, y)` directly
     * into [outXY] at `[offset, offset + 1]` without heap allocation.
     */
    fun projectToCanvasInto(
        latPointDeg: Double,
        lonPointDeg: Double,
        latUserDeg: Double,
        lonUserDeg: Double,
        rangeScaleMeters: Int,
        radarRadiusPx: Float,
        smoothedHeadingDeg: Double,
        centerX: Float,
        centerY: Float,
        outXY: FloatArray,
        offset: Int = 0,
    ) {
        val northMeters = localNorthMeters(latPointDeg, latUserDeg)
        val eastMeters = localEastMeters(lonPointDeg, lonUserDeg, latUserDeg)
        val scalePxPerMeter = radarRadiusPx / rangeScaleMeters.toFloat()

        val rawX = (eastMeters * scalePxPerMeter).toFloat()
        val rawY = (-northMeters * scalePxPerMeter).toFloat()

        val rotRad = Math.toRadians(-smoothedHeadingDeg)
        val cosR = cos(rotRad).toFloat()
        val sinR = sin(rotRad).toFloat()

        outXY[offset] = centerX + (rawX * cosR - rawY * sinR)
        outXY[offset + 1] = centerY + (rawX * sinR + rawY * cosR)
    }

    /** Normalizes any angle in degrees into `[0.0, 360.0)`. */
    fun normalizeDegrees(deg: Double): Double {
        val mod = deg % 360.0
        return if (mod < 0.0) mod + 360.0 else mod
    }

    /** Maps `[0, 360)` bearing or heading into an 8-point cardinal abbreviation. */
    fun cardinalLabel(deg: Double): String {
        val normalized = normalizeDegrees(deg)
        val index = (((normalized + 22.5) / 45.0).toInt()) % 8
        return CARDINALS[index]
    }
}
