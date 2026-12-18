package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.ZonedDateTime

class ScheduleTest {
    // 2026-12-07 is a Monday.
    private fun ist(day: Int, h: Int, m: Int = 0) =
        ZonedDateTime.of(2026, 12, day, h, m, 0, 0, Schedule.IST)

    @Test fun mirchiMorning() {
        assertEquals("Hello Chennai", Schedule.current("radio-mirchi", ist(7, 8, 30))?.name)
        assertEquals("12 to 2 with Mirchi Ash", Schedule.current("radio-mirchi", ist(7, 12, 0))?.name)
    }

    @Test fun mirchiLateNightIsEveningNotMorning() {
        assertEquals("The Late Night Show", Schedule.current("radio-mirchi", ist(7, 22)).let { it?.name })
        assertEquals("Hello Chennai", Schedule.current("radio-mirchi", ist(7, 9, 30))?.name)
    }

    @Test fun fridayOverlapLaterShowWins() {
        // Fri 11 Dec: Semma Evening 5-9 PM vs Club Mirchi from 7 PM.
        assertEquals("Semma Evening", Schedule.current("radio-mirchi", ist(11, 18))?.name)
        assertEquals("Club Mirchi", Schedule.current("radio-mirchi", ist(11, 20))?.name)
        assertEquals("Chennai 360", Schedule.current("suryan-fm", ist(7, 17, 30))?.name)
        assertEquals("Dishyum Dishyum", Schedule.current("suryan-fm", ist(7, 16))?.name)
    }

    @Test fun gapsAndSunday() {
        assertNull(Schedule.current("suryan-fm", ist(7, 20)))      // Mon 8 PM gap
        assertNull(Schedule.current("radio-mirchi", ist(13, 10)))  // Sunday
        assertNull(Schedule.current("radio-mirchi", ist(7, 3)))    // night
    }

    @Test fun phoneTimeZoneDoesNotMatter() {
        val londonEarly = ist(7, 8, 30).withZoneSameInstant(java.time.ZoneId.of("Europe/London"))
        assertEquals("Hello Chennai", Schedule.current("radio-mirchi", londonEarly)?.name)
    }

    @Test fun nextLabels() {
        assertEquals("Next: Blade No. 1 at 9:00 AM", Schedule.nextLabel("suryan-fm", ist(7, 8, 15)))
        // Sat 12 Dec 11 PM: Mirchi's next is Monday 7 AM (Sunday has none).
        assertEquals("Next: Hello Chennai Mon at 7:00 AM", Schedule.nextLabel("radio-mirchi", ist(12, 23)))
        assertEquals("Next: Degree Kaapi Show tomorrow at 7:00 AM", Schedule.nextLabel("suryan-fm", ist(7, 22)))
    }

    @Test fun showsPastMidnight() {
        // Hello FM Raakozhi 11 PM - 2 AM daily; Radio City Love Guru 9 PM - 1 AM Mon-Sat.
        assertEquals("Raakozhi", Schedule.current("hello-fm", ist(7, 23, 30))?.name)
        assertEquals("Raakozhi", Schedule.current("hello-fm", ist(8, 1, 30))?.name)   // Tue 1:30 AM
        assertNull(Schedule.current("hello-fm", ist(8, 2, 0)))
        assertEquals("Love Guru", Schedule.current("radio-city", ist(8, 0, 30))?.name)
        // Love Guru doesn't start Sunday, so Mon 12:30 AM (after Sunday) is empty...
        assertNull(Schedule.current("radio-city", ist(7, 0, 30)))
        // ...but Sun 12:30 AM follows Saturday's show.
        assertEquals("Love Guru", Schedule.current("radio-city", ist(13, 0, 30))?.name)
    }

    @Test fun newStations() {
        assertEquals("BIG Madras Café", Schedule.current("big-fm", ist(7, 11))?.name)
        assertEquals("Ulley Veliye", Schedule.current("big-fm", ist(7, 12, 30))?.name)
        assertEquals("BIG Unplugged", Schedule.current("big-fm", ist(13, 21))?.name)  // Sunday
        assertEquals("Radio City Top 25", Schedule.current("radio-city", ist(12, 19))?.name) // Saturday
        assertEquals("Freedom Hour", Schedule.current("radio-city", ist(12, 17, 15))?.name)
        assertEquals("Aathi Soodi", Schedule.current("hello-fm", ist(13, 6))?.name)
    }

    @Test fun progressAndEnd() {
        val diary = Schedule.current("hello-fm", ist(7, 22))!!
        assertEquals("Diary", diary.name)
        assertEquals(0.5f, Schedule.progress(diary, ist(7, 22)), 0.001f)
        assertEquals("till 11:00 PM", Schedule.endLabel(diary))
        // Raakozhi runs 11 PM - 2 AM: 12:30 AM is halfway.
        val late = Schedule.current("hello-fm", ist(8, 0, 30))!!
        assertEquals("Raakozhi", late.name)
        assertEquals(0.5f, Schedule.progress(late, ist(8, 0, 30)), 0.001f)
        assertEquals(0f, Schedule.progress(late, ist(7, 23)), 0.001f)
        assertEquals("till 2:00 AM", Schedule.endLabel(late))
        val club = Schedule.current("radio-mirchi", ist(11, 21, 30))!!
        assertEquals("till 12:00 AM", Schedule.endLabel(club))
    }
}
