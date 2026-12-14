package com.trekkova.tk01.core.reducer

import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.BacklightMode
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.GeoFix
import com.trekkova.tk01.core.model.StampType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class InstrumentReducerTest {
    @Test
    fun `backlight and mark waypoint stamps cycle and auto-number deterministically`() {
        val reducer = InstrumentReducer()

        assertEquals(BacklightMode.EL_CYAN, reducer.dispatch(InstrumentAction.CycleBacklight).state.backlightMode)
        assertEquals(BacklightMode.NIGHT_AMBER, reducer.dispatch(InstrumentAction.CycleBacklight).state.backlightMode)
        assertEquals(BacklightMode.TRANSFLECTIVE_DAY, reducer.dispatch(InstrumentAction.CycleBacklight).state.backlightMode)

        reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-6.2000, 106.8166, 30.0, 4.0f, 0.5f, 0f, 1_000L, satellitesUsed = 14),
            ),
        )

        val spot1 = reducer.dispatch(InstrumentAction.MarkWaypointTap(1_100L))
        assertEquals(1, spot1.state.waypoints.size)
        assertEquals("SPOT 01", spot1.state.waypoints[0].label)
        assertEquals(spot1.state.waypoints[0].id, spot1.state.activeTargetId)

        // Long press 3 times: SPOT -> SNAG -> LAUNCH -> BIKE
        reducer.dispatch(InstrumentAction.MarkWaypointLongPress)
        reducer.dispatch(InstrumentAction.MarkWaypointLongPress)
        val bikeMode = reducer.dispatch(InstrumentAction.MarkWaypointLongPress).state
        assertEquals(StampType.BIKE, bikeMode.activeStampType)

        val afterBike = reducer.dispatch(InstrumentAction.MarkWaypointTap(2_000L)).state
        assertEquals("BIKE", afterBike.waypoints[1].label)
        assertTrue(afterBike.waypoints[1].isHomeAnchor)
        // Active target remains SPOT 01 until cycled
        assertEquals("SPOT 01", afterBike.activeTarget?.label)

        val switched = reducer.dispatch(InstrumentAction.CycleActiveTarget(forward = true)).state
        assertEquals("BIKE", switched.activeTarget?.label)
    }

    @Test
    fun `ride profile auto-drops BIKE anchor when stopping after riding fast`() {
        val reducer = InstrumentReducer()
        reducer.dispatch(InstrumentAction.CycleActivityProfile) // FISH -> HIKE
        reducer.dispatch(InstrumentAction.CycleActivityProfile) // HIKE -> RIDE
        assertEquals(ActivityProfile.RIDE, reducer.state.profile)

        reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-6.2000, 106.8166, 20.0, 6.0f, 5.2f, 90f, 1_000L),
            ),
        )
        assertTrue(reducer.state.waypoints.isEmpty())

        val stopped = reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-6.2000, 106.8170, 20.0, 5.0f, 0.2f, 90f, 5_000L),
            ),
        )
        assertEquals(1, stopped.state.waypoints.size)
        assertEquals("BIKE", stopped.state.waypoints[0].label)
        assertTrue(stopped.state.waypoints[0].isHomeAnchor)
        assertTrue(stopped.events.any { it is InstrumentEvent.WaypointCreated })
    }

    @Test
    fun `stale fix warning triggers past 5s and arrival triggers within 4m`() {
        val reducer = InstrumentReducer()
        reducer.dispatch(InstrumentAction.ToggleRecording(true))
        reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-6.2000, 106.8166, 20.0, 4.0f, 1.2f, 0f, 10_000L),
            ),
        )
        reducer.dispatch(InstrumentAction.MarkWaypointTap(10_500L))

        val fresh = reducer.dispatch(InstrumentAction.TickClock(14_000L)).state
        assertFalse(fresh.isFixStale)
        assertEquals(0L, fresh.lastFixAgeSeconds)

        val stale = reducer.dispatch(InstrumentAction.TickClock(18_000L)).state
        assertTrue(stale.isFixStale)
        assertEquals(8L, stale.lastFixAgeSeconds)

        // Move 100m away then return within 2m
        reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-6.1991, 106.8166, 20.0, 4.0f, 1.4f, 180f, 20_000L),
            ),
        )
        assertFalse(reducer.state.arrivalTriggered)
        assertNotNull(reducer.state.etaSeconds)

        val arrived = reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-6.20001, 106.8166, 20.0, 3.0f, 0.8f, 180f, 30_000L),
            ),
        )
        assertTrue(arrived.state.arrivalTriggered)
        assertTrue(arrived.events.any { it is InstrumentEvent.ArrivalReached })
    }

    @Test
    fun `gps cog fallback ignores bearing below 1 mps`() {
        val reducer = InstrumentReducer()
        reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-6.2000, 106.8166, 20.0, 4.0f, 0.4f, 0f, 1_000L),
            ),
        )
        val slow = reducer.dispatch(InstrumentAction.HeadingSampleReceived(145.0, CompassSource.GPS_COG)).state
        assertEquals(0.0, slow.smoothedHeadingDeg, 1e-6)
        assertEquals(CompassSource.GPS_COG, slow.compassSource)

        // Fast fix without valid bearing flag must also be ignored
        reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-6.2000, 106.8166, 20.0, 4.0f, 2.5f, 0f, 2_000L, hasBearing = false),
            ),
        )
        val noBearing = reducer.dispatch(InstrumentAction.HeadingSampleReceived(145.0, CompassSource.GPS_COG)).state
        assertEquals(0.0, noBearing.smoothedHeadingDeg, 1e-6)
    }

    @Test
    fun `degraded accuracy fix shows coarse location and uncertainty without polluting trail`() {
        val reducer = InstrumentReducer()
        reducer.dispatch(InstrumentAction.ToggleRecording(true))

        val weak = reducer.dispatch(
            InstrumentAction.GnssFixReceived(
                GeoFix(-0.044576, 109.325190, 26.6, 49.4f, 0f, 0f, 10_000L, satellitesUsed = 0, satellitesInView = 8),
            ),
        ).state

        assertNotNull(weak.currentFix)
        assertTrue(weak.isDegradedAccuracy)
        assertEquals(0, weak.trailCount)
        assertEquals(8, weak.satellitesInView)

        // Survival waypoint marking still succeeds even under weak canopy signal
        val marked = reducer.dispatch(InstrumentAction.MarkWaypointTap(10_500L)).state
        assertEquals(1, marked.waypoints.size)
    }

    @Test
    fun `hike reverse backtrack walks backward along trail and resets cleanly on new session`() {
        val reducer = InstrumentReducer()
        reducer.dispatch(InstrumentAction.CycleActivityProfile) // FISH -> HIKE
        reducer.dispatch(InstrumentAction.ToggleRecording(true))

        reducer.dispatch(InstrumentAction.GnssFixReceived(GeoFix(-6.2000, 106.8166, 10.0, 3.0f, 1.2f, 0f, 1_000L)))
        reducer.dispatch(InstrumentAction.GnssFixReceived(GeoFix(-6.1999, 106.8166, 10.0, 3.0f, 1.2f, 0f, 3_000L)))
        reducer.dispatch(InstrumentAction.GnssFixReceived(GeoFix(-6.1998, 106.8166, 10.0, 3.0f, 1.2f, 0f, 5_000L)))
        assertEquals(3, reducer.state.trailCount)

        val backtrack = reducer.dispatch(InstrumentAction.CycleActiveTarget(forward = true)).state
        assertTrue(backtrack.reverseBacktrackActive)
        // Within 8m of breadcrumb[2], so backtrack advances back toward index 1 (~11m away)
        assertEquals(1, backtrack.backtrackIndex)

        // Stopping & starting new track clears old trail while preserving waypoints
        reducer.dispatch(InstrumentAction.MarkWaypointTap(5_500L))
        reducer.dispatch(InstrumentAction.ToggleRecording(false))
        val restarted = reducer.dispatch(InstrumentAction.ToggleRecording(true)).state
        assertEquals(0, restarted.trailCount)
        assertEquals(1, restarted.waypoints.size)
    }
}
