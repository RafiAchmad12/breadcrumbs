package com.trekkova.tk01.core.model

/**
 * Immutable snapshot consumed by the 120Hz Compose Canvas and tactile hardware deck.
 * Trail and sparkline arrays are pre-allocated primitive structures to prevent GC churn.
 */
data class InstrumentUiState(
    val profile: ActivityProfile = ActivityProfile.FISH,
    val viewMode: ViewMode = ViewMode.TRAIL,
    val backlightMode: BacklightMode = BacklightMode.TRANSFLECTIVE_DAY,
    val rangeScale: RangeScale = RangeScale.M250,
    val activeStampType: StampType = StampType.SPOT,
    val isRecording: Boolean = false,
    val smoothedHeadingDeg: Double = 0.0,
    val compassSource: CompassSource = CompassSource.MAGNETOMETER,
    val currentFix: GeoFix? = null,
    val lastFixAgeSeconds: Long = 0L,
    val isFixStale: Boolean = false,
    val satellitesUsed: Int = 0,
    val waypoints: List<Waypoint> = emptyList(),
    val activeTargetId: Long? = null,
    val targetDistanceMeters: Double? = null,
    val targetBearingDeg: Double? = null,
    val relativeArrowDeg: Float? = null,
    val etaSeconds: Long? = null,
    val totalDistanceMeters: Float = 0f,
    val totalAscentMeters: Float = 0f,
    val totalDescentMeters: Float = 0f,
    val currentElevationMeters: Double? = null,
    val trailLatitudes: DoubleArray = DoubleArray(0),
    val trailLongitudes: DoubleArray = DoubleArray(0),
    val trailCount: Int = 0,
    val sparklineAltitudes: FloatArray = FloatArray(0),
    val sparklineCount: Int = 0,
    val reverseBacktrackActive: Boolean = false,
    val arrivalTriggered: Boolean = false,
) {
    val activeTarget: Waypoint?
        get() = waypoints.firstOrNull { it.id == activeTargetId }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is InstrumentUiState) return false
        return profile == other.profile &&
            viewMode == other.viewMode &&
            backlightMode == other.backlightMode &&
            rangeScale == other.rangeScale &&
            activeStampType == other.activeStampType &&
            isRecording == other.isRecording &&
            smoothedHeadingDeg == other.smoothedHeadingDeg &&
            compassSource == other.compassSource &&
            currentFix == other.currentFix &&
            lastFixAgeSeconds == other.lastFixAgeSeconds &&
            isFixStale == other.isFixStale &&
            satellitesUsed == other.satellitesUsed &&
            waypoints == other.waypoints &&
            activeTargetId == other.activeTargetId &&
            targetDistanceMeters == other.targetDistanceMeters &&
            targetBearingDeg == other.targetBearingDeg &&
            relativeArrowDeg == other.relativeArrowDeg &&
            etaSeconds == other.etaSeconds &&
            totalDistanceMeters == other.totalDistanceMeters &&
            totalAscentMeters == other.totalAscentMeters &&
            totalDescentMeters == other.totalDescentMeters &&
            currentElevationMeters == other.currentElevationMeters &&
            trailLatitudes.contentEquals(other.trailLatitudes) &&
            trailLongitudes.contentEquals(other.trailLongitudes) &&
            trailCount == other.trailCount &&
            sparklineAltitudes.contentEquals(other.sparklineAltitudes) &&
            sparklineCount == other.sparklineCount &&
            reverseBacktrackActive == other.reverseBacktrackActive &&
            arrivalTriggered == other.arrivalTriggered
    }

    override fun hashCode(): Int {
        var result = profile.hashCode()
        result = 31 * result + viewMode.hashCode()
        result = 31 * result + backlightMode.hashCode()
        result = 31 * result + rangeScale.hashCode()
        result = 31 * result + activeStampType.hashCode()
        result = 31 * result + isRecording.hashCode()
        result = 31 * result + smoothedHeadingDeg.hashCode()
        result = 31 * result + compassSource.hashCode()
        result = 31 * result + (currentFix?.hashCode() ?: 0)
        result = 31 * result + lastFixAgeSeconds.hashCode()
        result = 31 * result + isFixStale.hashCode()
        result = 31 * result + satellitesUsed
        result = 31 * result + waypoints.hashCode()
        result = 31 * result + (activeTargetId?.hashCode() ?: 0)
        result = 31 * result + (targetDistanceMeters?.hashCode() ?: 0)
        result = 31 * result + (targetBearingDeg?.hashCode() ?: 0)
        result = 31 * result + (relativeArrowDeg?.hashCode() ?: 0)
        result = 31 * result + (etaSeconds?.hashCode() ?: 0)
        result = 31 * result + totalDistanceMeters.hashCode()
        result = 31 * result + totalAscentMeters.hashCode()
        result = 31 * result + totalDescentMeters.hashCode()
        result = 31 * result + (currentElevationMeters?.hashCode() ?: 0)
        result = 31 * result + trailLatitudes.contentHashCode()
        result = 31 * result + trailLongitudes.contentHashCode()
        result = 31 * result + trailCount
        result = 31 * result + sparklineAltitudes.contentHashCode()
        result = 31 * result + sparklineCount
        result = 31 * result + reverseBacktrackActive.hashCode()
        result = 31 * result + arrivalTriggered.hashCode()
        return result
    }
}
