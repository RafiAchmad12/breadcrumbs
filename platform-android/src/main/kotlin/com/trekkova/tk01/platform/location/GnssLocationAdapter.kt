package com.trekkova.tk01.platform.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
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

/**
 * Direct Android [LocationManager.GPS_PROVIDER] adapter with [GnssStatus.Callback] satellite count
 * and adaptive profile-based polling. Zero Play Services / zero network providers.
 */
class GnssLocationAdapter(
    private val context: Context,
    private val barometerAltitudeProvider: () -> Double? = { null },
) {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _fixes = MutableSharedFlow<GeoFix>(replay = 1, extraBufferCapacity = 16)
    val fixes: SharedFlow<GeoFix> = _fixes.asSharedFlow()

    private val _satellitesUsed = MutableStateFlow(0)
    val satellitesUsed: StateFlow<Int> = _satellitesUsed.asStateFlow()

    private var isStarted = false
    private var currentPollMs = ActivityProfile.FISH.movingPollMs

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) {
                if (status.usedInFix(i)) used++
            }
            _satellitesUsed.value = used
        }
    }

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            val baroAlt = barometerAltitudeProvider()
            val fix = GeoFix(
                latitude = location.latitude,
                longitude = location.longitude,
                altitudeMeters = baroAlt ?: location.altitude,
                accuracyMeters = if (location.hasAccuracy()) location.accuracy else 999f,
                speedMps = if (location.hasSpeed()) location.speed else 0f,
                bearingDeg = if (location.hasBearing()) location.bearing else 0f,
                timestampEpochMs = location.time.takeIf { it > 0L } ?: System.currentTimeMillis(),
                satellitesUsed = _satellitesUsed.value,
                hasBarometerAltitude = baroAlt != null,
            )
            _fixes.tryEmit(fix)
        }

        @Deprecated("Deprecated in API 29")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
    }

    fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        return fine == PackageManager.PERMISSION_GRANTED || coarse == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun start(profile: ActivityProfile) {
        if (!hasLocationPermission()) return
        currentPollMs = profile.movingPollMs
        if (!isStarted) {
            registerGnssStatus()
            isStarted = true
        }
        requestUpdates(currentPollMs)
    }

    @SuppressLint("MissingPermission")
    fun updatePollingProfile(profile: ActivityProfile, currentSpeedMps: Float) {
        if (!isStarted || !hasLocationPermission()) return
        val desiredPoll = if (currentSpeedMps < ActivityProfile.IDLE_SPEED_THRESHOLD_MPS) {
            profile.idlePollMs
        } else {
            profile.movingPollMs
        }
        if (desiredPoll != currentPollMs) {
            currentPollMs = desiredPoll
            requestUpdates(desiredPoll)
        }
    }

    fun stop() {
        if (!isStarted) return
        locationManager.removeUpdates(locationListener)
        locationManager.unregisterGnssStatusCallback(gnssCallback)
        isStarted = false
    }

    @SuppressLint("MissingPermission")
    private fun registerGnssStatus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            locationManager.registerGnssStatusCallback(ContextCompat.getMainExecutor(context), gnssCallback)
        } else {
            @Suppress("DEPRECATION")
            locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestUpdates(intervalMs: Long) {
        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) return
        locationManager.removeUpdates(locationListener)
        locationManager.requestLocationUpdates(
            LocationManager.GPS_PROVIDER,
            intervalMs,
            0f,
            locationListener,
            Looper.getMainLooper(),
        )
    }
}
