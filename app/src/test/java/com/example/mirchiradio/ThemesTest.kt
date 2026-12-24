package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Test

class ThemesTest {
    @Test fun listHasModernThenRadio() {
        assertEquals(listOf("modern", "radio"), Themes.all.map { it.id })
        assertEquals(listOf("Modern", "Radio"), Themes.all.map { it.label })
    }

    @Test fun aSavedThemeIsKept() {
        for (updated in listOf(true, false)) {
            assertEquals(Themes.RADIO, Themes.toOpen("radio", updated))
            assertEquals(Themes.MODERN, Themes.toOpen("modern", updated))
        }
    }

    @Test fun aNewInstallOpensInRadio() = assertEquals(Themes.RADIO, Themes.toOpen(null, updated = false))

    @Test fun anUpdateFromBeforeThemesStaysModern() = assertEquals(Themes.MODERN, Themes.toOpen(null, updated = true))

    @Test fun anUnknownThemeFallsBackToTheDefault() = assertEquals(Themes.DEFAULT, Themes.toOpen("neon", updated = true))

    @Test fun idsAreUnique() {
        assertEquals(Themes.all.size, Themes.all.map { it.id }.toSet().size)
    }
}
