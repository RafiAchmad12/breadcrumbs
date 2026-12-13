package com.trekkova.tk01.platform.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import com.trekkova.tk01.platform.R

/**
 * Hardware-style tactile haptics and SoundPool mechanical click cues matching Spec Section 7.
 * Safely falls back from VibrationEffect.Composition primitives on API 26-30 devices.
 */
class TactileFeedbackEngine(
    context: Context,
) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        manager?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(4)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()

    private val relayClickId: Int = soundPool.load(context, R.raw.tk01_relay_click, 1)
    private val switchClackId: Int = soundPool.load(context, R.raw.tk01_switch_clack, 1)
    private val ratchetTickId: Int = soundPool.load(context, R.raw.tk01_ratchet_tick, 1)
    private val arrivalPipId: Int = soundPool.load(context, R.raw.tk01_arrival_pip, 1)

    @Volatile
    var audioEnabled: Boolean = true

    /** Top 65% LCD single-tap: CLOCK_TICK + soft relay click. */
    fun onBacklightTap(view: View? = null) {
        view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        if (view == null) vibrateOneShot(durationMs = 10L, amplitude = 90)
        playSound(relayClickId, volume = 0.55f)
    }

    /** MARK WAYPOINT single-tap: PRIMITIVE_THUD (or LONG_PRESS) + mechanical switch clack. */
    fun onMarkWaypoint(view: View? = null) {
        if (!vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, fallbackMs = 32L)) {
            view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        playSound(switchClackId, volume = 0.80f)
    }

    /** MARK WAYPOINT long-press (500ms): Double PRIMITIVE_TICK. */
    fun onMarkCycleStamp() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)
        ) {
            val comp = VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.85f)
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.85f, 45)
                .compose()
            vib.vibrate(comp)
        } else {
            vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 14, 45, 14), -1))
        }
        playSound(ratchetTickId, volume = 0.65f)
    }

    /** ZOOM - / ZOOM + / VIEW MODE: CONTEXT_CLICK. */
    fun onControlClick(view: View? = null) {
        view?.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        if (view == null) vibrateOneShot(durationMs = 12L, amplitude = 110)
        playSound(relayClickId, volume = 0.45f)
    }

    /** REC TRACK bistable latch at 50% threshold: PRIMITIVE_THUD + switch clack. */
    fun onRecordLatch() {
        vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, fallbackMs = 38L)
        playSound(switchClackId, volume = 0.85f)
    }

    /** RANGE SCALE wheel notch crossed (every 28.dp): PRIMITIVE_TICK + ratchet click. */
    fun onWheelNotch() {
        vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, fallbackMs = 10L)
        playSound(ratchetTickId, volume = 0.70f)
    }

    /** Target arrival within <= 4.0m: distinct double thud + piezo pip. */
    fun onArrival() {
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD)
            ) {
                val comp = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 90)
                    .compose()
                vib.vibrate(comp)
            } else {
                vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 55, 90, 75), -1))
            }
        }
        playSound(arrivalPipId, volume = 0.90f)
    }

    fun release() {
        soundPool.release()
    }

    private fun vibratePrimitive(primitiveId: Int, fallbackMs: Long): Boolean {
        val vib = vibrator ?: return false
        if (!vib.hasVibrator()) return false

        val apiSupported = when (primitiveId) {
            VibrationEffect.Composition.PRIMITIVE_THUD -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        }

        if (apiSupported &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vib.areAllPrimitivesSupported(primitiveId)
        ) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(primitiveId, 0.9f)
                .compose()
            vib.vibrate(effect)
            return true
        }

        vibrateOneShot(fallbackMs, amplitude = 170)
        return false
    }

    private fun vibrateOneShot(durationMs: Long, amplitude: Int) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        vib.vibrate(VibrationEffect.createOneShot(durationMs, amplitude))
    }

    private fun playSound(soundId: Int, volume: Float) {
        if (!audioEnabled || soundId <= 0) return
        soundPool.play(soundId, volume, volume, 1, 0, 1.0f)
    }
}
