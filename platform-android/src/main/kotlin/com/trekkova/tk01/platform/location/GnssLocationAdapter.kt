package com.trekkova.tk01.platform.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.GeoFix
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class SatelliteStats(
    val usedInFix: Int = 0,
    val inView: Int = 0,
)

/**
 * Direct Android [LocationManager.GPS_PROVIDER] adapter with [GnssStatus.Callback] satellite counts,
 * last-known cold-start seeding, provider state monitoring, and hysteresis-debounced polling.
 * Zero Play Services / zero network providers.
 */
class GnssLocationAdapter(
    private val context: Context,
    private val barometerAltitudeProvider: () -> Double? = { null },
) {
    private val appContext = context.applicationContext
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _fixes = MutableSharedFlow<GeoFix>(replay = 1, extraBufferCapacity = 32)
    val fixes: SharedFlow<GeoFix> = _fixes.asSharedFlow()

    private val _satelliteStats = MutableStateFlow(SatelliteStats())
    val satelliteStats: StateFlow<SatelliteStats> = _satelliteStats.asStateFlow()

    private val _isGpsEnabled = MutableStateFlow(checkGpsEnabled())
    val isGpsEnabled: StateFlow<Boolean> = _isGpsEnabled.asStateFlow()

    private var isStarted = false
    private var activeProfile = ActivityProfile.FISH
    private var currentPollMs = ActivityProfile.FISH.movingPollMs
    private var receiverRegistered = false
    private var lastKnownSeeded = false
    private var stationarySinceMs: Long = 0L

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            val total = status.satelliteCount
            var used = 0
            for (i in 0 until total) {
                if (status.usedInFix(i)) used++
            }
            _satelliteStats.value = SatelliteStats(usedInFix = used, inView = total)
        }
    }

    private val providerReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val enabled = checkGpsEnabled()
            _isGpsEnabled.value = enabled
            if (enabled && isStarted && hasLocationPermission()) {
                requestUpdates(currentPollMs)
            }
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            _isGpsEnabled.value = true
            _fixes.tryEmit(location.toGeoFix())
        }

        override fun onProviderEnabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                _isGpsEnabled.value = true
                if (isStarted && hasLocationPermission()) requestUpdates(currentPollMs)
            }
        }

        override fun onProviderDisabled(provider: String) {
            if (provider == LocationManager.GPS_PROVIDER) {
                _isGpsEnabled.value = checkGpsEnabled()
            }
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun start(profile: ActivityProfile) {
        activeProfile = profile
        stationarySinceMs = 0L
        _isGpsEnabled.value = checkGpsEnabled()
        registerProviderReceiver()
        if (!hasLocationPermission()) return

        if (!lastKnownSeeded) {
            lastKnownSeeded = true
            runCatching { locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER) }
                .getOrNull()
                ?.let { _fixes.tryEmit(it.toGeoFix()) }
        }

        val initialPoll = minOf(profile.movingPollMs, FAST_ACQUISITION_POLL_MS)
        if (!isStarted || currentPollMs != initialPoll) {
            currentPollMs = initialPoll
            if (!isStarted) {
                registerGnssStatus()
                isStarted = true
            }
            requestUpdates(initialPoll)
        }
    }

    /**
     * Hysteresis-debounced polling switcher: keeps fast acquisition during cold lock or movement,
     * and only drops to idlePollMs after 15s of continuous accurate stationary fixes so the GNSS
     * tracking loop never thrashes when accuracy oscillates near the profile gate.
     */
    @SuppressLint("MissingPermission")
    fun updatePollingProfile(profile: ActivityProfile, fix: GeoFix, nowMs: Long = System.currentTimeMillis()) {
        activeProfile = profile
        if (!isStarted || !hasLocationPermission()) return

        val isAccurate = fix.accuracyMeters > 0f && fix.accuracyMeters <= profile.maxAccuracyMeters
        val isIdle = isAccurate && fix.speedMps < ActivityProfile.IDLE_SPEED_THRESHOLD_MPS

        if (!isIdle) {
            stationarySinceMs = 0L
            val movingInterval = minOf(profile.movingPollMs, FAST_ACQUISITION_POLL_MS)
            if (currentPollMs != movingInterval) {
                currentPollMs = movingInterval
                requestUpdates(movingInterval)
            }
            return
        }

        if (stationarySinceMs == 0L) {
            stationarySinceMs = nowMs
        } else if (nowMs - stationarySinceMs >= IDLE_HYSTERESIS_MS && currentPollMs != profile.idlePollMs) {
            currentPollMs = profile.idlePollMs
            requestUpdates(profile.idlePollMs)
        }
    }

    fun stop() {
        if (isStarted) {
            runCatching { locationManager.removeUpdates(locationListener) }
            runCatching { locationManager.unregisterGnssStatusCallback(gnssCallback) }
            isStarted = false
        }
        if (receiverRegistered) {
            runCatching { appContext.unregisterReceiver(providerReceiver) }
            receiverRegistered = false
        }
    }

    private fun checkGpsEnabled(): Boolean {
        return runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }
            .getOrDefault(false)
    }

    private fun registerProviderReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter(LocationManager.PROVIDERS_CHANGED_ACTION).apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                addAction(LocationManager.MODE_CHANGED_ACTION)
            }
        }
        ContextCompat.registerReceiver(
            appContext,
            providerReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        receiverRegistered = true
    }

    @SuppressLint("MissingPermission")
    private fun registerGnssStatus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            locationManager.registerGnssStatusCallback(ContextCompat.getMainExecutor(appContext), gnssCallback)
        } else {
            @Suppress("DEPRECATION")
            locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates(intervalMs: Long) {
        if (!checkGpsEnabled()) return
        runCatching { locationManager.removeUpdates(locationListener) }
        locationManager.requestLocationUpdates(
            LocationManager.GPS_PROVIDER,
            intervalMs,
            0f,
            locationListener,
            Looper.getMainLooper(),
        )
    }

    private fun Location.toGeoFix(): GeoFix {
        val baroAlt = barometerAltitudeProvider()
        val stats = _satelliteStats.value
        val vAcc = if (hasVerticalAccuracy()) verticalAccuracyMeters else 0f
        val bAcc = if (hasBearingAccuracy()) bearingAccuracyDegrees else 0f
        return GeoFix(
            latitude = latitude,
            longitude = longitude,
            altitudeMeters = baroAlt ?: altitude,
            accuracyMeters = if (hasAccuracy()) accuracy else 999f,
            speedMps = if (hasSpeed()) speed else 0f,
            bearingDeg = if (hasBearing()) bearing else 0f,
            timestampEpochMs = time.takeIf { it > 0L } ?: System.currentTimeMillis(),
            satellitesUsed = stats.usedInFix,
            satellitesInView = stats.inView,
            hasBearing = hasBearing(),
            bearingAccuracyDeg = bAcc,
            verticalAccuracyMeters = vAcc,
            hasBarometerAltitude = baroAlt != null,
        )
    }

    companion object {
        private const val FAST_ACQUISITION_POLL_MS = 2_000L
        private const val IDLE_HYSTERESIS_MS = 15_000L
    }
}
