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
import kotlin.math.sqrt

data class HeadingReading(
    val degrees: Double,
    val source: CompassSource,
)

/**
 * Universal Android multi-tier orientation & ZVU motion adapter:
 * - Tier 1: `TYPE_ROTATION_VECTOR` (gyro+mag+accel 9-axis fusion) + True North declination
 * - Tier 2: `TYPE_GEOMAGNETIC_ROTATION_VECTOR` or `ACCEL + MAG` + True North declination
 * - Tier 3: `TYPE_GYROSCOPE` relative Z-axis yaw integration anchored to `GPS-COG` when moving
 * - Tier 4: Accelerometer-only / software-only devices (e.g. Samsung Galaxy A07): computes
 *   gravity-bias-invariant acceleration sample variance (`isDeviceStationary`) to drive ZVU
 *   zero-drift locking and fuses `GPS-COG` smoothly when walking.
 */
class OrientationSensorAdapter(
    context: Context,
) {
    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationVectorSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val geoRotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val magneticSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
    private val gyroSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val rotationMatrix = FloatArray(9)
    private val inclinationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val latestGravity = FloatArray(3)
    private val latestGeomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeomagnetic = false

    // Gravity-bias-invariant accelerometer variance window for ZVU stillness detection
    private var motionWindowStartMs: Long = 0L
    private var accelSum: Double = 0.0
    private var accelSqSum: Double = 0.0
    private var accelSampleCount: Int = 0

    // Tier 3 gyro integration state (when gyro exists without magnetometer)
    private var gyroHeadingDeg: Double? = null
    private var lastGyroTimestampNs: Long = 0L

    @Volatile
    private var magneticDeclinationDeg: Float = 0f

    @Volatile
    var isDeviceStationary: Boolean? = null
        private set

    private var lastEmitElapsedMs: Long = 0L
    private var started = false

    enum class ActiveSensorMode { NONE, ROTATION_VECTOR, GEOMAGNETIC_ROTATION, ACCEL_MAG, GYRO_COG }

    val activeMode: ActiveSensorMode = when {
        rotationVectorSensor != null && magneticSensor != null -> ActiveSensorMode.ROTATION_VECTOR
        geoRotationSensor != null -> ActiveSensorMode.GEOMAGNETIC_ROTATION
        accelSensor != null && magneticSensor != null -> ActiveSensorMode.ACCEL_MAG
        gyroSensor != null -> ActiveSensorMode.GYRO_COG
        else -> ActiveSensorMode.NONE
    }

    val hasMagnetometer: Boolean
        get() = activeMode == ActiveSensorMode.ROTATION_VECTOR ||
            activeMode == ActiveSensorMode.GEOMAGNETIC_ROTATION ||
            activeMode == ActiveSensorMode.ACCEL_MAG

    val hasAccelerometer: Boolean
        get() = accelSensor != null

    private val _headings = MutableSharedFlow<HeadingReading>(replay = 1, extraBufferCapacity = 16)
    val headings: SharedFlow<HeadingReading> = _headings.asSharedFlow()

    private val _needsCalibration = MutableStateFlow(false)
    val needsCalibration: StateFlow<Boolean> = _needsCalibration.asStateFlow()

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val nowMs = SystemClock.elapsedRealtime()

            if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
                updateVarianceMotionState(event.values, nowMs)
                System.arraycopy(event.values, 0, latestGravity, 0, 3)
                hasGravity = true
                if (activeMode != ActiveSensorMode.ACCEL_MAG) return
            }

            if (event.sensor.type == Sensor.TYPE_GYROSCOPE && activeMode == ActiveSensorMode.GYRO_COG) {
                handleGyroYaw(event, nowMs)
                return
            }

            if (nowMs - lastEmitElapsedMs < MIN_HEADING_EMIT_INTERVAL_MS) {
                if (event.sensor.type == Sensor.TYPE_MAGNETIC_FIELD) {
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
                    if (!hasGeomagnetic) return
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

    /**
     * Computes sample variance `Var(‖a‖) = E[m²] - E[m]²` over a 1.5s window.
     * Invariant to phone tilt angle and accelerometer factory gravity offset.
     */
    private fun updateVarianceMotionState(values: FloatArray, nowMs: Long) {
        val mag = sqrt(
            (values[0] * values[0] + values[1] * values[1] + values[2] * values[2]).toDouble(),
        )
        accelSum += mag
        accelSqSum += mag * mag
        accelSampleCount++

        if (motionWindowStartMs == 0L) {
            motionWindowStartMs = nowMs
            return
        }
        if (nowMs - motionWindowStartMs >= MOTION_WINDOW_MS && accelSampleCount >= 5) {
            val mean = accelSum / accelSampleCount
            val variance = (accelSqSum / accelSampleCount - mean * mean).coerceAtLeast(0.0)
            isDeviceStationary = variance < STATIONARY_VARIANCE_THRESHOLD
            accelSum = 0.0
            accelSqSum = 0.0
            accelSampleCount = 0
            motionWindowStartMs = nowMs
        }
    }

    private fun handleGyroYaw(event: SensorEvent, nowMs: Long) {
        val prevNs = lastGyroTimestampNs
        lastGyroTimestampNs = event.timestamp
        val baseDeg = gyroHeadingDeg ?: return
        if (prevNs == 0L || isDeviceStationary == true) return
        val dtSec = (event.timestamp - prevNs) / 1_000_000_000.0
        if (dtSec <= 0.0 || dtSec > 0.5) return
        // Z-axis positive is CCW; clockwise compass azimuth decreases with +omegaZ
        val updated = NavigationMath.normalizeDegrees(baseDeg - Math.toDegrees(event.values[2] * dtSec))
        gyroHeadingDeg = updated
        if (nowMs - lastEmitElapsedMs >= MIN_HEADING_EMIT_INTERVAL_MS) {
            lastEmitElapsedMs = nowMs
            _headings.tryEmit(HeadingReading(updated, CompassSource.GPS_COG))
        }
    }

    fun start() {
        if (started) return
        var registered = false
        when (activeMode) {
            ActiveSensorMode.ROTATION_VECTOR -> {
                registered = sensorManager.registerListener(listener, rotationVectorSensor, SensorManager.SENSOR_DELAY_UI)
                accelSensor?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
            }

            ActiveSensorMode.GEOMAGNETIC_ROTATION -> {
                registered = sensorManager.registerListener(listener, geoRotationSensor, SensorManager.SENSOR_DELAY_UI)
                accelSensor?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
            }

            ActiveSensorMode.ACCEL_MAG -> {
                val aOk = sensorManager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_UI)
                val mOk = sensorManager.registerListener(listener, magneticSensor, SensorManager.SENSOR_DELAY_UI)
                registered = aOk && mOk
            }

            ActiveSensorMode.GYRO_COG -> {
                registered = sensorManager.registerListener(listener, gyroSensor, SensorManager.SENSOR_DELAY_UI)
                accelSensor?.let { sensorManager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL) }
            }

            ActiveSensorMode.NONE -> {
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

    fun onGnssFixForFallback(fix: GeoFix) {
        if (hasMagnetometer) return
        resolveFallbackHeading(hasMagnetometer = false, fix = fix)?.let {
            gyroHeadingDeg = it.degrees
            _headings.tryEmit(it)
        }
    }

    companion object {
        private const val MIN_HEADING_EMIT_INTERVAL_MS = 33L
        private const val MOTION_WINDOW_MS = 1_500L
        private const val STATIONARY_VARIANCE_THRESHOLD = 0.035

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
