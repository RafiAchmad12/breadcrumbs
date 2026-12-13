package com.trekkova.tk01.platform.storage

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.trekkova.tk01.core.model.BreadcrumbPoint
import com.trekkova.tk01.core.model.StampType
import com.trekkova.tk01.core.model.Waypoint

@Entity(tableName = "track_sessions")
data class TrackSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileName: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long? = null,
    val totalDistanceMeters: Float = 0f,
    val totalAscentMeters: Float = 0f,
    val totalDescentMeters: Float = 0f,
    val isActive: Boolean = true,
)

@Entity(
    tableName = "breadcrumbs",
    indices = [Index("sessionId")],
)
data class BreadcrumbEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val timestampEpochMs: Long,
)

@Entity(tableName = "waypoints")
data class WaypointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long?,
    val label: String,
    val stampType: String,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double,
    val isHomeAnchor: Boolean = false,
    val createdAtEpochMs: Long,
)

fun BreadcrumbEntity.toDomain(): BreadcrumbPoint = BreadcrumbPoint(
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    accuracyMeters = accuracyMeters,
    speedMps = speedMps,
    timestampEpochMs = timestampEpochMs,
)

fun BreadcrumbPoint.toEntity(sessionId: Long): BreadcrumbEntity = BreadcrumbEntity(
    sessionId = sessionId,
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    accuracyMeters = accuracyMeters,
    speedMps = speedMps,
    timestampEpochMs = timestampEpochMs,
)

fun WaypointEntity.toDomain(): Waypoint = Waypoint(
    id = id,
    label = label,
    stampType = StampType.entries.firstOrNull { it.code == stampType } ?: StampType.SPOT,
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    isHomeAnchor = isHomeAnchor,
    createdAtEpochMs = createdAtEpochMs,
)

fun Waypoint.toEntity(sessionId: Long?): WaypointEntity = WaypointEntity(
    sessionId = sessionId,
    label = label,
    stampType = stampType.code,
    latitude = latitude,
    longitude = longitude,
    altitudeMeters = altitudeMeters,
    isHomeAnchor = isHomeAnchor,
    createdAtEpochMs = createdAtEpochMs,
)
