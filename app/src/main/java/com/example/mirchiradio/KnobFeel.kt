package com.example.mirchiradio

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * What the Radio look's knobs feel like: a click for each station, a light tick for each volume step, and a
 * firm bump at either end. It drives the vibrator itself, because the ticks Android offers views are too
 * faint to notice on many phones. Settings turns it on or off.
 */
object KnobFeel {
    enum class Kind { CLICK, TICK, STOP }

    /** The Knob vibration switch in Settings. On unless turned off. */
    var enabled = true
        private set
    private var vibrator: Vibrator? = null

    /** Whether this device can vibrate at all; many tablets can't. */
    val available get() = vibrator != null

    fun init(ctx: Context) {
        val app = ctx.applicationContext
        enabled = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)
        @Suppress("DEPRECATION")
        val v = if (Build.VERSION.SDK_INT >= 31) app.getSystemService(VibratorManager::class.java)?.defaultVibrator
            else app.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        vibrator = v?.takeIf { it.hasVibrator() }
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
    }

    /** What turning the volume knob from [from] to [to] degrees feels like; [stepped] is whether it passed a volume step. */
    fun volume(from: Float, to: Float, stepped: Boolean): Kind? {
        val end = RadioMath.SWEEP / 2
        return if (from != to && (to <= -end || to >= end)) Kind.STOP else if (stepped) Kind.TICK else null
    }

    fun play(kind: Kind) {
        val v = vibrator ?: return
        if (!enabled) return
        val effect = if (Build.VERSION.SDK_INT >= 29) VibrationEffect.createPredefined(when (kind) {
            Kind.CLICK -> VibrationEffect.EFFECT_CLICK
            Kind.TICK -> VibrationEffect.EFFECT_TICK
            Kind.STOP -> VibrationEffect.EFFECT_HEAVY_CLICK
        }) else when (kind) {
            Kind.CLICK -> VibrationEffect.createOneShot(18, 160)
            Kind.TICK -> VibrationEffect.createOneShot(10, 90)
            Kind.STOP -> VibrationEffect.createOneShot(30, 255)
        }
        // As media, not touch: like the clicks, it follows the app's own switch and not Android's touch feedback one.
        if (Build.VERSION.SDK_INT >= 33) v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
        else @Suppress("DEPRECATION") v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
    }

    private const val PREFS = "radio"
    private const val KEY_ON = "knob_feel"
}
