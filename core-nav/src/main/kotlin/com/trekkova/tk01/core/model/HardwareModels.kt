package com.trekkova.tk01.core.model

/** Live GNSS fix delivered by platform location adapter or route simulator. */
data class GeoFix(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val bearingDeg: Float,
    val timestampEpochMs: Long,
    val satellitesUsed: Int = 0,
    val satellitesInView: Int = 0,
    val hasBearing: Boolean = true,
    val bearingAccuracyDeg: Float = 0f,
    val verticalAccuracyMeters: Float = 0f,
    val hasBarometerAltitude: Boolean = false,
)

/** Saved field waypoint or home anchor persisted atomically via Room WAL. */
data class Waypoint(
    val id: Long,
    val label: String,
    val stampType: StampType,
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double,
    val isHomeAnchor: Boolean = false,
    val createdAtEpochMs: Long,
)

/** Accepted breadcrumb coordinate along a recorded or active track. */
data class BreadcrumbPoint(
    val latitude: Double,
    val longitude: Double,
    val altitudeMeters: Double,
    val accuracyMeters: Float,
    val speedMps: Float,
    val timestampEpochMs: Long,
)

/** Quick-stamp categories available via MARK WAYPOINT long-press cycling. */
enum class StampType(val code: String) {
    SPOT("SPOT"),
    SNAG("SNAG"),
    LAUNCH("LAUNCH"),
    BIKE("BIKE"),
    PIN("PIN"),
    CAMP("CAMP"),
    WATER("WATER"),
    STOP("STOP"),
    VIEW("VIEW"),
}

/** Discrete radar zoom notches matching the knurled RANGE SCALE wheel. */
enum class RangeScale(val meters: Int, val label: String) {
    M50(50, "50m"),
    M100(100, "100m"),
    M250(250, "250m"),
    M500(500, "500m"),
    M1000(1000, "1km");

    fun zoomIn(): RangeScale = entries[(ordinal - 1).coerceAtLeast(0)]

    fun zoomOut(): RangeScale = entries[(ordinal + 1).coerceAtMost(entries.lastIndex)]
}

/** LCD illumination states cycled by tapping the top 65% glass viewport. */
enum class BacklightMode(val footerLabel: String) {
    TRANSFLECTIVE_DAY("DAY"),
    EL_CYAN("EL CYAN"),
    NIGHT_AMBER("AMBER");

    fun next(): BacklightMode = entries[(ordinal + 1) % entries.size]
}

/** Primary LCD display modes cycled by tapping the VIEW MODE key. */
enum class ViewMode(val label: String) {
    COMPASS("COMPASS"),
    TRAIL("TRAIL"),
    TRIP("TRIP");

    fun next(): ViewMode = entries[(ordinal + 1) % entries.size]
}

/** Active heading source for status footer diagnostics. */
enum class CompassSource(val footerLabel: String) {
    MAGNETOMETER("CALIBRATED"),
    GPS_COG("GPS-COG"),
}
