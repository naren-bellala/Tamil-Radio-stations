package com.example.mirchiradio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.ZonedDateTime

class RecordingTest {
    /** An ADTS (AAC) frame of [len] bytes: 44.1 kHz, stereo. */
    private fun adts(len: Int) = ByteArray(len).also {
        it[0] = 0xFF.toByte(); it[1] = 0xF1.toByte(); it[2] = 0x50
        it[3] = (0x80 or ((len shr 11) and 3)).toByte()
        it[4] = ((len shr 3) and 0xFF).toByte()
        it[5] = (((len and 7) shl 5) or 0x1F).toByte()
        it[6] = 0xFC.toByte()
    }

    /** An MPEG-1 layer III frame: 128 kbps, 44.1 kHz, no padding = 417 bytes. */
    private fun mp3() = ByteArray(417).also {
        it[0] = 0xFF.toByte(); it[1] = 0xFB.toByte(); it[2] = 0x90.toByte(); it[3] = 0x64
    }

    private fun frames(n: Int, frame: () -> ByteArray) =
        ByteArrayOutputStream().apply { repeat(n) { write(frame()) } }.toByteArray()

    private val junk = byteArrayOf(0x12, 0xFF.toByte(), 0x00, 0x7A, 0x33)

    @Test fun findsFirstAacFrameAfterPartialOne() {
        val data = junk + frames(4) { adts(200) }
        assertEquals(junk.size, Recording.firstFrame(data))
    }

    @Test fun findsFirstMp3Frame() {
        assertEquals(417, Recording.frameLength(mp3(), 417, 0))
        assertEquals(junk.size, Recording.firstFrame(junk + frames(4) { mp3() }))
    }

    @Test fun loneSyncWordIsNotAFrame() {
        assertEquals(-1, Recording.firstFrame(junk + adts(200) + ByteArray(600)))
    }

    @Test fun copyDropsPartialFrameAndStopsAtStreamEnd() {
        val audio = frames(10) { adts(300) }
        val out = ByteArrayOutputStream()
        val r = Recording.copy(ByteArrayInputStream(junk + audio), out, Recording.LIMIT_MS, { 0L }, { false })
        assertEquals(Recording.StopReason.STREAM_ENDED, r.reason)
        assertEquals(audio.size.toLong(), r.bytes)
        assertArrayEquals(audio, out.toByteArray())
    }

    /** An endless stream where each read takes [msPerRead] of (fake) time. */
    private class Live(val clock: LongArray, val msPerRead: Long) : InputStream() {
        private val frame = ByteArray(300).also {
            it[0] = 0xFF.toByte(); it[1] = 0xF1.toByte(); it[2] = 0x50
            it[3] = 0x80.toByte(); it[4] = (300 shr 3).toByte(); it[5] = (((300 and 7) shl 5) or 0x1F).toByte()
        }
        override fun read(): Int = throw UnsupportedOperationException()
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            clock[0] += msPerRead
            val n = minOf(len, frame.size)
            System.arraycopy(frame, 0, b, off, n)
            return n
        }
    }

    @Test fun stopsAtTheHourLimit() {
        val clock = longArrayOf(0)
        val progress = mutableListOf<Long>()
        val r = Recording.copy(Live(clock, 1000), ByteArrayOutputStream(), Recording.LIMIT_MS, { clock[0] }, { false }) { _, ms ->
            progress += ms
        }
        assertEquals(Recording.StopReason.LIMIT, r.reason)
        assertEquals(Recording.LIMIT_MS, r.durationMs)
        assertEquals(3600L * 300, r.bytes)
        assertEquals("60:00", Recording.duration(r.durationMs))
        assertEquals(Recording.LIMIT_MS, progress.last())
    }

    @Test fun stopWhenCancelled() {
        val clock = longArrayOf(0)
        var reads = 0
        val r = Recording.copy(Live(clock, 1000), ByteArrayOutputStream(), Recording.LIMIT_MS, { clock[0] }, { reads >= 5 }) { _, _ -> reads++ }
        assertEquals(Recording.StopReason.STOPPED, r.reason)
        assertEquals(5L * 300, r.bytes)
        assertEquals(5000L, r.durationMs)
    }

    @Test fun droppedConnectionKeepsWhatWasRecorded() {
        val audio = frames(3) { adts(300) }
        val input = object : InputStream() {
            var sent = false
            override fun read(): Int = throw UnsupportedOperationException()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (sent) throw IOException("Connection reset")
                sent = true
                System.arraycopy(audio, 0, b, off, audio.size)
                return audio.size
            }
        }
        val out = ByteArrayOutputStream()
        val r = Recording.copy(input, out, Recording.LIMIT_MS, { 0L }, { false })
        assertEquals(Recording.StopReason.ERROR, r.reason)
        assertEquals("Connection reset", r.error?.message)
        assertArrayEquals(audio, out.toByteArray())
    }

    @Test fun labels() {
        assertEquals("00:00", Recording.duration(0))
        assertEquals("12:34", Recording.duration(754_999))
        assertEquals("0 KB", Recording.size(0))
        assertEquals("850 KB", Recording.size(850 * 1024))
        assertEquals("11.2 MB", Recording.size((11.2 * 1024 * 1024).toLong()))
    }

    @Test fun fileName() {
        val at = ZonedDateTime.of(2026, 12, 18, 21, 43, 10, 0, Schedule.IST)
        assertEquals("Suryan 93.5 FM - Iniya Iravu - 2026-12-18 21.43", Recording.fileName("Suryan 93.5 FM", "Iniya Iravu", at))
        assertEquals("Big FM 92.7 - 2026-12-18 21.43", Recording.fileName("Big FM 92.7", null, at))
        assertEquals("A - What - 2026-12-18 21.43", Recording.fileName("A", "What?", at))
    }

    @Test fun parseName() {
        val names = listOf("Radio Mirchi 98.3", "Suryan 93.5 FM", "Big FM 92.7")
        val a = Recording.parseName("Suryan 93.5 FM - Iniya Iravu - 2026-12-18 21.43.mp3", names)
        assertEquals(1, a.station)
        assertEquals("Iniya Iravu", a.show)
        assertEquals(java.time.LocalDateTime.of(2026, 12, 18, 21, 43), a.time)
        val b = Recording.parseName("Big FM 92.7 - 2026-12-18 21.43 (1).aac", names)
        assertEquals(2, b.station)
        assertEquals(null, b.show)
        assertEquals(21, b.time?.hour)
        val c = Recording.parseName("Radio Mirchi 98.3 - 12 to 2 - with Ash - 2026-12-01 12.00.aac", names)
        assertEquals(0, c.station)
        assertEquals("12 to 2 - with Ash", c.show)
        val d = Recording.parseName("something else.aac", names)
        assertEquals(-1, d.station)
        assertEquals("something else", d.show)
        assertEquals(null, d.time)
    }

    @Test fun whenLabel() {
        val today = java.time.LocalDate.of(2026, 12, 18)
        assertEquals("Today, 9:43 PM", Recording.whenLabel(java.time.LocalDateTime.of(2026, 12, 18, 21, 43), today))
        assertEquals("Yesterday, 7:05 AM", Recording.whenLabel(java.time.LocalDateTime.of(2026, 12, 17, 7, 5), today))
        assertEquals("Mon 14 Dec, 12:00 PM", Recording.whenLabel(java.time.LocalDateTime.of(2026, 12, 14, 12, 0), today))
    }
}
