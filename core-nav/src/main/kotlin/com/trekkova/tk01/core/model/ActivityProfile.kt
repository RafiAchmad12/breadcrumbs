package com.trekkova.tk01.core.model

/**
 * Activity-specific GNSS polling, accuracy gating, stationary step, and stamp defaults.
 * Long-pressing VIEW MODE cycles through these profiles without altering layout.
 */
enum class ActivityProfile(
    val movingPollMs: Long,
    val idlePollMs: Long,
    val maxAccuracyMeters: Float,
    val minStepMeters: Float,
    val stampCycle: List<StampType>,
) {
    FISH(
        movingPollMs = 3_000L,
        idlePollMs = 20_000L,
        maxAccuracyMeters = 12.0f,
        minStepMeters = 6.0f,
        stampCycle = listOf(StampType.SPOT, StampType.SNAG, StampType.LAUNCH, StampType.BIKE),
    ),
    HIKE(
        movingPollMs = 2_000L,
        idlePollMs = 10_000L,
        maxAccuracyMeters = 15.0f,
        minStepMeters = 5.0f,
        stampCycle = listOf(StampType.PIN, StampType.CAMP, StampType.WATER, StampType.BIKE),
    ),
    RIDE(
        movingPollMs = 1_000L,
        idlePollMs = 5_000L,
        maxAccuracyMeters = 20.0f,
        minStepMeters = 10.0f,
        stampCycle = listOf(StampType.BIKE, StampType.STOP, StampType.VIEW),
    );

    fun next(): ActivityProfile = entries[(ordinal + 1) % entries.size]

    companion object {
        const val IDLE_SPEED_THRESHOLD_MPS: Float = 0.3f
        const val GPS_COG_MIN_SPEED_MPS: Float = 1.0f
        const val RIDE_AUTO_ANCHOR_FAST_MPS: Float = 3.0f
        const val RIDE_AUTO_ANCHOR_STOP_MPS: Float = 0.5f
        const val ARRIVAL_RADIUS_METERS: Double = 4.0
        const val STALE_FIX_THRESHOLD_MS: Long = 5_000L
        const val MAX_WAYPOINTS_DISPLAY: Int = 100
    }
}
