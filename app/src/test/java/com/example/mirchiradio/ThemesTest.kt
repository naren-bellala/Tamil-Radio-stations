package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Test

class ThemesTest {
    @Test fun listHasModernThenRadio() {
        assertEquals(listOf("modern", "radio"), Themes.all.map { it.id })
        assertEquals(listOf("Modern", "Radio"), Themes.all.map { it.label })
    }

    @Test fun byIdFindsEach() {
        assertEquals(Themes.RADIO, Themes.byId("radio"))
        assertEquals(Themes.MODERN, Themes.byId("modern"))
    }

    @Test fun unknownOrMissingFallsBackToModern() {
        assertEquals(Themes.MODERN, Themes.byId(null))
        assertEquals(Themes.MODERN, Themes.byId(""))
        assertEquals(Themes.MODERN, Themes.byId("neon"))
    }

    @Test fun idsAreUnique() {
        assertEquals(Themes.all.size, Themes.all.map { it.id }.toSet().size)
    }
}
