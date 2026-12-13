package com.trekkova.tk01.platform.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.pow

/**
 * Optional [Sensor.TYPE_PRESSURE] relative altitude fusion provider.
 * Anchors to the first valid GNSS altitude so ElevationTracker can use its tighter 1.5m deadband.
 */
class BarometerAdapter(
    context: Context,
) {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val pressureSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)

    private var started = false
    private var baseBaroAltitudeMeters: Double? = null
    private var baseGnssAltitudeMeters: Double? = null

    @Volatile
    var latestRelativeAltitudeMeters: Double? = null
        private set

    val isAvailable: Boolean
        get() = pressureSensor != null

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_PRESSURE) return
            val rawBaroAlt = pressureHpaToAltitudeMeters(event.values[0])
            val anchorBaro = baseBaroAltitudeMeters ?: rawBaroAlt.also { baseBaroAltitudeMeters = it }
            val anchorGnss = baseGnssAltitudeMeters ?: 0.0
            latestRelativeAltitudeMeters = anchorGnss + (rawBaroAlt - anchorBaro)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun start() {
        val sensor = pressureSensor ?: return
        if (started) return
        started = sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    fun stop() {
        if (!started) return
        sensorManager.unregisterListener(listener)
        started = false
    }

    fun anchorToGnssAltitude(gnssAltitudeMeters: Double) {
        if (baseGnssAltitudeMeters == null) {
            baseGnssAltitudeMeters = gnssAltitudeMeters
        }
    }

    companion object {
        private const val STANDARD_SEA_LEVEL_HPA = 1013.25

        /** International barometric formula (meters from hPa). */
        fun pressureHpaToAltitudeMeters(
            pressureHpa: Float,
            seaLevelHpa: Double = STANDARD_SEA_LEVEL_HPA,
        ): Double {
            if (pressureHpa <= 0f) return 0.0
            return 44_330.0 * (1.0 - (pressureHpa.toDouble() / seaLevelHpa).pow(1.0 / 5.255))
        }
    }
}
