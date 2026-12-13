package com.trekkova.tk01.core.math

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure Kotlin WGS84 ellipsoid geodesic math (Vincenty inverse with Haversine/spherical fallback)
 * and Heading-Up planar radar projection.
 */
object NavigationMath {
    const val EARTH_RADIUS_METERS: Double = 6_371_000.0
    private const val WGS84_A: Double = 6_378_137.0
    private const val WGS84_F: Double = 1.0 / 298.257223563
    private const val WGS84_B: Double = WGS84_A * (1.0 - WGS84_F)
    private const val METERS_PER_DEG_LAT: Double = 111_132.0
    private const val METERS_PER_DEG_LON_AT_EQUATOR: Double = 111_320.0
    private val CARDINALS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

    /**
     * Computes exact WGS84 ellipsoid surface distance in meters between two coordinates using
     * Vincenty's inverse formula, falling back to Haversine for nearly antipodal pairs.
     */
    fun distanceMeters(
        lat1Deg: Double,
        lon1Deg: Double,
        lat2Deg: Double,
        lon2Deg: Double,
    ): Double {
        if (lat1Deg == lat2Deg && lon1Deg == lon2Deg) return 0.0
        val vincenty = vincentyInverse(lat1Deg, lon1Deg, lat2Deg, lon2Deg)
        if (vincenty != null) return vincenty.distanceMeters
        return haversineMeters(lat1Deg, lon1Deg, lat2Deg, lon2Deg)
    }

    /** Computes forward azimuth in degrees `[0.0, 360.0)` clockwise from True North. */
    fun forwardBearingDeg(
        lat1Deg: Double,
        lon1Deg: Double,
        lat2Deg: Double,
        lon2Deg: Double,
    ): Double {
        if (lat1Deg == lat2Deg && lon1Deg == lon2Deg) return 0.0
        val vincenty = vincentyInverse(lat1Deg, lon1Deg, lat2Deg, lon2Deg)
        if (vincenty != null) return vincenty.forwardAzimuthDeg
        return sphericalForwardBearingDeg(lat1Deg, lon1Deg, lat2Deg, lon2Deg)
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

    private fun haversineMeters(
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

    private fun sphericalForwardBearingDeg(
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
        return normalizeDegrees(Math.toDegrees(atan2(y, x)))
    }

    private data class VincentyResult(
        val distanceMeters: Double,
        val forwardAzimuthDeg: Double,
    )

    private fun vincentyInverse(
        lat1Deg: Double,
        lon1Deg: Double,
        lat2Deg: Double,
        lon2Deg: Double,
    ): VincentyResult? {
        val phi1 = Math.toRadians(lat1Deg)
        val phi2 = Math.toRadians(lat2Deg)
        val l = Math.toRadians(lon2Deg - lon1Deg)

        val u1 = kotlin.math.atan((1.0 - WGS84_F) * tan(phi1))
        val u2 = kotlin.math.atan((1.0 - WGS84_F) * tan(phi2))
        val sinU1 = sin(u1)
        val cosU1 = cos(u1)
        val sinU2 = sin(u2)
        val cosU2 = cos(u2)

        var lambda = l
        var sinLambda: Double
        var cosLambda: Double
        var sinSigma = 0.0
        var cosSigma = 0.0
        var sigma = 0.0
        var cosSqAlpha = 0.0
        var cos2SigmaM = 0.0

        for (iter in 0 until 40) {
            sinLambda = sin(lambda)
            cosLambda = cos(lambda)
            val t1 = cosU2 * sinLambda
            val t2 = cosU1 * sinU2 - sinU1 * cosU2 * cosLambda
            sinSigma = sqrt(t1 * t1 + t2 * t2)
            if (sinSigma == 0.0) return VincentyResult(0.0, 0.0)

            cosSigma = sinU1 * sinU2 + cosU1 * cosU2 * cosLambda
            sigma = atan2(sinSigma, cosSigma)
            val sinAlpha = cosU1 * cosU2 * sinLambda / sinSigma
            cosSqAlpha = 1.0 - sinAlpha * sinAlpha
            cos2SigmaM = if (cosSqAlpha != 0.0) {
                cosSigma - 2.0 * sinU1 * sinU2 / cosSqAlpha
            } else {
                0.0
            }
            val c = (WGS84_F / 16.0) * cosSqAlpha * (4.0 + WGS84_F * (4.0 - 3.0 * cosSqAlpha))
            val prevLambda = lambda
            lambda = l + (1.0 - c) * WGS84_F * sinAlpha *
                (sigma + c * sinSigma * (cos2SigmaM + c * cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM)))
            if (abs(lambda - prevLambda) <= 1e-12) {
                val uSq = cosSqAlpha * (WGS84_A * WGS84_A - WGS84_B * WGS84_B) / (WGS84_B * WGS84_B)
                val capA = 1.0 + (uSq / 16384.0) * (4096.0 + uSq * (-768.0 + uSq * (320.0 - 175.0 * uSq)))
                val capB = (uSq / 1024.0) * (256.0 + uSq * (-128.0 + uSq * (74.0 - 47.0 * uSq)))
                val deltaSigma = capB * sinSigma * (
                    cos2SigmaM + (capB / 4.0) * (
                        cosSigma * (-1.0 + 2.0 * cos2SigmaM * cos2SigmaM) -
                            (capB / 6.0) * cos2SigmaM * (-3.0 + 4.0 * sinSigma * sinSigma) *
                            (-3.0 + 4.0 * cos2SigmaM * cos2SigmaM)
                        )
                    )
                val dist = WGS84_B * capA * (sigma - deltaSigma)
                val fwdAz = atan2(
                    cosU2 * sin(lambda),
                    cosU1 * sinU2 - sinU1 * cosU2 * cos(lambda),
                )
                return VincentyResult(dist, normalizeDegrees(Math.toDegrees(fwdAz)))
            }
        }
        return null
    }
}
