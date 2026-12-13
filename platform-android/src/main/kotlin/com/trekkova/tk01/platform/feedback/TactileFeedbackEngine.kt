package com.trekkova.tk01.platform.feedback

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import com.trekkova.tk01.platform.R

/**
 * Tactile haptics and SoundPool mechanical click engine tuned for both flagship LRAs
 * (`VibrationEffect.Composition`) and ERM vibrators without primitive/amplitude support
 * (e.g., Samsung Galaxy A07) so physical switches always feel crisp and unmistakable.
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

    private val hasAmplitudeControl: Boolean = vibrator?.hasAmplitudeControl() == true

    private val soundPool: SoundPool = SoundPool.Builder()
        .setMaxStreams(6)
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

    /** Immediate press-down micro-contact feel when thumb hits a hardware key. */
    fun onPressDown(view: View? = null) {
        if (!vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, ermDurationMs = 20L)) {
            view?.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    /** Top 65% LCD single-tap: CLOCK_TICK + soft relay click. */
    fun onBacklightTap(view: View? = null) {
        if (!vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, ermDurationMs = 24L)) {
            view?.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
        playSound(relayClickId, volume = 0.70f)
    }

    /** MARK WAYPOINT single-tap: PRIMITIVE_THUD + heavy mechanical switch clack. */
    fun onMarkWaypoint(view: View? = null) {
        if (!vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, ermDurationMs = 52L)) {
            view?.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        }
        playSound(switchClackId, volume = 0.95f)
    }

    /** MARK WAYPOINT / target long-press: Double PRIMITIVE_TICK. */
    fun onMarkCycleStamp() {
        val vib = vibrator
        if (vib != null && vib.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)
            ) {
                val comp = VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.9f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.9f, 50)
                    .compose()
                vibrateWithAttributes(vib, comp)
            } else {
                vibrateWithAttributes(vib, VibrationEffect.createWaveform(longArrayOf(0, 26, 48, 28), -1))
            }
        }
        playSound(ratchetTickId, volume = 0.85f)
    }

    /** ZOOM - / ZOOM + / VIEW MODE: crisp switch click. */
    fun onControlClick(view: View? = null) {
        if (!vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, ermDurationMs = 28L)) {
            view?.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
        playSound(relayClickId, volume = 0.65f)
    }

    /** REC TRACK bistable latch at 50% threshold: PRIMITIVE_THUD + switch clack. */
    fun onRecordLatch() {
        vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, ermDurationMs = 55L)
        playSound(switchClackId, volume = 0.95f)
    }

    /** RANGE SCALE wheel notch crossed (every 28.dp): PRIMITIVE_TICK + ratchet click. */
    fun onWheelNotch() {
        vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, ermDurationMs = 22L)
        playSound(ratchetTickId, volume = 0.85f)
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
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1.0f, 95)
                    .compose()
                vibrateWithAttributes(vib, comp)
            } else {
                vibrateWithAttributes(vib, VibrationEffect.createWaveform(longArrayOf(0, 70, 90, 90), -1))
            }
        }
        playSound(arrivalPipId, volume = 1.0f)
    }

    fun release() {
        soundPool.release()
    }

    private fun vibratePrimitive(primitiveId: Int, ermDurationMs: Long): Boolean {
        val vib = vibrator ?: return false
        if (!vib.hasVibrator()) return false

        val apiSupported = when (primitiveId) {
            VibrationEffect.Composition.PRIMITIVE_THUD,
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

            else -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        }

        if (apiSupported &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vib.areAllPrimitivesSupported(primitiveId)
        ) {
            val effect = VibrationEffect.startComposition()
                .addPrimitive(primitiveId, 0.95f)
                .compose()
            vibrateWithAttributes(vib, effect)
            return true
        }

        val amp = if (hasAmplitudeControl) 235 else VibrationEffect.DEFAULT_AMPLITUDE
        vibrateWithAttributes(vib, VibrationEffect.createOneShot(ermDurationMs, amp))
        return true
    }

    private fun vibrateWithAttributes(vib: Vibrator, effect: VibrationEffect) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = VibrationAttributes.Builder()
                .setUsage(VibrationAttributes.USAGE_TOUCH)
                .build()
            vib.vibrate(effect, attrs)
        } else {
            @Suppress("DEPRECATION")
            vib.vibrate(effect)
        }
    }

    private fun playSound(soundId: Int, volume: Float) {
        if (!audioEnabled || soundId <= 0) return
        soundPool.play(soundId, volume, volume, 1, 0, 1.0f)
    }
}
