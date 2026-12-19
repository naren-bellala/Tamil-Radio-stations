package com.example.mirchiradio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.DayOfWeek
import kotlin.concurrent.thread

/**
 * Schedule changes the owner approved on the relay's review page, laid over the
 * schedule built into the app, so a correction shows up without a new release.
 * The last copy is kept on the phone (it works offline and in the car); a fresh one
 * is fetched when the app or the player starts, at most every 30 minutes.
 */
object ScheduleChanges {
    const val URL = "https://tamil-radio-relay.evershine-naren.workers.dev/schedule"
    private const val PREFS = "schedule"
    private const val KEY = "changes"
    private const val KEY_AT = "fetched"
    private const val EVERY_MS = 30 * 60_000L

    /**
     * For one station on [days]: the listed show starting at [replaces] (minutes, or
     * null) comes off those days, then [name] with [rj] from [start] to [end] goes on
     * them. With no name it's just the removal.
     */
    data class Change(
        val station: String, val days: Set<DayOfWeek>, val replaces: Int?,
        val name: String, val rj: String, val start: Int, val end: Int,
    )

    /** The changes in the relay's JSON ({"changes": [...]}); ones that don't make sense are skipped. */
    fun parse(json: String): List<Change> {
        val list = runCatching { JSONObject(json).optJSONArray("changes") }.getOrNull() ?: return emptyList()
        return (0 until list.length()).mapNotNull { i -> runCatching { change(list.getJSONObject(i)) }.getOrNull() }
    }

    private fun change(o: JSONObject): Change? {
        fun int(k: String, lo: Int, hi: Int): Int? =
            if (o.isNull(k) || !o.has(k)) null else (o.get(k) as? Number)?.let { n -> n.toInt().takeIf { it.toDouble() == n.toDouble() && it in lo..hi } }
        val station = o.optString("station").takeIf { s -> Stations.all.any { it.id == s } } ?: return null
        val daysJson: JSONArray = o.optJSONArray("days") ?: return null
        val days = (0 until daysJson.length()).map { daysJson.opt(it) }
        if (days.isEmpty() || days.any { it !is Number || it.toDouble() !in (1..7).map(Int::toDouble) }) return null
        val replaces = int("replaces", 0, 1439)
        val name = if (o.isNull("name")) "" else o.optString("name")
        if (name.isEmpty()) {
            return replaces?.let { Change(station, days.map { DayOfWeek.of((it as Number).toInt()) }.toSet(), it, "", "", 0, 0) }
        }
        val start = int("start", 0, 1439) ?: return null
        val end = int("end", 1, 2880)?.takeIf { it > start } ?: return null
        val rj = if (o.isNull("rj")) "" else o.optString("rj")
        return Change(station, days.map { DayOfWeek.of((it as Number).toInt()) }.toSet(), replaces, name, rj, start, end)
    }

    /** [base] with [changes] applied in order. */
    fun apply(base: Map<String, List<Show>>, changes: List<Change>): Map<String, List<Show>> {
        val out = base.mapValues { it.value.toMutableList() }.toMutableMap()
        for (c in changes) {
            val list = out[c.station] ?: continue
            // The listed show it replaces, and any at the new start: a show there takes its place.
            fun gone(s: Show) = s.start == c.replaces || (c.name.isNotEmpty() && s.start == c.start)
            val kept = list.mapNotNull { s -> if (gone(s)) s.copy(days = s.days - c.days).takeIf { it.days.isNotEmpty() } else s }
            list.clear(); list.addAll(kept)
            if (c.name.isNotEmpty()) list += Show(c.name, c.rj, c.days, c.start, c.end)
        }
        return out
    }

    /** Uses the copy kept on the phone. */
    fun load(ctx: Context) {
        val json = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return
        Schedule.use(parse(json))
    }

    /**
     * Fetches the latest changes in the background, unless that was done in the last 30
     * minutes; [onChanged] runs (on that thread) if they differ from the copy kept.
     */
    fun refresh(ctx: Context, onChanged: () -> Unit = {}) {
        val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - prefs.getLong(KEY_AT, 0) < EVERY_MS) return
        prefs.edit().putLong(KEY_AT, now).apply()
        thread(name = "schedule-changes", isDaemon = true) {
            val json = try {
                val c = URL(URL).openConnection() as HttpURLConnection
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.setRequestProperty("User-Agent", "TamilRadio")
                try { if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null } finally { c.disconnect() }
            } catch (e: Exception) { null } ?: run { prefs.edit().putLong(KEY_AT, 0).apply(); return@thread }
            if (runCatching { JSONObject(json).getJSONArray("changes") }.isFailure) return@thread
            if (json == prefs.getString(KEY, null)) return@thread
            prefs.edit().putString(KEY, json).apply()
            Schedule.use(parse(json))
            onChanged()
        }
    }
}
