package com.trekkova.tk01.platform.debug

import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.GeoFix
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.math.cos
import kotlin.math.sin

data class SimulatedTick(
    val fix: GeoFix,
    val headingDeg: Double,
)

/**
 * Deterministic bike-to-riverbank walk-and-return simulator at 1x or 5x speed for desk/field QA
 * without requiring outdoor GNSS lock.
 */
class SimulatedRoutePlayer(
    private val originLat: Double = -6.200000,
    private val originLon: Double = 106.816600,
    private val baseAltitudeMeters: Double = 412.0,
) {
    @Volatile
    var speedMultiplier: Int = 1

    @Volatile
    var pauseGnssEmission: Boolean = false

    fun streamRoute(): Flow<SimulatedTick> = flow {
        val waypoints = buildRoutePoints()
        var index = 0
        var elapsedSimMs = 0L

        while (true) {
            val stepMs = 1_000L
            val delayMs = (stepMs / speedMultiplier.coerceIn(1, 5)).coerceAtLeast(100L)
            if (!pauseGnssEmission) {
                val pt = waypoints[index]
                val nextPt = waypoints[(index + 1) % waypoints.size]
                val bearing = NavigationMath.forwardBearingDeg(pt.lat, pt.lon, nextPt.lat, nextPt.lon)
                emit(
                    SimulatedTick(
                        fix = GeoFix(
                            latitude = pt.lat,
                            longitude = pt.lon,
                            altitudeMeters = pt.alt,
                            accuracyMeters = pt.accuracy,
                            speedMps = pt.speedMps,
                            bearingDeg = bearing.toFloat(),
                            timestampEpochMs = System.currentTimeMillis(),
                            satellitesUsed = 14,
                            hasBarometerAltitude = true,
                        ),
                        headingDeg = bearing,
                    ),
                )
                index = (index + 1) % waypoints.size
            }
            elapsedSimMs += stepMs
            delay(delayMs)
        }
    }

    /** Generates a ~400m outbound bike+walk route, stationary cast jitter window, and return leg. */
    fun buildRoutePoints(): List<RoutePoint> {
        val points = mutableListOf<RoutePoint>()

        // 1) Ride segment (4.2 m/s) -> stop (0.2 m/s) to exercise RIDE auto-BIKE anchor
        for (i in 0 until 12) {
            points += offsetPoint(
                northMeters = i * 4.2,
                eastMeters = i * 1.1,
                altDelta = i * 0.2,
                speedMps = 4.2f,
                accuracy = 4.2f,
            )
        }
        val parkNorth = 11 * 4.2
        val parkEast = 11 * 1.1
        repeat(3) {
            points += offsetPoint(parkNorth, parkEast, 2.2, speedMps = 0.2f, accuracy = 3.5f)
        }

        // 2) Walk 320m+ SE along riverbank trail with gentle climb and descent
        for (step in 1..140) {
            val fraction = step / 140.0
            val north = parkNorth - fraction * 240.0 + sin(fraction * Math.PI * 2.0) * 18.0
            val east = parkEast + fraction * 220.0 + cos(fraction * Math.PI) * 12.0
            val alt = 2.2 + sin(fraction * Math.PI * 1.5) * 9.0
            points += offsetPoint(north, east, alt, speedMps = 1.35f, accuracy = 3.2f)
        }

        // 3) Stationary riverbank jitter (within 1.5m radius)
        val bankEnd = points.last()
        val endN = (bankEnd.lat - originLat) * 111_132.0
        val endE = (bankEnd.lon - originLon) * 111_320.0 * cos(Math.toRadians(originLat))
        for (j in 0 until 12) {
            val angle = j * (Math.PI / 6.0)
            points += offsetPoint(
                northMeters = endN + cos(angle) * 1.2,
                eastMeters = endE + sin(angle) * 1.2,
                altDelta = bankEnd.alt - baseAltitudeMeters + sin(angle) * 0.8,
                speedMps = 0.1f,
                accuracy = 3.8f,
            )
        }

        // 4) Return walk back to parked bike anchor within <= 2m
        for (step in 1..140) {
            val fraction = step / 140.0
            val north = endN + (parkNorth - endN) * fraction
            val east = endE + (parkEast - endE) * fraction
            val alt = (bankEnd.alt - baseAltitudeMeters) * (1.0 - fraction) + 2.2 * fraction
            points += offsetPoint(north, east, alt, speedMps = 1.4f, accuracy = 3.1f)
        }

        return points
    }

    private fun offsetPoint(
        northMeters: Double,
        eastMeters: Double,
        altDelta: Double,
        speedMps: Float,
        accuracy: Float,
    ): RoutePoint {
        val lat = originLat + (northMeters / 111_132.0)
        val lon = originLon + (eastMeters / (111_320.0 * cos(Math.toRadians(originLat))))
        return RoutePoint(lat, lon, baseAltitudeMeters + altDelta, speedMps, accuracy)
    }

    data class RoutePoint(
        val lat: Double,
        val lon: Double,
        val alt: Double,
        val speedMps: Float,
        val accuracy: Float,
    )
}
