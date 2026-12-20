package com.example.mirchiradio

import java.net.HttpURLConnection
import java.net.URL

/**
 * Listener reports of the show actually on air, and corrections to any show in the
 * Schedules tab (its name, RJ or times) or a show that's missing. They go to the web player's relay
 * (a Cloudflare Worker), where the owner approves them and then updates [Schedule]
 * by hand. The relay records the time itself (India time), so the phone's clock
 * doesn't matter.
 */
object Reports {
    const val ENDPOINT = "https://tamil-radio-relay.evershine-naren.workers.dev/report"

    /** A message for the listener if [suggested] can't be sent as it is, else null. */
    fun problem(suggested: String): String? = when {
        suggested.trim().length < 2 -> "Please type the show's name."
        suggested.trim().length > 80 -> "That's a bit long: 80 characters at most."
        else -> null
    }

    /** A show's day (1 = Monday ... 7 = Sunday) and times in minutes after midnight, India time. */
    data class Slot(val day: Int, val start: Int, val end: Int) {
        fun json() = "{\"day\":$day,\"start\":$start,\"end\":$end}"
    }

    /** What's on now; a correction to a listed show; or a show that's missing. */
    enum class Kind { NOW, EDIT, ADD }

    /**
     * The request body, as the relay expects it. [slot]: the show as listed (EDIT);
     * [change]: its times as they should be (EDIT), or the new show's (ADD).
     */
    fun payload(
        stationId: String, listed: String?, suggested: String, rj: String, note: String,
        kind: Kind = Kind.NOW, slot: Slot? = null, change: Slot? = null,
    ): String {
        val fields = listOf(
            "station" to stationId,
            "listed" to (listed ?: "").take(120),
            "suggested" to suggested.trim().take(80),
            "rj" to rj.trim().take(60),
            "note" to note.trim().take(200),
            "app" to "android",
        ).map { (k, v) -> "\"$k\":${quote(v)}" }.toMutableList()
        if (kind != Kind.NOW) fields += "\"kind\":\"${kind.name.lowercase()}\""
        // A "now" report can carry the listed show's slot too, so it can be applied.
        slot?.let { fields += "\"slot\":${it.json()}" }
        if (kind != Kind.NOW) change?.let { fields += "\"change\":${it.json()}" }
        return "{" + fields.joinToString(",") + "}"
    }

    /**
     * The times as a slot: an end at or before the start runs past midnight
     * (11 PM - 2 AM is 1380..1560). Null if both are the same.
     */
    fun times(day: Int, start: Int, end: Int): Slot? {
        val s = start % (24 * 60)
        var e = end % (24 * 60)
        if (e == s) return null
        if (e < s) e += 24 * 60
        return Slot(day, s, e)
    }

    /** A JSON string literal. */
    fun quote(s: String): String {
        val out = StringBuilder("\"")
        for (c in s) when {
            c == '"' -> out.append("\\\"")
            c == '\\' -> out.append("\\\\")
            c == '\n' -> out.append("\\n")
            c == '\r' -> out.append("\\r")
            c == '\t' -> out.append("\\t")
            c < ' ' -> out.append(String.format("\\u%04x", c.code))
            else -> out.append(c)
        }
        return out.append('"').toString()
    }

    /** What to tell the listener after the relay answered [status] (-1: no answer). */
    fun outcome(status: Int): String = when (status) {
        201, 200 -> "Thanks! Sent for review."
        429 -> "Thanks, that's plenty for now. Please try again later."
        400, 413 -> "Please check the show name and times and try again."
        -1 -> "Couldn't send. Check your connection."
        else -> "Couldn't send right now. Please try again later."
    }

    /** Sends a report; blocking, so call it off the main thread. Returns the HTTP status or -1. */
    fun send(body: String, endpoint: String = ENDPOINT): Int = try {
        val c = URL(endpoint).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 10_000
        c.readTimeout = 10_000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        c.responseCode.also { c.disconnect() }
    } catch (e: Exception) {
        -1
    }
}
