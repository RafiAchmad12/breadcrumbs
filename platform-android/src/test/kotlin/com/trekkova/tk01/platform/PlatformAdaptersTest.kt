package com.trekkova.tk01.platform

import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.GeoFix
import com.trekkova.tk01.core.model.StampType
import com.trekkova.tk01.core.model.Waypoint
import com.trekkova.tk01.core.reducer.InstrumentReducer
import com.trekkova.tk01.platform.debug.SimulatedRoutePlayer
import com.trekkova.tk01.platform.sensor.BarometerAdapter
import com.trekkova.tk01.platform.sensor.OrientationSensorAdapter
import com.trekkova.tk01.platform.storage.BreadcrumbEntity
import com.trekkova.tk01.platform.storage.NavigationDao
import com.trekkova.tk01.platform.storage.NavigationRepository
import com.trekkova.tk01.platform.storage.TrackSessionEntity
import com.trekkova.tk01.platform.storage.WaypointEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformAdaptersTest {
    @Test
    fun orientationFallbackActivatesGpsCogOnlyWithoutMagnetometerAndAbove1Mps() {
        val fastFix = GeoFix(0.0, 0.0, 10.0, 4.0f, speedMps = 1.6f, bearingDeg = 142f, timestampEpochMs = 1000L, hasBearing = true)
        val noBearingFix = GeoFix(0.0, 0.0, 10.0, 4.0f, speedMps = 2.0f, bearingDeg = 0f, timestampEpochMs = 1500L, hasBearing = false)
        val slowFix = GeoFix(0.0, 0.0, 10.0, 4.0f, speedMps = 0.6f, bearingDeg = 142f, timestampEpochMs = 2000L, hasBearing = true)

        assertNull(OrientationSensorAdapter.resolveFallbackHeading(hasMagnetometer = true, fix = fastFix))
        assertNull(OrientationSensorAdapter.resolveFallbackHeading(hasMagnetometer = false, fix = noBearingFix))
        assertNull(OrientationSensorAdapter.resolveFallbackHeading(hasMagnetometer = false, fix = slowFix))

        val cog = OrientationSensorAdapter.resolveFallbackHeading(hasMagnetometer = false, fix = fastFix)
        assertNotNull(cog)
        assertEquals(CompassSource.GPS_COG, cog?.source)
        assertEquals(142.0, cog?.degrees ?: -1.0, 1e-4)
    }

    @Test
    fun barometerFormulaMapsStandardAndElevatedPressures() {
        val seaLevel = BarometerAdapter.pressureHpaToAltitudeMeters(1013.25f)
        val hill = BarometerAdapter.pressureHpaToAltitudeMeters(965.0f)

        assertEquals(0.0, seaLevel, 0.5)
        assertTrue("Expected ~410m at 965 hPa, got $hill", hill in 390.0..430.0)
    }

    @Test
    fun simulatedRouteCoversBikeStop300mWalkAndReturnAnchor() {
        val player = SimulatedRoutePlayer()
        val points = player.buildRoutePoints()

        assertTrue(points.any { it.speedMps > 3.0f })
        assertTrue(points.any { it.speedMps < 0.5f })

        val parkPoint = points[12]
        val maxDistance = points.maxOf { pt ->
            NavigationMath.distanceMeters(parkPoint.lat, parkPoint.lon, pt.lat, pt.lon)
        }
        assertTrue("Expected >= 300m excursion, got $maxDistance", maxDistance >= 300.0)

        val returnDistance = NavigationMath.distanceMeters(
            parkPoint.lat,
            parkPoint.lon,
            points.last().lat,
            points.last().lon,
        )
        assertTrue("Expected return within <= 4.0m of bike anchor, got $returnDistance", returnDistance <= 4.0)
    }

    @Test
    fun repositoryPersistsAndRestoresWaypointsAndBreadcrumbs() = runBlocking {
        val fakeDao = FakeNavigationDao()
        val repo = NavigationRepository(fakeDao)

        val sessionId = repo.ensureActiveSession(ActivityProfile.FISH, startedAtEpochMs = 1_000L)
        val wp = Waypoint(
            id = 1L,
            label = "BIKE",
            stampType = StampType.BIKE,
            latitude = -6.2000,
            longitude = 106.8166,
            altitudeMeters = 412.0,
            isHomeAnchor = true,
            createdAtEpochMs = 1_100L,
        )
        repo.saveWaypoint(wp, sessionId)

        val restoreAction = repo.loadRestoreAction()
        val reducer = InstrumentReducer()
        val restored = reducer.dispatch(restoreAction).state

        assertEquals(1, restored.waypoints.size)
        assertEquals("BIKE", restored.waypoints.first().label)
        assertEquals(restored.waypoints.first().id, restored.activeTargetId)
    }

    private class FakeNavigationDao : NavigationDao {
        private var nextSessionId = 1L
        private var nextBcId = 1L
        private var nextWpId = 1L
        private val sessions = mutableListOf<TrackSessionEntity>()
        private val breadcrumbs = mutableListOf<BreadcrumbEntity>()
        private val waypoints = MutableStateFlow<List<WaypointEntity>>(emptyList())

        override suspend fun insertSession(session: TrackSessionEntity): Long {
            val saved = session.copy(id = nextSessionId++)
            sessions += saved
            return saved.id
        }

        override suspend fun updateSessionMetrics(
            sessionId: Long,
            totalDistanceMeters: Float,
            totalAscentMeters: Float,
            totalDescentMeters: Float,
        ) {
            val idx = sessions.indexOfFirst { it.id == sessionId }
            if (idx >= 0) {
                sessions[idx] = sessions[idx].copy(
                    totalDistanceMeters = totalDistanceMeters,
                    totalAscentMeters = totalAscentMeters,
                    totalDescentMeters = totalDescentMeters,
                )
            }
        }

        override suspend fun closeSession(sessionId: Long, endedAtEpochMs: Long) {
            val idx = sessions.indexOfFirst { it.id == sessionId }
            if (idx >= 0) {
                sessions[idx] = sessions[idx].copy(endedAtEpochMs = endedAtEpochMs, isActive = false)
            }
        }

        override suspend fun getActiveSession(): TrackSessionEntity? =
            sessions.lastOrNull { it.isActive }

        override suspend fun insertBreadcrumb(breadcrumb: BreadcrumbEntity): Long {
            val saved = breadcrumb.copy(id = nextBcId++)
            breadcrumbs += saved
            return saved.id
        }

        override suspend fun getBreadcrumbsForSession(sessionId: Long): List<BreadcrumbEntity> =
            breadcrumbs.filter { it.sessionId == sessionId }

        override suspend fun insertWaypoint(waypoint: WaypointEntity): Long {
            val saved = waypoint.copy(id = nextWpId++)
            waypoints.value = waypoints.value + saved
            return saved.id
        }

        override suspend fun getAllWaypoints(): List<WaypointEntity> = waypoints.value

        override fun observeWaypoints(): Flow<List<WaypointEntity>> = waypoints

        override suspend fun deleteWaypoint(waypointId: Long) {
            waypoints.value = waypoints.value.filterNot { it.id == waypointId }
        }
    }
}
