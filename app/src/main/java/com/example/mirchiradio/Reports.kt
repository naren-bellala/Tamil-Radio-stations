package com.example.mirchiradio

import java.net.HttpURLConnection
import java.net.URL

/**
 * Listener reports of the show actually on air. They go to the web player's relay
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

    /** The request body, as the relay expects it. */
    fun payload(stationId: String, listed: String?, suggested: String, rj: String, note: String): String =
        "{" + listOf(
            "station" to stationId,
            "listed" to (listed ?: "").take(120),
            "suggested" to suggested.trim().take(80),
            "rj" to rj.trim().take(60),
            "note" to note.trim().take(200),
            "app" to "android",
        ).joinToString(",") { (k, v) -> "\"$k\":${quote(v)}" } + "}"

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
        400, 413 -> "Please check the show name and try again."
        -1 -> "Couldn't send. Check your connection."
        else -> "Couldn't send right now. Please try again later."
    }

    /** Sends a report; blocking, so call it off the main thread. Returns the HTTP status or -1. */
    fun send(body: String): Int = try {
        val c = URL(ENDPOINT).openConnection() as HttpURLConnection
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
