package com.trekkova.tk01.platform.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.GeoFix
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

data class HeadingReading(
    val degrees: Double,
    val source: CompassSource,
)

/**
 * Hardware orientation adapter using [Sensor.TYPE_ROTATION_VECTOR] with automatic fallback to
 * GNSS course-over-ground ([CompassSource.GPS_COG]) when magnetometer hardware is absent.
 */
class OrientationSensorAdapter(
    context: Context,
) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val magneticSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private var started = false

    val hasMagnetometer: Boolean
        get() = rotationSensor != null && magneticSensor != null

    private val _headings = MutableSharedFlow<HeadingReading>(replay = 1, extraBufferCapacity = 32)
    val headings: SharedFlow<HeadingReading> = _headings.asSharedFlow()

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
            SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
            SensorManager.getOrientation(rotationMatrix, orientationAngles)
            val azimuthDeg = NavigationMath.normalizeDegrees(Math.toDegrees(orientationAngles[0].toDouble()))
            _headings.tryEmit(HeadingReading(azimuthDeg, CompassSource.MAGNETOMETER))
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start() {
        if (started || !hasMagnetometer) return
        val sensor = rotationSensor ?: return
        started = sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!started) return
        sensorManager.unregisterListener(listener)
        started = false
    }

    /** Emits GPS-COG heading fallback when hardware magnetometer/rotation vector is unavailable. */
    fun onGnssFixForFallback(fix: GeoFix) {
        if (hasMagnetometer) return
        resolveFallbackHeading(hasMagnetometer = false, fix = fix)?.let { _headings.tryEmit(it) }
    }

    companion object {
        fun resolveFallbackHeading(hasMagnetometer: Boolean, fix: GeoFix?): HeadingReading? {
            if (hasMagnetometer || fix == null) return null
            if (fix.speedMps < ActivityProfile.GPS_COG_MIN_SPEED_MPS) return null
            return HeadingReading(
                degrees = NavigationMath.normalizeDegrees(fix.bearingDeg.toDouble()),
                source = CompassSource.GPS_COG,
            )
        }
    }
}
