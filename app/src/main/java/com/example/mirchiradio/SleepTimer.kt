package com.example.mirchiradio

import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Stops playback after a while (15 min, 30 min, 1 hour, or the end of the show).
 * It runs in the app, not the screen: [PlaybackService] sets [onExpire] to stop the
 * player, so it works with the screen off. A Wi-Fi speaker is stopped too.
 */
object SleepTimer {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    private var deadline = 0L          // SystemClock.elapsedRealtime(); 0 = off

    /** Stops the phone's player; set by the playback service while it runs. */
    var onExpire: (() -> Unit)? = null

    val isSet get() = deadline != 0L

    /** Whole minutes left, rounded up (shown on the timer button). */
    val minutesLeft: Int
        get() = if (!isSet) 0 else (((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0) + 59_999) / 60_000).toInt()

    private val fire = Runnable {
        deadline = 0
        if (Speakers.isActive) Speakers.stop()
        onExpire?.invoke()
        changed()
    }

    fun set(minutes: Int) {
        main.removeCallbacks(fire)
        deadline = SystemClock.elapsedRealtime() + minutes * 60_000L
        main.postDelayed(fire, minutes * 60_000L)
        changed()
    }

    fun cancel() {
        if (!isSet) return
        main.removeCallbacks(fire)
        deadline = 0
        changed()
    }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = listeners.toList().forEach { it() }
}
