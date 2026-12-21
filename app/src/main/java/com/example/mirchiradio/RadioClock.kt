package com.example.mirchiradio

import android.content.Context

/** The Radio look's one clock: India time unless the listener picks their own in Settings. */
object RadioClock {
    private const val PREFS = "radio"
    private const val KEY = "clock"

    enum class Zone(val id: String, val label: String, val pattern: String, val timeZone: String?) {
        INDIA("india", "India time", "h:mm a 'IST'", "Asia/Kolkata"),
        LOCAL("local", "Your local time", "h:mm a 'LOCAL'", null),
    }

    fun byId(id: String?): Zone = Zone.values().firstOrNull { it.id == id } ?: Zone.INDIA

    fun saved(ctx: Context): Zone =
        byId(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(ctx: Context, zone: Zone) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, zone.id).apply()
    }
}
