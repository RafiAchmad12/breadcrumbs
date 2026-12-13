package com.trekkova.tk01.platform.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface NavigationDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: TrackSessionEntity): Long

    @Query(
        """
        UPDATE track_sessions
        SET totalDistanceMeters = :totalDistanceMeters,
            totalAscentMeters = :totalAscentMeters,
            totalDescentMeters = :totalDescentMeters
        WHERE id = :sessionId
        """,
    )
    suspend fun updateSessionMetrics(
        sessionId: Long,
        totalDistanceMeters: Float,
        totalAscentMeters: Float,
        totalDescentMeters: Float,
    )

    @Query("UPDATE track_sessions SET endedAtEpochMs = :endedAtEpochMs, isActive = 0 WHERE id = :sessionId")
    suspend fun closeSession(sessionId: Long, endedAtEpochMs: Long)

    @Query("SELECT * FROM track_sessions WHERE isActive = 1 ORDER BY startedAtEpochMs DESC LIMIT 1")
    suspend fun getActiveSession(): TrackSessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBreadcrumb(breadcrumb: BreadcrumbEntity): Long

    @Query("SELECT * FROM breadcrumbs WHERE sessionId = :sessionId ORDER BY timestampEpochMs ASC, id ASC")
    suspend fun getBreadcrumbsForSession(sessionId: Long): List<BreadcrumbEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWaypoint(waypoint: WaypointEntity): Long

    @Query("SELECT * FROM waypoints ORDER BY createdAtEpochMs ASC, id ASC")
    suspend fun getAllWaypoints(): List<WaypointEntity>

    @Query("SELECT * FROM waypoints ORDER BY createdAtEpochMs ASC, id ASC")
    fun observeWaypoints(): Flow<List<WaypointEntity>>

    @Query("DELETE FROM waypoints WHERE id = :waypointId")
    suspend fun deleteWaypoint(waypointId: Long)
}
