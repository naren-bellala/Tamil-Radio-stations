package com.example.mirchiradio

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * The parts of recording that don't need Android: finding where audio frames start,
 * copying the stream to a file with a time limit, and the labels shown on screen.
 * [Recorder] runs it on the phone.
 */
object Recording {
    const val LIMIT_MS = 60 * 60 * 1000L              // one hour
    private const val ALIGN_LIMIT = 64 * 1024        // stop looking for a frame start after this
    private const val FRAMES_TO_CONFIRM = 3          // a sync word can occur by chance; 3 chained frames can't

    enum class StopReason { STOPPED, LIMIT, STREAM_ENDED, ERROR }

    class Result(val bytes: Long, val durationMs: Long, val reason: StopReason, val error: Exception? = null)

    private val MP3_KBPS_V1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
    private val MP3_KBPS_V2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

    private fun mp3Rate(version: Int, index: Int): Int = when (version) {
        3 -> intArrayOf(44100, 48000, 32000)
        2 -> intArrayOf(22050, 24000, 16000)
        0 -> intArrayOf(11025, 12000, 8000)
        else -> IntArray(0)
    }.getOrElse(index) { 0 }

    /** Length of the AAC (ADTS) or MP3 frame starting at d[k]; 0 if none; -1 if more bytes are needed. */
    fun frameLength(d: ByteArray, size: Int, k: Int): Int {
        if (k + 6 > size) return -1
        fun b(i: Int) = d[k + i].toInt() and 0xff
        if (b(0) != 0xff) return 0
        val b1 = b(1); val b2 = b(2)
        if ((b1 and 0xf6) == 0xf0) {                                   // ADTS (AAC)
            if (((b2 shr 2) and 15) > 11) return 0
            val len = ((b(3) and 3) shl 11) or (b(4) shl 3) or (b(5) shr 5)
            return if (len >= 7) len else 0
        }
        if ((b1 and 0xe0) == 0xe0 && ((b1 shr 1) and 3) == 1) {         // MP3 (MPEG audio layer III)
            val version = (b1 shr 3) and 3                             // 3 = MPEG-1, 2 = MPEG-2, 0 = MPEG-2.5
            if (version == 1) return 0
            val kbps = (if (version == 3) MP3_KBPS_V1 else MP3_KBPS_V2).getOrElse(b2 shr 4) { 0 }
            val rate = mp3Rate(version, (b2 shr 2) and 3)
            if (kbps == 0 || rate == 0) return 0
            return (if (version == 3) 144 else 72) * kbps * 1000 / rate + ((b2 shr 1) and 1)
        }
        return 0
    }

    /**
     * Where the first whole frame starts, or -1 if not found (yet). The radio server
     * starts every connection mid-frame; dropping those bytes gives a clean file.
     */
    fun firstFrame(d: ByteArray, size: Int = d.size): Int {
        for (k in 0..size - 6) {
            var at = k
            var n = 0
            while (n < FRAMES_TO_CONFIRM) {
                val len = frameLength(d, size, at)
                if (len <= 0) break
                at += len; n++
            }
            if (n == FRAMES_TO_CONFIRM) return k
        }
        return -1
    }

    /**
     * Copies the stream to [output] until [cancelled], the [limitMs] time limit, the end
     * of the stream, or an error. [progress] gets (bytes written, time so far) after
     * every read. What was written before an error is kept.
     */
    fun copy(
        input: InputStream,
        output: OutputStream,
        limitMs: Long,
        clock: () -> Long,
        cancelled: () -> Boolean,
        progress: (Long, Long) -> Unit = { _, _ -> },
    ): Result {
        val start = clock()
        fun elapsed() = minOf(clock() - start, limitMs)
        val buf = ByteArray(16 * 1024)
        var pending: ByteArrayOutputStream? = ByteArrayOutputStream()
        var bytes = 0L
        val reason: StopReason
        var error: Exception? = null
        try {
            while (true) {
                if (cancelled()) { reason = StopReason.STOPPED; break }
                if (clock() - start >= limitMs) { reason = StopReason.LIMIT; break }
                val n = input.read(buf)
                if (n < 0) { reason = StopReason.STREAM_ENDED; break }
                val p = pending
                if (p == null) {
                    output.write(buf, 0, n); bytes += n
                } else {
                    p.write(buf, 0, n)
                    val d = p.toByteArray()
                    val first = firstFrame(d)
                    if (first >= 0 || d.size >= ALIGN_LIMIT) {
                        val from = maxOf(first, 0)
                        output.write(d, from, d.size - from); bytes += d.size - from
                        pending = null
                    }
                }
                progress(bytes, elapsed())
            }
        } catch (e: IOException) {
            // Stopping closes the connection, which interrupts a read: that's not an error.
            return Result(bytes, elapsed(), if (cancelled()) StopReason.STOPPED else StopReason.ERROR, e)
                .also { runCatching { output.flush() } }
        }
        try { output.flush() } catch (e: IOException) { error = e }
        return Result(bytes, elapsed(), if (error != null) StopReason.ERROR else reason, error)
    }

    /** 754000 ms -> "12:34"; the hour limit shows as "60:00". */
    fun duration(ms: Long): String {
        val s = ms / 1000
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    /** "850 KB", "11.2 MB". */
    fun size(bytes: Long): String =
        if (bytes < 1024L * 1024) "${(bytes + 512) / 1024} KB"
        else String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024))

    private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm", Locale.ENGLISH)

    /** "Suryan 93.5 FM - Iniya Iravu - 2026-12-18 21.43" (no characters file systems reject). */
    fun fileName(station: String, show: String?, at: ZonedDateTime): String =
        listOfNotNull(station, show, at.format(STAMP))
            .joinToString(" - ")
            .replace(Regex("""[\\/:*?"<>|]"""), "")
            .trim()

    /** What a recording's file name says: which station (index, or -1), the show, and when. */
    class NameParts(val station: Int, val show: String?, val time: LocalDateTime?)

    /** Reads back a name made by [fileName], with ".aac"/".mp3" and any " (1)" the phone added. */
    fun parseName(name: String, stations: List<String>): NameParts {
        val base = name.substringBeforeLast('.').replace(Regex(""" \(\d+\)$"""), "").trim()
        val parts = base.split(" - ")
        val time = parts.last().let { runCatching { LocalDateTime.parse(it, STAMP) }.getOrNull() }
        val rest = (if (time != null) parts.dropLast(1) else parts).joinToString(" - ")
        val station = stations.indexOfFirst { t ->
            val clean = fileName(t, null, ZonedDateTime.now()).substringBeforeLast(" - ")
            rest == clean || rest.startsWith("$clean - ")
        }
        if (station < 0) return NameParts(-1, rest.ifEmpty { null }, time)
        val clean = fileName(stations[station], null, ZonedDateTime.now()).substringBeforeLast(" - ")
        return NameParts(station, rest.removePrefix(clean).removePrefix(" - ").ifEmpty { null }, time)
    }

    private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    private val DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)

    /** "Today, 9:43 PM", "Yesterday, 7:05 AM" or "Mon 14 Dec, 9:43 PM". */
    fun whenLabel(time: LocalDateTime, today: LocalDate): String {
        val day = when (time.toLocalDate()) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> time.format(DAY)
        }
        return "$day, ${time.format(TIME)}"
    }
}
