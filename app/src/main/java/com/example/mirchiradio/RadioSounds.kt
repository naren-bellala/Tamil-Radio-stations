package com.example.mirchiradio

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * The Radio look's clicks and clacks. The sounds are made here (no audio files),
 * played quietly over the radio at the media volume, on the phone only (never recorded
 * or cast). They always play, whatever Android's "Touch sounds" setting.
 */
object RadioSounds {
    const val RATE = 44100

    enum class Kind(val peak: Float) {
        CLACK(0.55f),        // a bat switch flips
        CLACK_SOFT(0.30f),   // a switch springs back
        TICK(0.40f),         // the tuning knob's detent
        TICK_FINE(0.22f),    // the volume knob
        CLUNK(0.55f),        // a push button goes down
        KEY(0.35f),          // a tape key or a small button
        SLIDE(0.25f),        // the drawer slides up
    }

    /** One sound, as 16-bit mono samples at [RATE]. The same every time. */
    fun synth(kind: Kind): ShortArray {
        val rnd = java.util.Random(kind.ordinal * 7919L + 17)
        fun noise() = rnd.nextFloat() * 2 - 1
        fun ms(v: Float) = (RATE * v / 1000).toInt()
        val n: Int
        val f: (Int, Float) -> Float     // sample index, time in s -> raw value
        when (kind) {
            Kind.CLACK, Kind.CLACK_SOFT -> {
                val pitch = if (kind == Kind.CLACK) 2300f else 3100f
                n = ms(if (kind == Kind.CLACK) 45f else 30f)
                f = { _, t -> (noise() * exp(-t * 900) * 0.8f + sin(2 * PI * pitch * t).toFloat() * exp(-t * 140) +
                    sin(2 * PI * pitch * 2.7 * t).toFloat() * exp(-t * 300) * 0.4f) }
            }
            Kind.TICK -> { n = ms(14f); f = { _, t -> sin(2 * PI * 3200 * t).toFloat() * exp(-t * 500) + noise() * exp(-t * 2500) * 0.6f } }
            Kind.TICK_FINE -> { n = ms(9f); f = { _, t -> sin(2 * PI * 4600 * t).toFloat() * exp(-t * 700) + noise() * exp(-t * 3500) * 0.4f } }
            Kind.CLUNK -> {
                n = ms(80f)
                f = { _, t -> sin(2 * PI * 170 * t).toFloat() * exp(-t * 60) + sin(2 * PI * 620 * t).toFloat() * exp(-t * 120) * 0.5f +
                    noise() * exp(-t * 700) * 0.7f }
            }
            Kind.KEY -> { n = ms(28f); f = { _, t -> sin(2 * PI * 1500 * t).toFloat() * exp(-t * 220) + noise() * exp(-t * 1500) * 0.6f } }
            Kind.SLIDE -> {
                n = ms(95f)
                var low = 0f
                // Soft noise that swells and fades, low-passed a little: a drawer on runners.
                f = { _, t -> low += 0.35f * (noise() - low); low * sin(PI * t / 0.095).toFloat() }
            }
        }
        val raw = FloatArray(n) { i -> f(i, i.toFloat() / RATE) }
        // The last 3 ms fade to nothing, so it never ends with a click.
        val fade = ms(3f)
        for (i in 0 until fade) raw[n - 1 - i] *= i.toFloat() / fade
        val max = raw.maxOf { abs(it) }.takeIf { it > 0 } ?: 1f
        val scale = kind.peak * Short.MAX_VALUE / max
        return ShortArray(n) { (raw[it] * scale).toInt().toShort() }
    }

    /** A WAV file (16-bit mono PCM at [RATE]) holding [pcm]. */
    fun wav(pcm: ShortArray): ByteArray {
        val data = pcm.size * 2
        val b = java.nio.ByteBuffer.allocate(44 + data).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16)
        b.put("data".toByteArray()).putInt(data)
        pcm.forEach { b.putShort(it) }
        return b.array()
    }

    /** Whether turning the volume from [from] to [to] (of [max]) passes a tick: every step on the phone, every 6 of a speaker's 100. */
    fun volumeTick(from: Int, to: Int, max: Int): Boolean {
        val step = maxOf(1, max / 15)
        return from / step != to / step
    }

    // ---- Playing ----

    private var pool: SoundPool? = null
    private val ids = mutableMapOf<Kind, Int>()
    private lateinit var app: Context

    /** Whether the clicks play: the Radio sounds switch in Settings. On unless turned off. */
    var enabled = true
        private set

    fun shouldPlay() = enabled

    /** Turns the sounds on or off and remembers it. */
    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
    }

    internal fun enabledForTest(on: Boolean) { enabled = on }

    private const val PREFS = "radio"
    private const val KEY_ON = "sounds"

    /** Makes the sounds (once) and loads them; they're ready a moment later. */
    fun init(ctx: Context) {
        if (pool != null) return
        app = ctx.applicationContext
        enabled = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ON, true)
        val p = SoundPool.Builder()
            .setMaxStreams(4)
            .setAudioAttributes(AudioAttributes.Builder()
                // Media, not "system": system sounds follow the System volume, which is often
                // low and is muted in silent or vibrate mode. These follow the radio's volume.
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
            .build()
        pool = p
        Thread {
            val dir = File(app.cacheDir, "radio-sounds").apply { mkdirs() }
            for (k in Kind.values()) {
                val file = File(dir, "${k.name.lowercase()}-v1.wav")
                if (!file.exists()) file.writeBytes(wav(synth(k)))
                val id = p.load(file.path, 1)
                synchronized(ids) { ids[k] = id }
            }
        }.start()
    }

    fun play(kind: Kind) {
        if (!shouldPlay()) return
        val p = pool ?: return
        val id = synchronized(ids) { ids[kind] } ?: return
        p.play(id, 1f, 1f, 1, 0, 1f)
    }
}
