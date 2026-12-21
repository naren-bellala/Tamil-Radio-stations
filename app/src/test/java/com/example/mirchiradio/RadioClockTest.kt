package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioClockTest {
    @Test fun indiaTimeByDefault() {
        assertEquals(RadioClock.Zone.INDIA, RadioClock.byId(null))
        assertEquals(RadioClock.Zone.INDIA, RadioClock.byId("mars"))
    }

    @Test fun findsEach() {
        assertEquals(RadioClock.Zone.LOCAL, RadioClock.byId("local"))
        assertEquals(RadioClock.Zone.INDIA, RadioClock.byId("india"))
    }

    @Test fun zones() {
        assertEquals("Asia/Kolkata", RadioClock.Zone.INDIA.timeZone)
        assertNull(RadioClock.Zone.LOCAL.timeZone)
        assertEquals(listOf("India time", "Your local time"), RadioClock.Zone.values().map { it.label })
    }
}
