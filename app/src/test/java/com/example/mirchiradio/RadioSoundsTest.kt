package com.example.mirchiradio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RadioSoundsTest {
    @Test fun everySoundIsShortQuietAndEndsSilently() {
        for (kind in RadioSounds.Kind.values()) {
            val s = RadioSounds.synth(kind)
            assertTrue("$kind length ${s.size}", s.size in 100..(RadioSounds.RATE / 10))   // under 0.1 s
            val peak = s.maxOf { abs(it.toInt()) }
            assertTrue("$kind too loud: $peak", peak <= Short.MAX_VALUE * 0.6)
            assertTrue("$kind silent", peak > Short.MAX_VALUE * 0.05)
            // Fades out: no click at the end.
            assertTrue("$kind ends at ${s.last()}", abs(s.last().toInt()) < Short.MAX_VALUE * 0.01)
        }
    }

    @Test fun sameSoundEveryTime() {
        assertArrayEquals(RadioSounds.synth(RadioSounds.Kind.CLACK), RadioSounds.synth(RadioSounds.Kind.CLACK))
    }

    @Test fun wavHeader() {
        val pcm = shortArrayOf(1, -2, 3)
        val wav = RadioSounds.wav(pcm)
        assertEquals(44 + 6, wav.size)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals("data", String(wav, 36, 4))
        fun le32(at: Int) = (wav[at].toInt() and 255) or ((wav[at + 1].toInt() and 255) shl 8) or
            ((wav[at + 2].toInt() and 255) shl 16) or ((wav[at + 3].toInt() and 255) shl 24)
        assertEquals(36 + 6, le32(4))
        assertEquals(RadioSounds.RATE, le32(24))
        assertEquals(6, le32(40))
        assertEquals(1.toByte(), wav[44]); assertEquals((-2).toByte(), wav[46])
    }

    @Test fun volumeTicksEveryFewSteps() {
        // Phone volume (0-15): every step ticks.
        assertTrue(RadioSounds.volumeTick(4, 5, 15))
        // Speaker volume (0-100): a tick every 6 steps, so a fast turn doesn't buzz.
        assertFalse(RadioSounds.volumeTick(1, 2, 100))
        assertTrue(RadioSounds.volumeTick(5, 6, 100))
        assertTrue(RadioSounds.volumeTick(7, 5, 100))
        assertFalse(RadioSounds.volumeTick(5, 5, 15))
    }

    @Test fun onByDefault() {
        assertTrue(RadioSounds.shouldPlay())
    }

    @Test fun offMeansSilent() {
        try {
            RadioSounds.enabledForTest(false)
            assertFalse(RadioSounds.shouldPlay())
        } finally {
            RadioSounds.enabledForTest(true)
        }
    }
}
