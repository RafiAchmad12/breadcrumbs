package com.trekkova.tk01.platform.sensor

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.GeoFix
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.sqrt

data class HeadingReading(
    val degrees: Double,
    val source: CompassSource,
)

/**
 * Multi-tier True-North hardware orientation adapter with accelerometer motion/stillness detector:
 * - Magnetometer devices: TYPE_ROTATION_VECTOR -> TYPE_GEOMAGNETIC_ROTATION_VECTOR -> ACCEL+MAG,
 *   corrected for True North via [GeomagneticField] and throttled to ~60Hz.
 * - Software-only / magnetometer-less devices (e.g. Samsung Galaxy A07): monitors accelerometer
 *   variance (`isDeviceStationary`) to eliminate stationary GPS drift and drives `GPS-COG`
 *   heading smoothly when moving.
 */
class OrientationSensorAdapter(
    context: Context,
) {
    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVectorSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val geoRotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magneticSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val rotationMatrix = FloatArray(9)
    private val inclinationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val latestGravity = FloatArray(3)
    private val latestGeomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeomagnetic = false

    @Volatile
    private var magneticDeclinationDeg: Float = 0f

    @Volatile
    var isDeviceStationary: Boolean? = null
        private set

    private var motionWindowStartMs: Long = 0L
    private var maxAccelDevInWindow: Float = 0f
    private var lastEmitElapsedMs: Long = 0L
    private var started = false

    enum class ActiveSensorMode { NONE, ROTATION_VECTOR, GEOMAGNETIC_ROTATION, ACCEL_MAG }

    val activeMode: ActiveSensorMode = when {
        rotationVectorSensor != null && magneticSensor != null -> ActiveSensorMode.ROTATION_VECTOR
        geoRotationSensor != null -> ActiveSensorMode.GEOMAGNETIC_ROTATION
        accelSensor != null && magneticSensor != null -> ActiveSensorMode.ACCEL_MAG
        else -> ActiveSensorMode.NONE
    }

    val hasMagnetometer: Boolean
        get() = activeMode != ActiveSensorMode.NONE

    val hasAccelerometer: Boolean
        get() = accelSensor != null

    private val _headings = MutableSharedFlow<HeadingReading>(replay = 1, extraBufferCapacity = 32)
    val headings: SharedFlow<HeadingReading> = _headings.asSharedFlow()

    private val _needsCalibration = MutableStateFlow(false)
    val needsCalibration: StateFlow<Boolean> = _needsCalibration.asStateFlow()

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val nowMs = SystemClock.elapsedRealtime()

            if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                updateMotionState(event.values, nowMs)
            }

            if (nowMs - lastEmitElapsedMs < MIN_HEADING_EMIT_INTERVAL_MS) {
                if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                    System.arraycopy(event.values, 0, latestGravity, 0, 3)
                    hasGravity = true
                } else if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
                    System.arraycopy(event.values, 0, latestGeomagnetic, 0, 3)
                    hasGeomagnetic = true
                }
                return
            }

            val magneticAzimuthDeg = when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR,
                Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR,
                -> {
                    SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    SensorManager.getOrientation(rotationMatrix, orientationAngles)
                    Math.toDegrees(orientationAngles[0].toDouble())
                }

                Sensor.TYPE_ACCELEROMETER -> {
                    System.arraycopy(event.values, 0, latestGravity, 0, 3)
                    hasGravity = true
                    if (!hasGeomagnetic || activeMode != ActiveSensorMode.ACCEL_MAG) return
                    if (!SensorManager.getRotationMatrix(rotationMatrix, inclinationMatrix, latestGravity, latestGeomagnetic)) {
                        return
                    }
                    SensorManager.getOrientation(rotationMatrix, orientationAngles)
                    Math.toDegrees(orientationAngles[0].toDouble())
                }

                Sensor.TYPE_MAGNETIC_FIELD -> {
                    System.arraycopy(event.values, 0, latestGeomagnetic, 0, 3)
                    hasGeomagnetic = true
                    if (!hasGravity || activeMode != ActiveSensorMode.ACCEL_MAG) return
                    if (!SensorManager.getRotationMatrix(rotationMatrix, inclinationMatrix, latestGravity, latestGeomagnetic)) {
                        return
                    }
                    SensorManager.getOrientation(rotationMatrix, orientationAngles)
                    Math.toDegrees(orientationAngles[0].toDouble())
                }

                else -> return
            }

            lastEmitElapsedMs = nowMs
            val trueNorthDeg = NavigationMath.normalizeDegrees(magneticAzimuthDeg + magneticDeclinationDeg)
            _headings.tryEmit(HeadingReading(trueNorthDeg, CompassSource.MAGNETOMETER))
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD ||
                sensor?.type == Sensor.TYPE_ROTATION_VECTOR ||
                sensor?.type == Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR
            ) {
                _needsCalibration.value = accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE
            }
        }
    }

    private fun updateMotionState(values: FloatArray, nowMs: Long) {
        val mag = sqrt(values[0] * values[0] + values[1] * values[1] + values[2] * values[2])
        val dev = abs(mag - SensorManager.GRAVITY_EARTH)
        if (dev > maxAccelDevInWindow) {
            maxAccelDevInWindow = dev
        }
        if (motionWindowStartMs == 0L) {
            motionWindowStartMs = nowMs
            return
        }
        if (nowMs - motionWindowStartMs >= MOTION_WINDOW_MS) {
            isDeviceStationary = maxAccelDevInWindow < STATIONARY_ACCEL_DEV_THRESHOLD
            maxAccelDevInWindow = 0f
            motionWindowStartMs = nowMs
        }
    }

    fun start() {
        if (started) return
        var registered = false
        when (activeMode) {
            ActiveSensorMode.ROTATION_VECTOR -> {
                registered = sensorManager.registerListener(listener, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI)
                accelSensor?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
            }

            ActiveSensorMode.GEOMAGNETIC_ROTATION -> {
                registered = sensorManager.registerListener(listener, geoRotationSensor, SensorManager.SENSOR_DELAY_UI)
                accelSensor?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_UI) }
            }

            ActiveSensorMode.ACCEL_MAG -> {
                val aOk = sensorManager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_UI)
                val mOk = sensorManager.registerListener(listener, magneticSensor, SensorManager.SENSOR_DELAY_UI)
                registered = aOk && mOk
            }

            ActiveSensorMode.NONE -> {
                // On magnetometer-less devices (e.g. Galaxy A07), keep accelerometer motion monitor active
                accelSensor?.let {
                    registered = sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL)
                }
            }
        }
        started = registered
    }

    fun stop() {
        if (!started) return
        sensorManager.unregisterListener(listener)
        started = false
    }

    /** Updates local magnetic declination so hardware compass aligns with True North GPS bearings. */
    fun updateDeclinationFromFix(fix: GeoFix) {
        if (!hasMagnetometer) return
        val field = GeomagneticField(
            fix.latitude.toFloat(),
            fix.longitude.toFloat(),
            fix.altitudeMeters.toFloat(),
            fix.timestampEpochMs,
        )
        magneticDeclinationDeg = field.declination
    }

    /** Emits GPS-COG heading fallback when hardware magnetometer is absent. */
    fun onGnssFixForFallback(fix: GeoFix) {
        if (hasMagnetometer) return
        resolveFallbackHeading(hasMagnetometer = false, fix = fix)?.let { _headings.tryEmit(it) }
    }

    companion object {
        private const val MIN_HEADING_EMIT_INTERVAL_MS = 16L
        private const val MOTION_WINDOW_MS = 1_500L
        private const val STATIONARY_ACCEL_DEV_THRESHOLD = 0.42f

        fun resolveFallbackHeading(hasMagnetometer: Boolean, fix: GeoFix?): HeadingReading? {
            if (hasMagnetometer || fix == null) return null
            if (!fix.hasBearing || fix.speedMps < ActivityProfile.GPS_COG_MIN_SPEED_MPS) return null
            if (fix.bearingAccuracyDeg > 45f && fix.bearingAccuracyDeg > 0f) return null
            return HeadingReading(
                degrees = NavigationMath.normalizeDegrees(fix.bearingDeg.toDouble()),
                source = CompassSource.GPS_COG,
            )
        }
    }
}
