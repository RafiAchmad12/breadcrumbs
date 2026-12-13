package com.trekkova.tk01

import android.app.Application
import android.view.View
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
class InstrumentViewModel(
    application: Application,
) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = NavigationRepository.create(appContext)

    private val barometerAdapter = BarometerAdapter(appContext)
    private val gnssAdapter = GnssLocationAdapter(appContext) {
        barometerAdapter.latestRelativeAltitudeMeters
    }
    private val orientationAdapter = OrientationSensorAdapter(appContext)
    private val simulator = SimulatedRoutePlayer()
    private val feedbackEngine = TactileFeedbackEngine(appContext)
    private val reducer = InstrumentReducer()

    // Sequential persistence queue guarantees session creation precedes breadcrumb/waypoint writes.
    private val dbWriteQueue = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private var activeSessionId: Long? = null

    private val _uiState = MutableStateFlow(reducer.state)
    val uiState: StateFlow<InstrumentUiState> = _uiState.asStateFlow()

    private val _simSpeedMultiplier = MutableStateFlow(0)
    val simSpeedMultiplier: StateFlow<Int> = _simSpeedMultiplier.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            for (task in dbWriteQueue) {
                task()
            }
        }

        viewModelScope.launch {
            val restoreAction = kotlinx.coroutines.withContext(Dispatchers.IO) {
                activeSessionId = repository.getActiveSessionId()
                repository.loadRestoreAction()
            }
            dispatchInternal(restoreAction)
            if (activeSessionId != null) {
                dispatchInternal(InstrumentAction.ToggleRecording(true))
            }
        }

        orientationAdapter.start()
        barometerAdapter.start()

        if (gnssAdapter.hasLocationPermission()) {
            gnssAdapter.start(reducer.state.profile)
        }

        // Real GNSS fix stream (paused only when Simulator is toggled on)
        viewModelScope.launch {
            gnssAdapter.fixes.collect { fix ->
                if (_simSpeedMultiplier.value == 0) {
                    barometerAdapter.anchorToGnssAltitude(fix.altitudeMeters)
                    gnssAdapter.updatePollingProfile(reducer.state.profile, fix.speedMps)
                    dispatchInternal(InstrumentAction.GnssFixReceived(fix))
                    orientationAdapter.onGnssFixForFallback(fix)
                }
            }
        }

        // Live satellite-in-fix counter even before first 3D lock
        viewModelScope.launch {
            gnssAdapter.satellitesUsed.collect { count ->
                if (_simSpeedMultiplier.value == 0) {
                    dispatchInternal(InstrumentAction.SatellitesChanged(count))
                }
            }
        }

        // Hardware magnetometer / rotation vector stream
        viewModelScope.launch {
            orientationAdapter.headings.collect { reading ->
                if (_simSpeedMultiplier.value == 0) {
                    dispatchInternal(InstrumentAction.HeadingSampleReceived(reading.degrees, reading.source))
                }
            }
        }

        // Desk / indoor SimulatedRoutePlayer stream (0 = off, 1 = 1x, 5 = 5x via footer long-press)
        viewModelScope.launch {
            _simSpeedMultiplier.flatMapLatest { speed ->
                if (speed > 0) {
                    simulator.speedMultiplier = speed
                    simulator.streamRoute()
                } else {
                    flowOf()
                }
            }.collect { tick ->
                dispatchInternal(InstrumentAction.GnssFixReceived(tick.fix))
                dispatchInternal(
                    InstrumentAction.HeadingSampleReceived(
                        rawHeadingDeg = tick.headingDeg,
                        source = CompassSource.MAGNETOMETER,
                    ),
                )
            }
        }

        // 1 Hz stale-fix safety monitor (> 5s triggers LAST FIX warning pill)
        viewModelScope.launch {
            while (true) {
                delay(1_000L)
                dispatchInternal(InstrumentAction.TickClock(System.currentTimeMillis()))
            }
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
        if (next == 0 && gnssAdapter.hasLocationPermission()) {
            gnssAdapter.start(reducer.state.profile)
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

    override fun onCleared() {
        gnssAdapter.stop()
        orientationAdapter.stop()
        barometerAdapter.stop()
        feedbackEngine.release()
        dbWriteQueue.close()
        super.onCleared()
    }
}
