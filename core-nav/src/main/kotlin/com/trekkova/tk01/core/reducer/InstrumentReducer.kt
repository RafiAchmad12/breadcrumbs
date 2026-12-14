package com.trekkova.tk01.core.reducer

import com.trekkova.tk01.core.filter.AccuracyGate
import com.trekkova.tk01.core.filter.KalmanPositionFilter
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
 * Integrates [PositionFilter] zero-velocity locking, [CircularSmoother], [ElevationTracker],
 * and pre-allocated primitive buffers so 90Hz/120Hz UI draws allocate zero heap objects.
 */
class InstrumentReducer(
    initialState: InstrumentUiState = InstrumentUiState(),
    trailCapacity: Int = DEFAULT_TRAIL_CAPACITY,
) {
    private val circularSmoother = CircularSmoother()
    private val elevationTracker = ElevationTracker()
    private val positionFilter = KalmanPositionFilter()

    private var trailLatBuffer = DoubleArray(trailCapacity)
    private var trailLonBuffer = DoubleArray(trailCapacity)
    private var trailCount: Int = 0
    private var trailVersion: Long = 0L
    private var sparklineVersion: Long = 0L
    private var lastBreadcrumb: BreadcrumbPoint? = null

    private val sparklineCopy = FloatArray(ElevationTracker.SPARKLINE_CAPACITY)
    private var nextWaypointId: Long = 1L
    private var wasRidingFast: Boolean = false
    private var autoDroppedBikeAnchor: Boolean = false
    private var arrivalAnnouncedForTargetKey: Long? = null
    private var sessionEndedPreviously: Boolean = false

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
                val keepBacktrack = nextProfile == ActivityProfile.HIKE && state.reverseBacktrackActive
                recomputeTargetMetrics(
                    base = state.copy(
                        profile = nextProfile,
                        activeStampType = nextProfile.stampCycle.first(),
                        reverseBacktrackActive = keepBacktrack,
                        backtrackIndex = if (keepBacktrack) state.backtrackIndex else null,
                    ),
                    events = events,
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
                            reverseBacktrackActive = if (state.activeTargetId == null) false else state.reverseBacktrackActive,
                        ),
                        events = events,
                    )
                }
            }

            is InstrumentAction.CycleActiveTarget -> {
                cycleActiveTarget(action.forward, events)
            }

            InstrumentAction.ToggleBacktrackMode -> {
                if (state.profile == ActivityProfile.HIKE && trailCount > 0) {
                    val enable = !state.reverseBacktrackActive
                    arrivalAnnouncedForTargetKey = null
                    recomputeTargetMetrics(
                        base = state.copy(
                            reverseBacktrackActive = enable,
                            backtrackIndex = if (enable) (trailCount - 1) else null,
                        ),
                        events = events,
                    )
                } else {
                    state
                }
            }

            is InstrumentAction.ToggleRecording -> {
                val nextRec = action.recording ?: !state.isRecording
                if (nextRec != state.isRecording) {
                    events += InstrumentEvent.RecordingStateChanged(nextRec)
                }
                if (nextRec && sessionEndedPreviously) {
                    sessionEndedPreviously = false
                    trailCount = 0
                    trailVersion++
                    sparklineVersion++
                    lastBreadcrumb = null
                    elevationTracker.reset()
                    wasRidingFast = false
                    autoDroppedBikeAnchor = false
                    state.copy(
                        isRecording = true,
                        totalDistanceMeters = 0f,
                        totalAscentMeters = 0f,
                        totalDescentMeters = 0f,
                        trailLatitudes = DoubleArray(0),
                        trailLongitudes = DoubleArray(0),
                        trailCount = 0,
                        trailVersion = trailVersion,
                        sparklineAltitudes = FloatArray(0),
                        sparklineCount = 0,
                        sparklineVersion = sparklineVersion,
                        reverseBacktrackActive = false,
                        backtrackIndex = null,
                    )
                } else {
                    if (!nextRec) {
                        wasRidingFast = false
                        sessionEndedPreviously = trailCount > 0
                    }
                    state.copy(isRecording = nextRec)
                }
            }

            is InstrumentAction.GnssFixReceived -> {
                handleGnssFix(action, events)
            }

            is InstrumentAction.HeadingSampleReceived -> {
                val fix = state.currentFix
                if (action.source == CompassSource.GPS_COG &&
                    (fix == null || !fix.hasBearing || fix.speedMps < ActivityProfile.GPS_COG_MIN_SPEED_MPS)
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
                    val stale = ageMs > ActivityProfile.STALE_FIX_THRESHOLD_MS
                    // Avoid pointless 1Hz UI recompositions while GNSS fixes are fresh (<= 5s).
                    val reportedAge = if (stale) ageMs / 1000L else 0L
                    if (reportedAge == state.lastFixAgeSeconds && stale == state.isFixStale) {
                        state
                    } else {
                        state.copy(
                            lastFixAgeSeconds = reportedAge,
                            isFixStale = stale,
                        )
                    }
                }
            }

            is InstrumentAction.SatellitesChanged -> {
                if (action.satellitesUsed == state.satellitesUsed &&
                    action.satellitesInView == state.satellitesInView
                ) {
                    state
                } else {
                    state.copy(
                        satellitesUsed = action.satellitesUsed,
                        satellitesInView = action.satellitesInView,
                    )
                }
            }

            is InstrumentAction.CompassHardwareChanged -> {
                state.copy(
                    compassSource = action.source,
                    compassNeedsCalibration = action.needsCalibration,
                )
            }

            is InstrumentAction.LocationProviderStateChanged -> {
                state.copy(isLocationProviderEnabled = action.enabled)
            }

            is InstrumentAction.RestorePersistedState -> {
                restoreState(action)
            }
        }

        return ReductionResult(state = state, events = events)
    }

    private fun cycleActiveTarget(
        forward: Boolean,
        events: MutableList<InstrumentEvent>,
    ): InstrumentUiState {
        val wps = state.waypoints
        val canBacktrack = state.profile == ActivityProfile.HIKE && trailCount > 0
        if (wps.isEmpty() && !canBacktrack) return state

        arrivalAnnouncedForTargetKey = null
        val totalSlots = wps.size + if (canBacktrack) 1 else 0
        val currentSlot = when {
            state.reverseBacktrackActive && canBacktrack -> wps.size
            else -> wps.indexOfFirst { it.id == state.activeTargetId }.takeIf { it >= 0 } ?: -1
        }
        val nextSlot = when {
            currentSlot < 0 -> 0
            forward -> (currentSlot + 1) % totalSlots
            else -> (currentSlot - 1 + totalSlots) % totalSlots
        }

        return if (canBacktrack && nextSlot == wps.size) {
            recomputeTargetMetrics(
                base = state.copy(
                    reverseBacktrackActive = true,
                    backtrackIndex = trailCount - 1,
                ),
                events = events,
            )
        } else {
            recomputeTargetMetrics(
                base = state.copy(
                    activeTargetId = wps[nextSlot].id,
                    reverseBacktrackActive = false,
                    backtrackIndex = null,
                ),
                events = events,
            )
        }
    }

    private fun handleGnssFix(
        action: InstrumentAction.GnssFixReceived,
        events: MutableList<InstrumentEvent>,
    ): InstrumentUiState {
        val rawFix = action.fix
        val ageMs = (action.nowEpochMs - rawFix.timestampEpochMs).coerceAtLeast(0L)
        val fixIsStale = ageMs > ActivityProfile.STALE_FIX_THRESHOLD_MS
        val isAccurate = AccuracyGate.accepts(rawFix, state.profile)

        if (!isAccurate) {
            val shouldUpdateCoarse = state.currentFix == null || state.isFixStale || state.isDegradedAccuracy
            if (!shouldUpdateCoarse) {
                events += InstrumentEvent.FixProcessed(
                    rawAccuracyMeters = rawFix.accuracyMeters,
                    jumpMeters = 0.0,
                    rejectedSpike = true,
                    stationaryLocked = state.isStationaryLocked,
                    isDegraded = true,
                    trailAppended = false,
                )
                return state.copy(
                    satellitesUsed = rawFix.satellitesUsed,
                    satellitesInView = rawFix.satellitesInView,
                )
            }
            val filtered = positionFilter.filter(rawFix, state.profile, action.deviceMotionStationary)
            val coarseFix = filtered.stabilizedFix
            events += InstrumentEvent.FixProcessed(
                rawAccuracyMeters = rawFix.accuracyMeters,
                jumpMeters = filtered.jumpMeters,
                rejectedSpike = filtered.rejectedSpike,
                stationaryLocked = filtered.isStationaryLocked,
                isDegraded = true,
                trailAppended = false,
            )
            // Freeze elevation and displayed accuracy while stationary-locked so indoor noise never twitches
            val lockedElevation = if (filtered.isStationaryLocked && state.currentElevationMeters != null) {
                state.currentElevationMeters
            } else {
                elevationTracker.currentAltitudeMeters ?: rawFix.altitudeMeters
            }
            val degradedBase = state.copy(
                currentFix = coarseFix,
                isDegradedAccuracy = true,
                isStationaryLocked = filtered.isStationaryLocked,
                lastFixAgeSeconds = if (fixIsStale) ageMs / 1000L else 0L,
                isFixStale = fixIsStale,
                satellitesUsed = rawFix.satellitesUsed,
                satellitesInView = rawFix.satellitesInView,
                currentElevationMeters = lockedElevation,
            )
            return recomputeTargetMetrics(degradedBase, events)
        }

        val filtered = positionFilter.filter(rawFix, state.profile, action.deviceMotionStationary)
        val fix = filtered.stabilizedFix

        // Freeze elevation updates while stationary-locked so indoor vertical noise never drifts altitude
        val sparkChanged = if (!filtered.isStationaryLocked || elevationTracker.anchorAltitudeMeters == null) {
            elevationTracker.update(
                altitudeMeters = fix.altitudeMeters,
                hasBarometer = fix.hasBarometerAltitude,
                verticalAccuracyMeters = fix.verticalAccuracyMeters,
            )
        } else {
            false
        }
        val sparkCount = elevationTracker.copySparklineInto(sparklineCopy)
        if (sparkChanged) sparklineVersion++
        val sparkSnapshot = if (sparkChanged) sparklineCopy.copyOf(sparkCount) else state.sparklineAltitudes

        // If device lacks magnetometer and is genuinely moving, fuse displacement COG smoothly
        var nextHeadingDeg = state.smoothedHeadingDeg
        if (state.compassSource == CompassSource.GPS_COG && !filtered.isStationaryLocked) {
            val cogDeg = when {
                fix.hasBearing && fix.speedMps >= ActivityProfile.GPS_COG_MIN_SPEED_MPS -> fix.bearingDeg.toDouble()
                filtered.derivedCogDeg != null -> filtered.derivedCogDeg
                else -> null
            }
            if (cogDeg != null) {
                nextHeadingDeg = circularSmoother.update(cogDeg)
            }
        }

        var totalDistance = state.totalDistanceMeters
        var trailUpdated = false
        if (state.isRecording &&
            !fixIsStale &&
            !filtered.rejectedSpike &&
            StationaryFilter.shouldAppendBreadcrumb(
                candidate = fix,
                lastBreadcrumb = lastBreadcrumb,
                profile = state.profile,
                isStationaryLocked = filtered.isStationaryLocked,
            )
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
            trailVersion++
            events += InstrumentEvent.BreadcrumbAppended(
                breadcrumb = point,
                totalDistanceMeters = totalDistance,
                totalAscentMeters = elevationTracker.totalAscentMeters,
                totalDescentMeters = elevationTracker.totalDescentMeters,
            )
        }

        events += InstrumentEvent.FixProcessed(
            rawAccuracyMeters = rawFix.accuracyMeters,
            jumpMeters = filtered.jumpMeters,
            rejectedSpike = filtered.rejectedSpike,
            stationaryLocked = filtered.isStationaryLocked,
            isDegraded = false,
            trailAppended = trailUpdated,
        )

        var updatedWaypoints = state.waypoints
        var updatedTargetId = state.activeTargetId
        if (state.profile == ActivityProfile.RIDE && !fixIsStale) {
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
            isDegradedAccuracy = false,
            isStationaryLocked = filtered.isStationaryLocked,
            smoothedHeadingDeg = nextHeadingDeg,
            lastFixAgeSeconds = if (fixIsStale) ageMs / 1000L else 0L,
            isFixStale = fixIsStale,
            satellitesUsed = fix.satellitesUsed,
            satellitesInView = fix.satellitesInView,
            waypoints = updatedWaypoints,
            activeTargetId = updatedTargetId,
            totalDistanceMeters = totalDistance,
            totalAscentMeters = elevationTracker.totalAscentMeters,
            totalDescentMeters = elevationTracker.totalDescentMeters,
            currentElevationMeters = elevationTracker.currentAltitudeMeters,
            trailLatitudes = if (trailUpdated) trailLatBuffer.copyOf(trailCount) else state.trailLatitudes,
            trailLongitudes = if (trailUpdated) trailLonBuffer.copyOf(trailCount) else state.trailLongitudes,
            trailCount = trailCount,
            trailVersion = trailVersion,
            sparklineAltitudes = sparkSnapshot,
            sparklineCount = sparkCount,
            sparklineVersion = sparklineVersion,
        )

        return recomputeTargetMetrics(nextBase, events)
    }

    private fun recomputeTargetMetrics(
        base: InstrumentUiState,
        events: MutableList<InstrumentEvent>,
    ): InstrumentUiState {
        val fix = base.currentFix ?: return base

        if (base.reverseBacktrackActive && base.profile == ActivityProfile.HIKE && trailCount > 0) {
            var idx = (base.backtrackIndex ?: (trailCount - 1)).coerceIn(0, trailCount - 1)
            var distance = NavigationMath.distanceMeters(
                fix.latitude,
                fix.longitude,
                trailLatBuffer[idx],
                trailLonBuffer[idx],
            )
            while (idx > 0 && distance <= BACKTRACK_WAYPOINT_ADVANCE_METERS) {
                idx--
                distance = NavigationMath.distanceMeters(
                    fix.latitude,
                    fix.longitude,
                    trailLatBuffer[idx],
                    trailLonBuffer[idx],
                )
            }
            val bearing = NavigationMath.forwardBearingDeg(
                fix.latitude,
                fix.longitude,
                trailLatBuffer[idx],
                trailLonBuffer[idx],
            )
            val relArrow = NavigationMath.relativeArrowDeg(bearing, base.smoothedHeadingDeg)
            val etaSeconds = if (fix.speedMps >= ActivityProfile.IDLE_SPEED_THRESHOLD_MPS) {
                (distance / fix.speedMps).toLong().coerceAtLeast(1L)
            } else {
                null
            }
            val arrivedAtTrailhead = idx == 0 && distance <= ActivityProfile.ARRIVAL_RADIUS_METERS
            if (arrivedAtTrailhead && arrivalAnnouncedForTargetKey != BACKTRACK_ARRIVAL_KEY) {
                arrivalAnnouncedForTargetKey = BACKTRACK_ARRIVAL_KEY
                val trailheadWp = Waypoint(
                    id = BACKTRACK_ARRIVAL_KEY,
                    label = "TRAILHEAD",
                    stampType = StampType.PIN,
                    latitude = trailLatBuffer[0],
                    longitude = trailLonBuffer[0],
                    altitudeMeters = fix.altitudeMeters,
                    createdAtEpochMs = fix.timestampEpochMs,
                )
                events += InstrumentEvent.ArrivalReached(target = trailheadWp, distanceMeters = distance)
            }
            return base.copy(
                backtrackIndex = idx,
                targetDistanceMeters = distance,
                targetBearingDeg = bearing,
                relativeArrowDeg = relArrow,
                etaSeconds = etaSeconds,
                arrivalTriggered = arrivedAtTrailhead,
            )
        }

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
        if (arrived && arrivalAnnouncedForTargetKey != target.id) {
            arrivalAnnouncedForTargetKey = target.id
            events += InstrumentEvent.ArrivalReached(target = target, distanceMeters = distance)
        } else if (!arrived && arrivalAnnouncedForTargetKey == target.id) {
            arrivalAnnouncedForTargetKey = null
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
        positionFilter.reset()
        action.breadcrumbs.forEach { appendTrailPoint(it) }
        trailVersion++
        sparklineVersion++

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
            trailVersion = trailVersion,
            sparklineAltitudes = sparklineCopy.copyOf(sparkCount),
            sparklineCount = sparkCount,
            sparklineVersion = sparklineVersion,
        )
    }

    companion object {
        const val DEFAULT_TRAIL_CAPACITY: Int = 2048
        private const val BACKTRACK_WAYPOINT_ADVANCE_METERS: Double = 8.0
        private const val BACKTRACK_ARRIVAL_KEY: Long = -999L
    }
}
