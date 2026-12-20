package com.example.mirchiradio

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Records a station to Music/Tamil Radio on the phone. It saves the stream exactly as
 * the station sends it (AAC, or MP3 for Suryan), up to an hour. It reads the stream
 * over its own connection, alongside the player.
 *
 * Recording goes with playback on this phone: [PlaybackService] stops it when the
 * player stops or changes station, so the player's foreground service keeps it going
 * with the screen off. State changes are reported on the main thread.
 */
object Recorder {
    enum class State { IDLE, RECORDING, SAVING }

    class Saved(val name: String, val uri: Uri?, val mime: String, val bytes: Long, val durationMs: Long)

    const val FOLDER = "Tamil Radio"

    var state = State.IDLE; private set
    var stationIndex = -1; private set
    var bytes = 0L; private set
    var elapsedMs = 0L; private set
    /** The last recording saved (shown under the button until the next one starts). */
    var lastSaved: Saved? = null; private set
    /** Why the last recording ended, when that's worth telling (limit, dropped stream, error). */
    var message: String? = null; private set

    val isRecording get() = state != State.IDLE

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    @Volatile private var cancel = false
    @Volatile private var connection: HttpURLConnection? = null

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
    private fun changed() = listeners.toList().forEach { it() }

    /** Starts recording station [index] (main thread). */
    fun start(ctx: Context, index: Int) {
        Crash.note("recorder: start station ${index + 1}")
        if (isRecording) return
        state = State.RECORDING
        stationIndex = index
        bytes = 0; elapsedMs = 0
        lastSaved = null; message = null
        cancel = false
        changed()
        val app = ctx.applicationContext
        thread(name = "recorder", isDaemon = true) { record(app, Stations.all[index]) }
    }

    /** Stops and saves (main thread). Does nothing if not recording. */
    fun stop() {
        if (state != State.RECORDING) return
        cancel = true
        state = State.SAVING
        changed()
        // Closing the connection wakes the recording thread from a blocked read.
        thread(isDaemon = true) { connection?.disconnect() }
    }

    private fun record(ctx: Context, st: Station) {
        val format = StationFormat.of(st)
        val ext = if (format == StationFormat.MP3) "mp3" else "aac"
        val name = Recording.fileName(st.title, Schedule.current(st.id)?.name, Schedule.now()) + ".$ext"
        var target: Target? = null
        try {
            val c = URL(st.streamUrl).openConnection() as HttpURLConnection
            connection = c
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "TamilRadio")
            if (cancel) throw java.io.InterruptedIOException()
            c.inputStream.use { input ->
                val t = Target.create(ctx, name, format.mime, st.title)
                target = t
                var shown = -1_000L
                val result = t.out.use { out ->
                    Recording.copy(input, out, Recording.LIMIT_MS, SystemClock::elapsedRealtime, { cancel }) { b, ms ->
                        if (ms - shown >= 500) {
                            shown = ms
                            main.post { if (state != State.IDLE) { bytes = b; elapsedMs = ms; changed() } }
                        }
                    }
                }
                val keep = result.bytes > 0
                val uri = t.finish(keep)
                if (keep && uri != null) Recordings.remember(ctx, uri, result.durationMs)
                val note = when (result.reason) {
                    Recording.StopReason.LIMIT -> "Stopped at the 1-hour limit."
                    Recording.StopReason.STREAM_ENDED -> "The station stopped sending, so recording ended."
                    Recording.StopReason.ERROR -> "Recording ended early: ${result.error?.message ?: "connection lost"}."
                    Recording.StopReason.STOPPED -> null
                }
                done(if (keep) Saved(name, uri, format.mime, result.bytes, result.durationMs) else null,
                    if (keep) note else "Nothing was recorded.")
            }
        } catch (e: Exception) {
            runCatching { target?.finish(false) }
            done(null, if (cancel) null else "Couldn't record: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            connection = null
        }
    }

    private fun done(saved: Saved?, note: String?) = main.post {
        state = State.IDLE
        saved?.let { bytes = it.bytes; elapsedMs = it.durationMs }
        lastSaved = saved
        message = note
        changed()
    }

    /** Where a recording is written: the shared Music folder, so music apps find it. */
    private class Target(val out: OutputStream, private val finisher: (Boolean) -> Uri?) {
        /** Publishes the file (keep) or deletes it; returns its content URI if kept. */
        fun finish(keep: Boolean): Uri? = finisher(keep)

        companion object {
            fun create(ctx: Context, name: String, mime: String, station: String): Target =
                if (Build.VERSION.SDK_INT >= 29) mediaStore(ctx, name, mime, station) else file(ctx, name, mime)

            /** Android 10+: no permission needed for files the app adds itself. */
            @android.annotation.TargetApi(29)
            private fun mediaStore(ctx: Context, name: String, mime: String, station: String): Target {
                val resolver = ctx.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                    put(MediaStore.Audio.Media.MIME_TYPE, mime)
                    put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$FOLDER")
                    put(MediaStore.Audio.Media.TITLE, name.substringBeforeLast('.'))
                    put(MediaStore.Audio.Media.ARTIST, station)
                    put(MediaStore.Audio.Media.ALBUM, "Tamil Radio recordings")
                    put(MediaStore.Audio.Media.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
                    ?: throw java.io.IOException("can't create the file")
                val out = resolver.openOutputStream(uri) ?: run {
                    resolver.delete(uri, null, null)
                    throw java.io.IOException("can't open the file")
                }
                return Target(out) { keep ->
                    if (keep) {
                        resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
                        uri
                    } else {
                        resolver.delete(uri, null, null)
                        null
                    }
                }
            }

            /** Android 8-9: a file in Music, with the storage permission. */
            @Suppress("DEPRECATION")
            private fun file(ctx: Context, name: String, mime: String): Target {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), FOLDER)
                dir.mkdirs()
                val f = File(dir, name)
                return Target(FileOutputStream(f)) { keep ->
                    if (!keep) { f.delete(); null }
                    else {
                        // Add it to the media library, and get a content URI to open it with.
                        var uri: Uri? = null
                        val latch = CountDownLatch(1)
                        MediaScannerConnection.scanFile(ctx, arrayOf(f.path), arrayOf(mime)) { _, u -> uri = u; latch.countDown() }
                        latch.await(5, TimeUnit.SECONDS)
                        uri
                    }
                }
            }
        }
    }
}
