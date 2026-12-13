package com.trekkova.tk01.platform.storage

import android.content.Context
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.BreadcrumbPoint
import com.trekkova.tk01.core.model.Waypoint
import com.trekkova.tk01.core.reducer.InstrumentAction

/** Atomic persistence coordinator backed by Room WAL. */
class NavigationRepository(
    private val dao: NavigationDao,
) {
    suspend fun getActiveSessionId(): Long? = dao.getActiveSession()?.id
    suspend fun ensureActiveSession(
        profile: ActivityProfile,
        startedAtEpochMs: Long = System.currentTimeMillis(),
    ): Long {
        val existing = dao.getActiveSession()
        if (existing != null) return existing.id
        return dao.insertSession(
            TrackSessionEntity(
                profileName = profile.name,
                startedAtEpochMs = startedAtEpochMs,
                isActive = true,
            ),
        )
    }

    suspend fun closeActiveSession(endedAtEpochMs: Long = System.currentTimeMillis()) {
        val existing = dao.getActiveSession() ?: return
        dao.closeSession(existing.id, endedAtEpochMs)
    }

    suspend fun saveWaypoint(waypoint: Waypoint, sessionId: Long?): Long {
        return dao.insertWaypoint(waypoint.toEntity(sessionId))
    }

    suspend fun appendBreadcrumb(
        sessionId: Long,
        breadcrumb: BreadcrumbPoint,
        totalDistanceMeters: Float,
        totalAscentMeters: Float,
        totalDescentMeters: Float,
    ) {
        dao.insertBreadcrumb(breadcrumb.toEntity(sessionId))
        dao.updateSessionMetrics(
            sessionId = sessionId,
            totalDistanceMeters = totalDistanceMeters,
            totalAscentMeters = totalAscentMeters,
            totalDescentMeters = totalDescentMeters,
        )
    }

    suspend fun loadRestoreAction(): InstrumentAction.RestorePersistedState {
        val waypoints = dao.getAllWaypoints().map { it.toDomain() }
        val activeSession = dao.getActiveSession()
        val breadcrumbs = if (activeSession != null) {
            dao.getBreadcrumbsForSession(activeSession.id).map { it.toDomain() }
        } else {
            emptyList()
        }
        return InstrumentAction.RestorePersistedState(
            waypoints = waypoints,
            breadcrumbs = breadcrumbs,
            totalDistanceMeters = activeSession?.totalDistanceMeters ?: 0f,
            totalAscentMeters = activeSession?.totalAscentMeters ?: 0f,
            totalDescentMeters = activeSession?.totalDescentMeters ?: 0f,
        )
    }

    companion object {
        fun create(context: Context): NavigationRepository {
            return NavigationRepository(TrekkovaDatabase.getInstance(context).navigationDao())
        }
    }
}
