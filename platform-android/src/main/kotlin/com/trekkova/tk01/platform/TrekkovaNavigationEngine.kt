package com.trekkova.tk01.platform

import android.content.Context
import android.view.View
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.core.model.RangeScale
import com.trekkova.tk01.core.reducer.InstrumentAction
import com.trekkova.tk01.core.reducer.InstrumentEvent
import com.trekkova.tk01.core.reducer.InstrumentReducer
import com.trekkova.tk01.platform.debug.SimulatedRoutePlayer
import com.trekkova.tk01.platform.feedback.TactileFeedbackEngine
import com.trekkova.tk01.platform.location.GnssLocationAdapter
import com.trekkova.tk01.platform.location.TrackingForegroundService
import com.trekkova.tk01.platform.sensor.BarometerAdapter
import com.trekkova.tk01.platform.sensor.OrientationSensorAdapter
import com.trekkova.tk01.platform.storage.NavigationRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Application-scoped navigation engine shared by UI and [TrackingForegroundService].
 * Keeps GNSS, barometer, orientation, and atomic Room WAL persistence active in pocket even if
 * the Activity is backgrounded or destroyed while recording.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrekkovaNavigationEngine private constructor(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val repository = NavigationRepository.create(appContext)
    private val barometerAdapter = BarometerAdapter(appContext)
    private val gnssAdapter = GnssLocationAdapter(appContext) {
        barometerAdapter.latestRelativeAltitudeMeters
    }
    private val orientationAdapter = OrientationSensorAdapter(appContext)
    private val simulator = SimulatedRoutePlayer()
    private val feedbackEngine = TactileFeedbackEngine(appContext)
    private val reducer = InstrumentReducer()

    private val dbWriteQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var activeSessionId: Long? = null

    private val _uiState = MutableStateFlow(reducer.state)
    val uiState: StateFlow<InstrumentUiState> = _uiState.asStateFlow()

    private val _simSpeedMultiplier = MutableStateFlow(0)
    val simSpeedMultiplier: StateFlow<Int> = _simSpeedMultiplier.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) {
            for (task in dbWriteQueue) {
                task()
            }
        }

        // Report real hardware compass capability immediately (MAGNETOMETER vs GPS_COG)
        dispatchInternal(
            InstrumentAction.CompassHardwareChanged(
                source = if (orientationAdapter.hasMagnetometer) {
                    CompassSource.MAGNETOMETER
                } else {
                    CompassSource.GPS_COG
                },
                needsCalibration = false,
            ),
        )
        dispatchInternal(InstrumentAction.LocationProviderStateChanged(gnssAdapter.isGpsEnabled.value))

        // Hydrate atomic Room WAL state across process restarts
        scope.launch {
            val (restoreAction, restoredSessionId) = withContext(Dispatchers.IO) {
                val sid = repository.getActiveSessionId()
                repository.loadRestoreAction() to sid
            }
            activeSessionId = restoredSessionId
            dispatchInternal(restoreAction)
            if (restoredSessionId != null) {
                dispatchInternal(InstrumentAction.ToggleRecording(true))
            }
        }

        orientationAdapter.start()
        barometerAdapter.start()
        if (gnssAdapter.hasLocationPermission()) {
            gnssAdapter.start(reducer.state.profile)
        }

        scope.launch {
            gnssAdapter.isGpsEnabled.collect { enabled ->
                if (_simSpeedMultiplier.value == 0) {
                    dispatchInternal(InstrumentAction.LocationProviderStateChanged(enabled))
                }
            }
        }

        scope.launch {
            gnssAdapter.satelliteStats.collect { stats ->
                if (_simSpeedMultiplier.value == 0) {
                    dispatchInternal(InstrumentAction.SatellitesChanged(stats.usedInFix, stats.inView))
                }
            }
        }

        scope.launch {
            gnssAdapter.fixes.collect { fix ->
                if (_simSpeedMultiplier.value == 0) {
                    barometerAdapter.anchorToGnssAltitude(fix.altitudeMeters)
                    orientationAdapter.updateDeclinationFromFix(fix)
                    gnssAdapter.updatePollingProfile(reducer.state.profile, fix)
                    dispatchInternal(InstrumentAction.GnssFixReceived(fix, System.currentTimeMillis()))
                    orientationAdapter.onGnssFixForFallback(fix)
                }
            }
        }

        scope.launch {
            orientationAdapter.headings.collect { reading ->
                if (_simSpeedMultiplier.value == 0) {
                    dispatchInternal(InstrumentAction.HeadingSampleReceived(reading.degrees, reading.source))
                }
            }
        }

        scope.launch {
            orientationAdapter.needsCalibration.collect { needsCal ->
                if (_simSpeedMultiplier.value == 0 && orientationAdapter.hasMagnetometer) {
                    dispatchInternal(
                        InstrumentAction.CompassHardwareChanged(
                            source = CompassSource.MAGNETOMETER,
                            needsCalibration = needsCal,
                        ),
                    )
                }
            }
        }

        scope.launch {
            _simSpeedMultiplier.flatMapLatest { speed ->
                if (speed > 0) {
                    simulator.speedMultiplier = speed
                    simulator.streamRoute()
                } else {
                    flowOf()
                }
            }.collect { tick ->
                dispatchInternal(InstrumentAction.LocationProviderStateChanged(true))
                dispatchInternal(InstrumentAction.GnssFixReceived(tick.fix, System.currentTimeMillis()))
                dispatchInternal(
                    InstrumentAction.HeadingSampleReceived(
                        rawHeadingDeg = tick.headingDeg,
                        source = CompassSource.GPS_COG,
                    ),
                )
            }
        }

        // 1 Hz stale-fix safety clock (> 5s triggers LAST FIX: XXs AGO + uncertainty circle)
        scope.launch {
            while (true) {
                delay(1_000L)
                dispatchInternal(InstrumentAction.TickClock(System.currentTimeMillis()))
            }
        }
    }

    fun ensureHardwareStreamsStarted() {
        orientationAdapter.start()
        barometerAdapter.start()
        if (_simSpeedMultiplier.value == 0 && gnssAdapter.hasLocationPermission()) {
            gnssAdapter.start(reducer.state.profile)
        }
    }

    fun onLocationPermissionsResult(granted: Boolean) {
        if (granted) {
            gnssAdapter.start(reducer.state.profile)
        }
    }

    fun onBacklightTap(view: View) {
        feedbackEngine.onBacklightTap(view)
        dispatchInternal(InstrumentAction.CycleBacklight)
    }

    fun onMarkTap(view: View) {
        feedbackEngine.onMarkWaypoint(view)
        dispatchInternal(InstrumentAction.MarkWaypointTap(System.currentTimeMillis()))
    }

    fun onMarkLongPress() {
        feedbackEngine.onMarkCycleStamp()
        dispatchInternal(InstrumentAction.MarkWaypointLongPress)
    }

    fun onZoomStep(zoomIn: Boolean, view: View) {
        feedbackEngine.onControlClick(view)
        dispatchInternal(if (zoomIn) InstrumentAction.ZoomIn else InstrumentAction.ZoomOut)
    }

    fun onCycleTarget(forward: Boolean) {
        feedbackEngine.onMarkCycleStamp()
        dispatchInternal(InstrumentAction.CycleActiveTarget(forward))
    }

    fun onViewModeTap(view: View) {
        feedbackEngine.onControlClick(view)
        dispatchInternal(InstrumentAction.CycleViewMode)
    }

    fun onViewModeLongPress() {
        feedbackEngine.onMarkCycleStamp()
        dispatchInternal(InstrumentAction.CycleActivityProfile)
        if (_simSpeedMultiplier.value == 0 && gnssAdapter.hasLocationPermission()) {
            gnssAdapter.start(reducer.state.profile)
        }
    }

    fun onToggleRecording(recording: Boolean) {
        feedbackEngine.onRecordLatch()
        dispatchInternal(InstrumentAction.ToggleRecording(recording))
    }

    fun onRangeWheelStep(zoomIn: Boolean) {
        feedbackEngine.onWheelNotch()
        dispatchInternal(if (zoomIn) InstrumentAction.ZoomIn else InstrumentAction.ZoomOut)
    }

    fun onSelectRangeScale(scale: RangeScale) {
        if (scale != reducer.state.rangeScale) {
            feedbackEngine.onWheelNotch()
            dispatchInternal(InstrumentAction.SetRangeScale(scale))
        }
    }

    fun onCycleSimulatorMode() {
        feedbackEngine.onRecordLatch()
        val next = when (_simSpeedMultiplier.value) {
            0 -> 1
            1 -> 5
            else -> 0
        }
        _simSpeedMultiplier.value = next
        if (next == 0) {
            dispatchInternal(
                InstrumentAction.CompassHardwareChanged(
                    source = if (orientationAdapter.hasMagnetometer) {
                        CompassSource.MAGNETOMETER
                    } else {
                        CompassSource.GPS_COG
                    },
                    needsCalibration = orientationAdapter.needsCalibration.value,
                ),
            )
            dispatchInternal(InstrumentAction.LocationProviderStateChanged(gnssAdapter.isGpsEnabled.value))
            if (gnssAdapter.hasLocationPermission()) {
                gnssAdapter.start(reducer.state.profile)
            }
        }
    }

    private fun dispatchInternal(action: InstrumentAction) {
        val result = reducer.dispatch(action)
        _uiState.value = result.state

        for (event in result.events) {
            when (event) {
                is InstrumentEvent.RecordingStateChanged -> {
                    val profile = result.state.profile
                    if (event.isRecording) {
                        dbWriteQueue.trySend {
                            activeSessionId = repository.ensureActiveSession(profile)
                        }
                        if (_simSpeedMultiplier.value == 0 && gnssAdapter.hasLocationPermission()) {
                            TrackingForegroundService.start(appContext, profile.name)
                        }
                    } else {
                        dbWriteQueue.trySend {
                            repository.closeActiveSession()
                            activeSessionId = null
                        }
                        TrackingForegroundService.stop(appContext)
                    }
                }

                is InstrumentEvent.WaypointCreated -> {
                    val profile = result.state.profile
                    dbWriteQueue.trySend {
                        val sid = activeSessionId ?: repository.ensureActiveSession(profile).also {
                            activeSessionId = it
                        }
                        repository.saveWaypoint(event.waypoint, sid)
                    }
                }

                is InstrumentEvent.BreadcrumbAppended -> {
                    val profile = result.state.profile
                    dbWriteQueue.trySend {
                        val sid = activeSessionId ?: repository.ensureActiveSession(profile).also {
                            activeSessionId = it
                        }
                        repository.appendBreadcrumb(
                            sessionId = sid,
                            breadcrumb = event.breadcrumb,
                            totalDistanceMeters = event.totalDistanceMeters,
                            totalAscentMeters = event.totalAscentMeters,
                            totalDescentMeters = event.totalDescentMeters,
                        )
                    }
                }

                is InstrumentEvent.ArrivalReached -> {
                    feedbackEngine.onArrival()
                }
            }
        }
    }

    companion object {
        @Volatile
        private var instance: TrekkovaNavigationEngine? = null

        fun getInstance(context: Context): TrekkovaNavigationEngine {
            return instance ?: synchronized(this) {
                instance ?: TrekkovaNavigationEngine(context).also { instance = it }
            }
        }
    }
}
