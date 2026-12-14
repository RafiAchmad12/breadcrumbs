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
import com.trekkova.tk01.platform.debug.Tk01TelemetryLog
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
import java.util.Locale

/**
 * Application-scoped navigation engine shared by UI and [TrackingForegroundService].
 * Keeps GNSS, barometer, orientation, local telemetry diagnostics, and atomic Room WAL
 * persistence active in pocket even if the Activity is backgrounded or destroyed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class TrekkovaNavigationEngine private constructor(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val telemetryLog = Tk01TelemetryLog(appContext)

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
        telemetryLog.sensor(
            "INIT mode=${orientationAdapter.activeMode} hasMag=${orientationAdapter.hasMagnetometer} " +
                "hasAccel=${orientationAdapter.hasAccelerometer} hasBaro=${barometerAdapter.isAvailable}",
        )

        scope.launch(Dispatchers.IO) {
            for (task in dbWriteQueue) {
                task()
            }
        }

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

        scope.launch {
            val (restoreAction, restoredSessionId) = withContext(Dispatchers.IO) {
                val sid = repository.getActiveSessionId()
                repository.loadRestoreAction() to sid
            }
            activeSessionId = restoredSessionId
            dispatchInternal(restoreAction)
            telemetryLog.nav(
                "RESTORE sid=$restoredSessionId wps=${restoreAction.waypoints.size} " +
                    "crumbs=${restoreAction.breadcrumbs.size}",
            )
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
                    telemetryLog.gnss("PROVIDER gpsEnabled=$enabled")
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
                    val now = System.currentTimeMillis()
                    barometerAdapter.anchorToGnssAltitude(fix.altitudeMeters)
                    orientationAdapter.updateDeclinationFromFix(fix)
                    gnssAdapter.updatePollingProfile(reducer.state.profile, fix, now)
                    val motionStill = orientationAdapter.isDeviceStationary
                    telemetryLog.gnss(
                        String.format(
                            Locale.US,
                            "RAW lat=%.6f lon=%.6f hAcc=%.1fm vAcc=%.1fm alt=%.1fm spd=%.2f brg=%.1f(has=%b) sats=%d/%d still=%s",
                            fix.latitude,
                            fix.longitude,
                            fix.accuracyMeters,
                            fix.verticalAccuracyMeters,
                            fix.altitudeMeters,
                            fix.speedMps,
                            fix.bearingDeg,
                            fix.hasBearing,
                            fix.satellitesUsed,
                            fix.satellitesInView,
                            motionStill.toString(),
                        ),
                    )
                    dispatchInternal(
                        InstrumentAction.GnssFixReceived(
                            fix = fix,
                            nowEpochMs = now,
                            deviceMotionStationary = motionStill,
                        ),
                    )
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
                dispatchInternal(
                    InstrumentAction.GnssFixReceived(
                        fix = tick.fix,
                        nowEpochMs = System.currentTimeMillis(),
                        deviceMotionStationary = tick.fix.speedMps < 0.3f,
                    ),
                )
                dispatchInternal(
                    InstrumentAction.HeadingSampleReceived(
                        rawHeadingDeg = tick.headingDeg,
                        source = CompassSource.GPS_COG,
                    ),
                )
            }
        }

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
        telemetryLog.gnss("PERM locationGranted=$granted")
        if (granted) {
            gnssAdapter.start(reducer.state.profile)
        }
    }

    fun onPressDown(view: View) {
        feedbackEngine.onPressDown(view)
    }

    fun onBacklightTap(view: View) {
        feedbackEngine.onBacklightTap(view)
        dispatchInternal(InstrumentAction.CycleBacklight)
        telemetryLog.haptic("BACKLIGHT -> ${reducer.state.backlightMode}")
    }

    fun onMarkTap(view: View) {
        feedbackEngine.onMarkWaypoint(view)
        dispatchInternal(InstrumentAction.MarkWaypointTap(System.currentTimeMillis()))
        telemetryLog.haptic("MARK tap stamp=${reducer.state.activeStampType} wps=${reducer.state.waypoints.size}")
    }

    fun onMarkLongPress() {
        feedbackEngine.onMarkCycleStamp()
        dispatchInternal(InstrumentAction.MarkWaypointLongPress)
        telemetryLog.haptic("STAMP -> ${reducer.state.activeStampType}")
    }

    fun onZoomStep(zoomIn: Boolean, view: View) {
        feedbackEngine.onControlClick(view)
        dispatchInternal(if (zoomIn) InstrumentAction.ZoomIn else InstrumentAction.ZoomOut)
        telemetryLog.haptic("ZOOM -> ${reducer.state.rangeScale.label}")
    }

    fun onCycleTarget(forward: Boolean) {
        feedbackEngine.onMarkCycleStamp()
        dispatchInternal(InstrumentAction.CycleActiveTarget(forward))
        telemetryLog.haptic("TARGET -> ${reducer.state.activeTarget?.label ?: "BACKTRACK"}")
    }

    fun onViewModeTap(view: View) {
        feedbackEngine.onControlClick(view)
        dispatchInternal(InstrumentAction.CycleViewMode)
        telemetryLog.haptic("VIEW -> ${reducer.state.viewMode}")
    }

    fun onViewModeLongPress() {
        feedbackEngine.onMarkCycleStamp()
        dispatchInternal(InstrumentAction.CycleActivityProfile)
        if (_simSpeedMultiplier.value == 0 && gnssAdapter.hasLocationPermission()) {
            gnssAdapter.start(reducer.state.profile)
        }
        telemetryLog.haptic("PROFILE -> ${reducer.state.profile}")
    }

    fun onToggleRecording(recording: Boolean) {
        feedbackEngine.onRecordLatch()
        dispatchInternal(InstrumentAction.ToggleRecording(recording))
        telemetryLog.haptic("REC -> $recording")
    }

    fun onRangeWheelStep(zoomIn: Boolean) {
        val before = reducer.state.rangeScale
        dispatchInternal(if (zoomIn) InstrumentAction.ZoomIn else InstrumentAction.ZoomOut)
        if (reducer.state.rangeScale != before) {
            feedbackEngine.onWheelNotch()
            telemetryLog.haptic("WHEEL -> ${reducer.state.rangeScale.label}")
        }
    }

    fun onSelectRangeScale(scale: RangeScale) {
        if (scale != reducer.state.rangeScale) {
            feedbackEngine.onWheelNotch()
            dispatchInternal(InstrumentAction.SetRangeScale(scale))
            telemetryLog.haptic("WHEEL_SNAP -> ${scale.label}")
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
        telemetryLog.nav("SIM_MODE speed=${next}x")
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
                is InstrumentEvent.FixProcessed -> {
                    telemetryLog.nav(
                        String.format(
                            Locale.US,
                            "FIX hAcc=%.1f jump=%.2fm spike=%b stillLock=%b degraded=%b trailAdd=%b totalDist=%.1fm",
                            event.rawAccuracyMeters,
                            event.jumpMeters,
                            event.rejectedSpike,
                            event.stationaryLocked,
                            event.isDegraded,
                            event.trailAppended,
                            result.state.totalDistanceMeters,
                        ),
                    )
                }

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
                    telemetryLog.nav("WP_SAVED label=${event.waypoint.label} home=${event.waypoint.isHomeAnchor}")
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
                    telemetryLog.nav("ARRIVAL target=${event.target.label} dist=${event.distanceMeters}m")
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
