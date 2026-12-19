package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportsTest {
    @Test fun showNameMustBeGiven() {
        assertTrue(Reports.problem("") != null)
        assertTrue(Reports.problem("  x ") != null)
        assertTrue(Reports.problem("a".repeat(81)) != null)
        assertNull(Reports.problem("Hello Chennai"))
    }

    @Test fun payloadIsTheJsonTheRelayExpects() {
        assertEquals(
            """{"station":"suryan-fm","listed":"Kisu Kisu Geetha · RJ Navalakshmi","suggested":"Hello Chennai","rj":"RJ Ram","note":"","app":"android"}""",
            Reports.payload("suryan-fm", "Kisu Kisu Geetha · RJ Navalakshmi", "  Hello Chennai ", " RJ Ram", ""),
        )
        assertEquals("""{"station":"big-fm","listed":"","suggested":"X Y","rj":"","note":"","app":"android"}""",
            Reports.payload("big-fm", null, "X Y", "", ""))
    }

    @Test fun quotesAreEscaped() {
        assertEquals(""""say \"hi\" \\ there\nok"""", Reports.quote("say \"hi\" \\ there\nok"))
        assertEquals("\"\\u0001தமிழ்\"", Reports.quote("\u0001தமிழ்"))
    }

    @Test fun overlongFieldsAreCut() {
        val p = Reports.payload("hello-fm", null, "s".repeat(100), "r".repeat(100), "n".repeat(300))
        assertTrue(p.contains("\"" + "s".repeat(80) + "\"") && !p.contains("s".repeat(81)))
        assertTrue(p.contains("\"" + "n".repeat(200) + "\"") && !p.contains("n".repeat(201)))
    }

    @Test fun messages() {
        assertEquals("Thanks! Sent for review.", Reports.outcome(201))
        assertTrue(Reports.outcome(-1).contains("connection"))
        assertTrue(Reports.outcome(429).contains("later"))
    }

    @Test fun scheduleCorrections() {
        assertEquals(
            """{"station":"big-fm","listed":"Hello Thamizhaa · RJ Balaji","suggested":"Hello Thamizhaa","rj":"RJ Balaji","note":"","app":"android",""" +
                """"kind":"edit","slot":{"day":5,"start":420,"end":600},"change":{"day":5,"start":420,"end":540}}""",
            Reports.payload("big-fm", "Hello Thamizhaa · RJ Balaji", "Hello Thamizhaa", "RJ Balaji", "",
                Reports.Kind.EDIT, Reports.Slot(5, 420, 600), Reports.Slot(5, 420, 540)),
        )
        assertEquals(
            """{"station":"hello-fm","listed":"","suggested":"Night Drive","rj":"","note":"","app":"android",""" +
                """"kind":"add","change":{"day":6,"start":1380,"end":1560}}""",
            Reports.payload("hello-fm", null, "Night Drive", "", "", Reports.Kind.ADD, change = Reports.Slot(6, 1380, 1560)),
        )
    }

    @Test fun times() {
        assertEquals(Reports.Slot(1, 420, 540), Reports.times(1, 420, 540))
        assertEquals(Reports.Slot(6, 1380, 1560), Reports.times(6, 1380, 120))  // ends after midnight
        assertEquals(Reports.Slot(3, 1380, 1440), Reports.times(3, 1380, 0))  // ends at midnight
        assertEquals(Reports.Slot(3, 1380, 1560), Reports.times(3, 1380, 1560))  // already past 1440
        assertNull(Reports.times(2, 600, 600))
    }
}
