package com.trekkova.tk01.platform.sensor

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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

data class HeadingReading(
    val degrees: Double,
    val source: CompassSource,
)

/**
 * Multi-tier True-North hardware orientation adapter:
 * 1) TYPE_ROTATION_VECTOR
 * 2) TYPE_GEOMAGNETIC_ROTATION_VECTOR
 * 3) TYPE_ACCELEROMETER + TYPE_MAGNETIC_FIELD
 * 4) Automatic GPS-COG fallback (`speed >= 1.0 m/s` and `hasBearing`) when magnetometer absent.
 * Applies magnetic declination via [GeomagneticField] when a GNSS fix is known.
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

    private var started = false

    private enum class ActiveSensorMode { NONE, ROTATION_VECTOR, GEOMAGNETIC_ROTATION, ACCEL_MAG }

    private val activeMode: ActiveSensorMode = when {
        rotationVectorSensor != null && magneticSensor != null -> ActiveSensorMode.ROTATION_VECTOR
        geoRotationSensor != null -> ActiveSensorMode.GEOMAGNETIC_ROTATION
        accelSensor != null && magneticSensor != null -> ActiveSensorMode.ACCEL_MAG
        else -> ActiveSensorMode.NONE
    }

    val hasMagnetometer: Boolean
        get() = activeMode != ActiveSensorMode.NONE

    private val _headings = MutableSharedFlow<HeadingReading>(replay = 1, extraBufferCapacity = 32)
    val headings: SharedFlow<HeadingReading> = _headings.asSharedFlow()

    private val _needsCalibration = MutableStateFlow(false)
    val needsCalibration: StateFlow<Boolean> = _needsCalibration.asStateFlow()

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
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
                    if (!hasGravity) return
                    if (!SensorManager.getRotationMatrix(rotationMatrix, inclinationMatrix, latestGravity, latestGeomagnetic)) {
                        return
                    }
                    SensorManager.getOrientation(rotationMatrix, orientationAngles)
                    Math.toDegrees(orientationAngles[0].toDouble())
                }

                else -> return
            }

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

    fun start() {
        if (started || !hasMagnetometer) return
        started = when (activeMode) {
            ActiveSensorMode.ROTATION_VECTOR -> {
                sensorManager.registerListener(listener, rotationVectorSensor, SensorManager.SENSOR_DELAY_GAME)
            }

            ActiveSensorMode.GEOMAGNETIC_ROTATION -> {
                sensorManager.registerListener(listener, geoRotationSensor, SensorManager.SENSOR_DELAY_GAME)
            }

            ActiveSensorMode.ACCEL_MAG -> {
                val aOk = sensorManager.registerListener(listener, accelSensor, SensorManager.SENSOR_DELAY_GAME)
                val mOk = sensorManager.registerListener(listener, magneticSensor, SensorManager.SENSOR_DELAY_GAME)
                aOk && mOk
            }

            ActiveSensorMode.NONE -> false
        }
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
        fun resolveFallbackHeading(hasMagnetometer: Boolean, fix: GeoFix?): HeadingReading? {
            if (hasMagnetometer || fix == null) return null
            if (!fix.hasBearing || fix.speedMps < ActivityProfile.GPS_COG_MIN_SPEED_MPS) return null
            return HeadingReading(
                degrees = NavigationMath.normalizeDegrees(fix.bearingDeg.toDouble()),
                source = CompassSource.GPS_COG,
            )
        }
    }
}
