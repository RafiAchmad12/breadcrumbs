package com.trekkova.tk01.core.reducer

import com.trekkova.tk01.core.filter.AccuracyGate
import com.trekkova.tk01.core.filter.StationaryFilter
import com.trekkova.tk01.core.math.CircularSmoother
import com.trekkova.tk01.core.math.ElevationTracker
import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.BreadcrumbPoint
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.core.model.StampType
import com.trekkova.tk01.core.model.Waypoint

/**
 * Pure deterministic navigation state machine for TREKKOVA TK-01.
 * Owns pre-allocated trail/sparkline buffers so 120Hz UI snapshots avoid heap churn.
 */
class InstrumentReducer(
    initialState: InstrumentUiState = InstrumentUiState(),
    trailCapacity: Int = DEFAULT_TRAIL_CAPACITY,
) {
    private val circularSmoother = CircularSmoother()
    private val elevationTracker = ElevationTracker()

    private var trailLatBuffer = DoubleArray(trailCapacity)
    private var trailLonBuffer = DoubleArray(trailCapacity)
    private var trailCount: Int = 0
    private var lastBreadcrumb: BreadcrumbPoint? = null

    private val sparklineCopy = FloatArray(ElevationTracker.SPARKLINE_CAPACITY)
    private var nextWaypointId: Long = 1L
    private var wasRidingFast: Boolean = false
    private var autoDroppedBikeAnchor: Boolean = false
    private var arrivalAnnouncedForTargetId: Long? = null

    var state: InstrumentUiState = initialState
        private set

    fun dispatch(action: InstrumentAction): ReductionResult {
        val events = mutableListOf<InstrumentEvent>()

        state = when (action) {
            InstrumentAction.CycleBacklight -> {
                state.copy(backlightMode = state.backlightMode.next())
            }

            InstrumentAction.ZoomIn -> {
                state.copy(rangeScale = state.rangeScale.zoomIn())
            }

            InstrumentAction.ZoomOut -> {
                state.copy(rangeScale = state.rangeScale.zoomOut())
            }

            is InstrumentAction.SetRangeScale -> {
                state.copy(rangeScale = action.scale)
            }

            InstrumentAction.CycleViewMode -> {
                state.copy(viewMode = state.viewMode.next())
            }

            InstrumentAction.CycleActivityProfile -> {
                val nextProfile = state.profile.next()
                wasRidingFast = false
                state.copy(
                    profile = nextProfile,
                    activeStampType = nextProfile.stampCycle.first(),
                    reverseBacktrackActive = if (nextProfile == ActivityProfile.HIKE) {
                        state.reverseBacktrackActive
                    } else {
                        false
                    },
                )
            }

            InstrumentAction.MarkWaypointLongPress -> {
                val cycle = state.profile.stampCycle
                val idx = cycle.indexOf(state.activeStampType)
                val nextStamp = if (idx >= 0) cycle[(idx + 1) % cycle.size] else cycle.first()
                state.copy(activeStampType = nextStamp)
            }

            is InstrumentAction.MarkWaypointTap -> {
                val fix = state.currentFix
                if (fix == null) {
                    state
                } else {
                    val created = createWaypoint(
                        stampType = state.activeStampType,
                        latitude = fix.latitude,
                        longitude = fix.longitude,
                        altitudeMeters = fix.altitudeMeters,
                        createdAtEpochMs = action.nowEpochMs,
                    )
                    events += InstrumentEvent.WaypointCreated(created)
                    val updatedWaypoints = state.waypoints + created
                    val updatedTargetId = state.activeTargetId ?: created.id
                    recomputeTargetMetrics(
                        base = state.copy(
                            waypoints = updatedWaypoints,
                            activeTargetId = updatedTargetId,
                        ),
                        events = events,
                    )
                }
            }

            is InstrumentAction.CycleActiveTarget -> {
                val wps = state.waypoints
                if (wps.isEmpty()) {
                    state
                } else {
                    val currentIdx = wps.indexOfFirst { it.id == state.activeTargetId }
                    val nextIdx = when {
                        currentIdx < 0 -> 0
                        action.forward -> (currentIdx + 1) % wps.size
                        else -> (currentIdx - 1 + wps.size) % wps.size
                    }
                    arrivalAnnouncedForTargetId = null
                    recomputeTargetMetrics(
                        base = state.copy(activeTargetId = wps[nextIdx].id),
                        events = events,
                    )
                }
            }

            InstrumentAction.ToggleBacktrackMode -> {
                if (state.profile == ActivityProfile.HIKE && trailCount > 0) {
                    state.copy(reverseBacktrackActive = !state.reverseBacktrackActive)
                } else {
                    state
                }
            }

            is InstrumentAction.ToggleRecording -> {
                val nextRec = action.recording ?: !state.isRecording
                if (nextRec != state.isRecording) {
                    events += InstrumentEvent.RecordingStateChanged(nextRec)
                }
                if (!nextRec) {
                    wasRidingFast = false
                }
                state.copy(isRecording = nextRec)
            }

            is InstrumentAction.GnssFixReceived -> {
                handleGnssFix(action, events)
            }

            is InstrumentAction.HeadingSampleReceived -> {
                val speed = state.currentFix?.speedMps ?: 0f
                if (action.source == CompassSource.GPS_COG &&
                    speed < ActivityProfile.GPS_COG_MIN_SPEED_MPS
                ) {
                    state.copy(compassSource = action.source)
                } else {
                    val smoothed = circularSmoother.update(action.rawHeadingDeg)
                    recomputeTargetMetrics(
                        base = state.copy(
                            smoothedHeadingDeg = smoothed,
                            compassSource = action.source,
                        ),
                        events = events,
                    )
                }
            }

            is InstrumentAction.TickClock -> {
                val fix = state.currentFix
                if (fix == null) {
                    state
                } else {
                    val ageMs = (action.nowEpochMs - fix.timestampEpochMs).coerceAtLeast(0L)
                    state.copy(
                        lastFixAgeSeconds = ageMs / 1000L,
                        isFixStale = ageMs > ActivityProfile.STALE_FIX_THRESHOLD_MS,
                    )
                }
            }

            is InstrumentAction.SatellitesChanged -> {
                state.copy(satellitesUsed = action.satellitesUsed)
            }

            is InstrumentAction.RestorePersistedState -> {
                restoreState(action)
            }
        }

        return ReductionResult(state = state, events = events)
    }

    private fun handleGnssFix(
        action: InstrumentAction.GnssFixReceived,
        events: MutableList<InstrumentEvent>,
    ): InstrumentUiState {
        val fix = action.fix
        if (!AccuracyGate.accepts(fix, state.profile)) {
            return state.copy(satellitesUsed = fix.satellitesUsed)
        }

        elevationTracker.update(fix.altitudeMeters, fix.hasBarometerAltitude)
        val sparkCount = elevationTracker.copySparklineInto(sparklineCopy)
        val sparkSnapshot = sparklineCopy.copyOf(sparkCount)

        var totalDistance = state.totalDistanceMeters
        var trailUpdated = false
        if (state.isRecording &&
            StationaryFilter.shouldAppendBreadcrumb(fix, lastBreadcrumb, state.profile)
        ) {
            val prev = lastBreadcrumb
            if (prev != null) {
                totalDistance += NavigationMath.distanceMeters(
                    prev.latitude,
                    prev.longitude,
                    fix.latitude,
                    fix.longitude,
                ).toFloat()
            }
            val point = BreadcrumbPoint(
                latitude = fix.latitude,
                longitude = fix.longitude,
                altitudeMeters = fix.altitudeMeters,
                accuracyMeters = fix.accuracyMeters,
                speedMps = fix.speedMps,
                timestampEpochMs = fix.timestampEpochMs,
            )
            appendTrailPoint(point)
            trailUpdated = true
            events += InstrumentEvent.BreadcrumbAppended(
                breadcrumb = point,
                totalDistanceMeters = totalDistance,
                totalAscentMeters = elevationTracker.totalAscentMeters,
                totalDescentMeters = elevationTracker.totalDescentMeters,
            )
        }

        var updatedWaypoints = state.waypoints
        var updatedTargetId = state.activeTargetId
        if (state.profile == ActivityProfile.RIDE) {
            if (fix.speedMps > ActivityProfile.RIDE_AUTO_ANCHOR_FAST_MPS) {
                wasRidingFast = true
                autoDroppedBikeAnchor = false
            } else if (wasRidingFast &&
                !autoDroppedBikeAnchor &&
                fix.speedMps < ActivityProfile.RIDE_AUTO_ANCHOR_STOP_MPS
            ) {
                val bikeAnchor = createWaypoint(
                    stampType = StampType.BIKE,
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    altitudeMeters = fix.altitudeMeters,
                    createdAtEpochMs = fix.timestampEpochMs,
                )
                updatedWaypoints = updatedWaypoints + bikeAnchor
                if (updatedTargetId == null) {
                    updatedTargetId = bikeAnchor.id
                }
                autoDroppedBikeAnchor = true
                wasRidingFast = false
                events += InstrumentEvent.WaypointCreated(bikeAnchor)
            }
        }

        val nextBase = state.copy(
            currentFix = fix,
            lastFixAgeSeconds = 0L,
            isFixStale = false,
            satellitesUsed = fix.satellitesUsed,
            waypoints = updatedWaypoints,
            activeTargetId = updatedTargetId,
            totalDistanceMeters = totalDistance,
            totalAscentMeters = elevationTracker.totalAscentMeters,
            totalDescentMeters = elevationTracker.totalDescentMeters,
            currentElevationMeters = elevationTracker.currentAltitudeMeters,
            trailLatitudes = if (trailUpdated) trailLatBuffer.copyOf(trailCount) else state.trailLatitudes,
            trailLongitudes = if (trailUpdated) trailLonBuffer.copyOf(trailCount) else state.trailLongitudes,
            trailCount = trailCount,
            sparklineAltitudes = sparkSnapshot,
            sparklineCount = sparkCount,
        )

        return recomputeTargetMetrics(nextBase, events)
    }

    private fun recomputeTargetMetrics(
        base: InstrumentUiState,
        events: MutableList<InstrumentEvent>,
    ): InstrumentUiState {
        val fix = base.currentFix ?: return base
        val target = base.activeTarget ?: return base.copy(
            targetDistanceMeters = null,
            targetBearingDeg = null,
            relativeArrowDeg = null,
            etaSeconds = null,
            arrivalTriggered = false,
        )

        val distance = NavigationMath.distanceMeters(
            fix.latitude,
            fix.longitude,
            target.latitude,
            target.longitude,
        )
        val bearing = NavigationMath.forwardBearingDeg(
            fix.latitude,
            fix.longitude,
            target.latitude,
            target.longitude,
        )
        val relArrow = NavigationMath.relativeArrowDeg(bearing, base.smoothedHeadingDeg)
        val etaSeconds = if (fix.speedMps >= ActivityProfile.IDLE_SPEED_THRESHOLD_MPS) {
            (distance / fix.speedMps).toLong().coerceAtLeast(1L)
        } else {
            null
        }
        val arrived = distance <= ActivityProfile.ARRIVAL_RADIUS_METERS
        if (arrived && arrivalAnnouncedForTargetId != target.id) {
            arrivalAnnouncedForTargetId = target.id
            events += InstrumentEvent.ArrivalReached(target = target, distanceMeters = distance)
        } else if (!arrived && arrivalAnnouncedForTargetId == target.id) {
            arrivalAnnouncedForTargetId = null
        }

        return base.copy(
            targetDistanceMeters = distance,
            targetBearingDeg = bearing,
            relativeArrowDeg = relArrow,
            etaSeconds = etaSeconds,
            arrivalTriggered = arrived,
        )
    }

    private fun createWaypoint(
        stampType: StampType,
        latitude: Double,
        longitude: Double,
        altitudeMeters: Double,
        createdAtEpochMs: Long,
    ): Waypoint {
        val countForType = state.waypoints.count { it.stampType == stampType }
        val label = if (stampType == StampType.BIKE && countForType == 0) {
            "BIKE"
        } else {
            "%s %02d".format(stampType.code, countForType + 1)
        }
        val id = nextWaypointId++
        return Waypoint(
            id = id,
            label = label,
            stampType = stampType,
            latitude = latitude,
            longitude = longitude,
            altitudeMeters = altitudeMeters,
            isHomeAnchor = stampType == StampType.BIKE,
            createdAtEpochMs = createdAtEpochMs,
        )
    }

    private fun appendTrailPoint(point: BreadcrumbPoint) {
        if (trailCount >= trailLatBuffer.size) {
            val newCap = trailLatBuffer.size * 2
            trailLatBuffer = trailLatBuffer.copyOf(newCap)
            trailLonBuffer = trailLonBuffer.copyOf(newCap)
        }
        trailLatBuffer[trailCount] = point.latitude
        trailLonBuffer[trailCount] = point.longitude
        trailCount++
        lastBreadcrumb = point
    }

    private fun restoreState(action: InstrumentAction.RestorePersistedState): InstrumentUiState {
        trailCount = 0
        lastBreadcrumb = null
        action.breadcrumbs.forEach { appendTrailPoint(it) }

        val maxWpId = action.waypoints.maxOfOrNull { it.id } ?: 0L
        nextWaypointId = maxOf(nextWaypointId, maxWpId + 1L)

        val anchorAlt = action.breadcrumbs.lastOrNull()?.altitudeMeters
        elevationTracker.restore(
            anchorAltitude = anchorAlt,
            ascentMeters = action.totalAscentMeters,
            descentMeters = action.totalDescentMeters,
        )
        val sparkCount = elevationTracker.copySparklineInto(sparklineCopy)

        val defaultTarget = action.waypoints.firstOrNull { it.isHomeAnchor }?.id
            ?: action.waypoints.firstOrNull()?.id

        return state.copy(
            waypoints = action.waypoints,
            activeTargetId = state.activeTargetId ?: defaultTarget,
            totalDistanceMeters = action.totalDistanceMeters,
            totalAscentMeters = action.totalAscentMeters,
            totalDescentMeters = action.totalDescentMeters,
            currentElevationMeters = anchorAlt,
            trailLatitudes = trailLatBuffer.copyOf(trailCount),
            trailLongitudes = trailLonBuffer.copyOf(trailCount),
            trailCount = trailCount,
            sparklineAltitudes = sparklineCopy.copyOf(sparkCount),
            sparklineCount = sparkCount,
        )
    }

    companion object {
        const val DEFAULT_TRAIL_CAPACITY: Int = 2048
    }
}
