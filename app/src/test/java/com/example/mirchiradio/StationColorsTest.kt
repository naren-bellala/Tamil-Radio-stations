package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StationColorsTest {
    private fun lum(argb: Int): Double {
        fun lin(c: Int): Double { val v = c / 255.0; return if (v <= 0.03928) v / 12.92 else Math.pow((v + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(argb shr 16 and 0xFF) + 0.7152 * lin(argb shr 8 and 0xFF) + 0.0722 * lin(argb and 0xFF)
    }
    /** WCAG contrast of white text on this colour. */
    private fun contrastWithWhite(argb: Int) = 1.05 / (lum(argb) + 0.05)

    @Test fun hslRoundTrip() {
        for (rgb in listOf(0xD32F2F, 0xFFD600, 0x1565C0, 0x0D1B5E, 0x808080, 0xFFFFFF, 0x000000)) {
            val (h, s, l) = StationColors.toHsl(rgb)
            assertEquals(Integer.toHexString(rgb), rgb, StationColors.fromHsl(h, s, l))
        }
    }

    @Test fun keepsTheHue() {
        val (hRed) = StationColors.toHsl(StationColors.shade(0xD32F2F, 0.3f) and 0xFFFFFF)
        assertTrue("red stays red: $hRed", hRed < 10f || hRed > 350f)
        val (hBlue) = StationColors.toHsl(StationColors.shade(0x1565C0, 0.3f) and 0xFFFFFF)
        assertTrue("blue stays blue: $hBlue", hBlue in 200f..225f)
    }

    @Test fun whiteTextIsReadableForEveryLogoColour() {
        // Red (Mirchi), yellow (Suryan, Radio City), blue (Big FM), navy (Hello FM), and extremes.
        for (rgb in listOf(0xB71C1C, 0xFFD600, 0xFFC107, 0x1565C0, 0x0D1B5E, 0x00E676, 0xFFFFFF)) {
            val (top, bottom) = StationColors.gradientFor(rgb).let { it[0] to it[1] }
            assertTrue("top of ${Integer.toHexString(rgb)}: ${contrastWithWhite(top)}", contrastWithWhite(top) >= 4.5)
            assertTrue(contrastWithWhite(bottom) >= 4.5)
            assertEquals(0xFF, top ushr 24)   // opaque
        }
    }
}
