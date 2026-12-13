package com.trekkova.tk01.core.reducer

import com.trekkova.tk01.core.model.BreadcrumbPoint
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.GeoFix
import com.trekkova.tk01.core.model.RangeScale
import com.trekkova.tk01.core.model.Waypoint

/** All deterministic inputs driving [InstrumentReducer]. */
sealed interface InstrumentAction {
    data object CycleBacklight : InstrumentAction

    data class MarkWaypointTap(val nowEpochMs: Long) : InstrumentAction

    data object MarkWaypointLongPress : InstrumentAction

    data object ZoomIn : InstrumentAction

    data object ZoomOut : InstrumentAction

    data class SetRangeScale(val scale: RangeScale) : InstrumentAction

    data class CycleActiveTarget(val forward: Boolean = true) : InstrumentAction

    data object CycleViewMode : InstrumentAction

    data object CycleActivityProfile : InstrumentAction

    data object ToggleBacktrackMode : InstrumentAction

    data class ToggleRecording(val recording: Boolean? = null) : InstrumentAction

    data class GnssFixReceived(
        val fix: GeoFix,
        val nowEpochMs: Long = fix.timestampEpochMs,
        val deviceMotionStationary: Boolean? = null,
    ) : InstrumentAction

    data class HeadingSampleReceived(
        val rawHeadingDeg: Double,
        val source: CompassSource,
    ) : InstrumentAction

    data class TickClock(val nowEpochMs: Long) : InstrumentAction

    data class SatellitesChanged(
        val satellitesUsed: Int,
        val satellitesInView: Int = satellitesUsed,
    ) : InstrumentAction

    data class CompassHardwareChanged(
        val source: CompassSource,
        val needsCalibration: Boolean = false,
    ) : InstrumentAction

    data class LocationProviderStateChanged(val enabled: Boolean) : InstrumentAction

    data class RestorePersistedState(
        val waypoints: List<Waypoint>,
        val breadcrumbs: List<BreadcrumbPoint>,
        val totalDistanceMeters: Float,
        val totalAscentMeters: Float,
        val totalDescentMeters: Float,
    ) : InstrumentAction
}

/** Side-effect events emitted by [InstrumentReducer] for Room WAL persistence and tactile haptics. */
sealed interface InstrumentEvent {
    data class WaypointCreated(val waypoint: Waypoint) : InstrumentEvent

    data class BreadcrumbAppended(
        val breadcrumb: BreadcrumbPoint,
        val totalDistanceMeters: Float,
        val totalAscentMeters: Float,
        val totalDescentMeters: Float,
    ) : InstrumentEvent

    data class ArrivalReached(
        val target: Waypoint,
        val distanceMeters: Double,
    ) : InstrumentEvent

    data class RecordingStateChanged(val isRecording: Boolean) : InstrumentEvent

    data class FixProcessed(
        val rawAccuracyMeters: Float,
        val jumpMeters: Double,
        val rejectedSpike: Boolean,
        val stationaryLocked: Boolean,
        val isDegraded: Boolean,
        val trailAppended: Boolean,
    ) : InstrumentEvent
}

data class ReductionResult(
    val state: com.trekkova.tk01.core.model.InstrumentUiState,
    val events: List<InstrumentEvent> = emptyList(),
)
