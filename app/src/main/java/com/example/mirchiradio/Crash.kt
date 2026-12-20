package com.example.mirchiradio

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Crash reports. When the app crashes it saves what went wrong (the error, the app's last
 * few actions, the app version, the phone model and Android version: nothing personal),
 * and the next time it opens [MainActivity] asks whether to send it to the relay, where
 * the owner reads it on the review page. On Android 11 and later it also notices when the
 * app froze (ANR) or crashed in native code, which no handler can catch.
 */
object Crash {
    const val ENDPOINT = "https://tamil-radio-relay.evershine-naren.workers.dev/crash"
    private const val FILE = "last-crash.json"
    private const val PREFS = "crash"
    private const val LOG_LINES = 40
    const val MAX_TRACE = 16_000
    private const val MAX_LOG = 8_000
    private const val EXIT_MAX_AGE_MS = 24 * 60 * 60 * 1000L

    private val log = ArrayDeque<String>()
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)

    /** Remembers [what] the app just did; the last few go with a crash report. */
    fun note(what: String) {
        val line = synchronized(clock) { clock.format(Date()) } + " " + what.take(200)
        synchronized(log) {
            if (log.size == LOG_LINES) log.removeFirst()
            log.addLast(line)
        }
    }

    fun recent(): String = synchronized(log) { log.joinToString("\n") }

    /** Saves a report of any uncaught exception, then lets Android close the app as usual. */
    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching {
                File(app.filesDir, FILE).writeText(report(app, "crash", "Thread: ${thread.name}\n" + e.stackTraceToString(), recent()).toString())
            }
            previous?.uncaughtException(thread, e)
        }
    }

    /** A report, as the relay takes it (see /crash in relay/worker.js). */
    fun report(ctx: Context, kind: String, trace: String, log: String): JSONObject =
        report(appVersion(ctx), "${Build.MANUFACTURER} ${Build.MODEL}", "${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})", kind, trace, log, Date())

    fun report(version: String, device: String, android: String, kind: String, trace: String, log: String, at: Date): JSONObject =
        JSONObject()
            .put("app", "android")
            .put("version", version)
            .put("device", device)
            .put("android", android)
            .put("kind", kind)
            .put("when", SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US).format(at))
            .put("trace", trace.take(MAX_TRACE))
            .put("log", log.takeLast(MAX_LOG))

    /** The report waiting to be sent, from the last crash, freeze or native crash; or null. */
    fun pending(ctx: Context): JSONObject? {
        val saved = File(ctx.filesDir, FILE)
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val exit = lastExit(ctx)
        // Look at each exit once, whatever it was.
        if (exit != null) prefs.edit().putLong("exitSeen", exit.first).apply()
        if (saved.exists()) return runCatching { JSONObject(saved.readText()) }.getOrNull().also { if (it == null) saved.delete() }
        return exit?.second
    }

    /** The app's last exit if it was a freeze or native crash not yet looked at: its time and a report. */
    private fun lastExit(ctx: Context): Pair<Long, JSONObject?>? {
        if (Build.VERSION.SDK_INT < 30) return null
        val info = runCatching {
            ctx.getSystemService(ActivityManager::class.java).getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()
        }.getOrNull() ?: return null
        val seen = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("exitSeen", 0)
        if (info.timestamp <= seen) return null
        val kind = when (info.reason) {
            ApplicationExitInfo.REASON_ANR -> "freeze (ANR)"
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
            else -> null
        }
        if (kind == null || System.currentTimeMillis() - info.timestamp > EXIT_MAX_AGE_MS) return info.timestamp to null
        val details = runCatching { info.traceInputStream?.bufferedReader()?.use { r -> generateSequence { r.readLine() }.take(300).joinToString("\n") } }.getOrNull()
        val trace = listOfNotNull(info.description, details).joinToString("\n\n").ifBlank { "No details from Android." }
        return info.timestamp to report(ctx, kind, trace, "")
    }

    /** Sends [report] with the listener's [note]; true if the relay took it. Blocking. */
    fun send(ctx: Context, report: JSONObject, note: String): Boolean {
        val code = Reports.send(JSONObject(report.toString()).put("note", note.trim().take(500)).toString(), ENDPOINT)
        if (code == 201 || code == 400 || code == 413) discard(ctx)     // taken, or never will be
        return code == 201
    }

    fun discard(ctx: Context) { File(ctx.filesDir, FILE).delete() }

    private fun appVersion(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"
}
