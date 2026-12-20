package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class CrashTest {
    @Test fun keepsTheLastFortyActions() {
        repeat(45) { Crash.note("step $it") }
        val lines = Crash.recent().lines()
        assertEquals(40, lines.size)
        assertTrue(lines.first().endsWith(" step 5"))
        assertTrue(lines.last().endsWith(" step 44"))
        assertTrue(Regex("""\d\d:\d\d:\d\d step 44""").matches(lines.last()))
    }

    @Test fun reportAsTheRelayTakesIt() {
        val trace = "Thread: main\n" + IllegalStateException("boom").stackTraceToString()
        val r = Crash.report("2.9", "samsung SM-S928B", "15 (35)", "crash", trace, "12:00:00 cast: load", Date(0))
        assertEquals("android", r.getString("app"))
        assertEquals("2.9", r.getString("version"))
        assertEquals("samsung SM-S928B", r.getString("device"))
        assertEquals("crash", r.getString("kind"))
        assertTrue(r.getString("trace").contains("java.lang.IllegalStateException: boom"))
        assertTrue(r.getString("when").startsWith("19") || r.getString("when").startsWith("20"))
        // Long traces are cut to what the relay keeps.
        val long = Crash.report("2.9", "x", "15", "crash", "e".repeat(50_000), "", Date())
        assertEquals(Crash.MAX_TRACE, long.getString("trace").length)
    }
}
