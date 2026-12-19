package com.example.mirchiradio

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.ZonedDateTime

class ScheduleChangesTest {
    // As the relay serves them: a correction, a removal, a new show past midnight, and nonsense.
    private val json = """{"changes":[
        {"id":"c-1","at":"2026-12-19T10:00:00Z","station":"big-fm","days":[1,2,3,4,5],"replaces":600,"name":"BIG Madras Café","rj":"RJ V","start":600,"end":690},
        {"id":"c-2","station":"big-fm","days":[7],"replaces":720,"name":"","rj":"","start":null,"end":null},
        {"id":"c-3","station":"big-fm","days":[6],"replaces":null,"name":"Night Drive","rj":"","start":1410,"end":1500},
        {"station":"bbc","days":[1],"replaces":null,"name":"X","start":0,"end":60},
        {"station":"big-fm","days":[],"replaces":null,"name":"X","start":0,"end":60},
        {"station":"big-fm","days":[8],"replaces":null,"name":"X","start":0,"end":60},
        {"station":"big-fm","days":[1],"replaces":null,"name":"X","start":60,"end":60},
        {"station":"big-fm","days":[1],"replaces":null,"name":""},
        "not a change"
    ]}"""

    @After fun reset() = Schedule.use(emptyList())

    @Test fun parse() {
        val c = ScheduleChanges.parse(json)
        assertEquals(3, c.size)
        assertEquals(ScheduleChanges.Change("big-fm", (MONDAY..FRIDAY), 600, "BIG Madras Café", "RJ V", 600, 690), c[0])
        assertEquals(ScheduleChanges.Change("big-fm", setOf(SUNDAY), 720, "", "", 0, 0), c[1])
        assertEquals(ScheduleChanges.Change("big-fm", setOf(SATURDAY), null, "Night Drive", "", 1410, 1500), c[2])
        assertTrue(ScheduleChanges.parse("not json").isEmpty())
        assertTrue(ScheduleChanges.parse("""{"changes":[]}""").isEmpty())
    }

    @Test fun applied() {
        Schedule.use(ScheduleChanges.parse(json))
        val fri = Schedule.daySchedule("big-fm", FRIDAY)
        assertEquals(1, fri.count { it.name == "BIG Madras Café" })
        assertEquals(690, fri.first { it.name == "BIG Madras Café" }.end)
        assertFalse(Schedule.daySchedule("big-fm", SUNDAY).any { it.name == "Time Pass" })
        // Night Drive started Saturday 11:30 PM: on air at 12:30 AM Sunday.
        assertEquals("Night Drive", Schedule.current("big-fm", ZonedDateTime.of(2026, 12, 13, 0, 30, 0, 0, Schedule.IST))?.name)
        // Untouched: other days and stations, and the built-in schedule itself.
        assertTrue(Schedule.daySchedule("big-fm", MONDAY).any { it.name == "BIG Madras Café" && it.end == 690 })
        assertTrue(Schedule.base["big-fm"]!!.any { it.name == "Time Pass" })
        Schedule.use(emptyList())
        assertTrue(Schedule.daySchedule("big-fm", SUNDAY).any { it.name == "Time Pass" })
    }

    @Test fun addedAtAListedStart() {
        // Night Drive added for Saturdays 7 PM - 12 AM, where Club Mirchi is listed.
        Schedule.use(listOf(ScheduleChanges.Change("radio-mirchi", setOf(SATURDAY), null, "Night Drive", "", 1140, 1440)))
        assertEquals(listOf("Night Drive"), Schedule.daySchedule("radio-mirchi", SATURDAY).filter { it.start == 1140 }.map { it.name })
        assertEquals("Night Drive", Schedule.current("radio-mirchi", ZonedDateTime.of(2026, 12, 19, 20, 0, 0, 0, Schedule.IST))?.name)
        assertEquals("Club Mirchi", Schedule.current("radio-mirchi", ZonedDateTime.of(2026, 12, 18, 20, 0, 0, 0, Schedule.IST))?.name)
        Schedule.use(emptyList())
    }

    private operator fun java.time.DayOfWeek.rangeTo(o: java.time.DayOfWeek) =
        java.time.DayOfWeek.values().filter { it.value in value..o.value }.toSet()
}
