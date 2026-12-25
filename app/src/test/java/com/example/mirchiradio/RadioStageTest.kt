package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RadioStageTest {
    private val forms = StageForm.parse(File("src/main/res/raw/radio_stage.json").readText())

    @Test fun `upright screens get the tall set and sideways ones the wide set, whole`() {
        val (phone, wide) = forms
        val cases = listOf(Triple(411f, 840f, false), Triple(360f, 592f, false), Triple(844f, 390f, true),
            Triple(1280f, 752f, true), Triple(768f, 1024f, false), Triple(1024f, 768f, true),
            Triple(800f, 1280f, false), Triple(1920f, 1080f, true), Triple(640f, 360f, true), Triple(411f, 400f, false))
        for ((w, h, expected) in cases) {
            val f = RadioMath.stageFit(w, h, phone.w, phone.h, wide.w, wide.h)
            assertEquals("$w x $h", expected, f.wide)
            val s = if (f.wide) wide else phone
            assertTrue(s.w * f.scale <= w + 0.01f && s.h * f.scale <= h + 0.01f)
        }
    }

    @Test fun `every part is on the picture`() {
        for (f in forms) {
            val all = listOf(f.plateName, f.clock, f.lamp, f.cog, f.tag, f.dial, f.display, f.logo, f.screen, f.play, f.sleep, f.sleepCap, f.timer, f.timerCap, f.wheel, f.wheelHit, f.tuneMark, f.knob, f.knobCap, f.volumeText) +
                f.meters + f.playFace + f.sleepFace + f.switches.flatMap { listOf(it.box, it.art, it.label) } + f.keys.flatMap { k -> listOf(k.box, k.button) + (k.row?.let { listOf(it.logo, it.title, it.show, it.till) } ?: emptyList()) } + f.heads.map { it.box }
            for (b in all) assertTrue("${f.name} $b", b.w > 0 && b.h > 0 && b.x >= 0 && b.y >= 0 && b.right <= f.w && b.bottom <= f.h)
        }
    }

    @Test fun `there is a key for every station and a switch for every action`() {
        for (f in forms) {
            assertEquals(Stations.all.size, f.keys.size)
            assertEquals(listOf("SCHEDULE", "CAST", "SHARE", "WRONG"), f.switches.map { it.name })
        }
    }

    @Test fun `controls don't share space`() {
        for (f in forms) {
            val hit = listOf(f.cog, f.dial, f.knob, f.wheelHit, f.sleep, f.play) + f.switches.map { it.box } + f.keys.map { it.box }
            for (i in hit.indices) for (j in 0 until i) {
                val a = hit[i]; val b = hit[j]
                val across = minOf(a.right, b.right) - maxOf(a.x, b.x); val down = minOf(a.bottom, b.bottom) - maxOf(a.y, b.y)
                assertTrue("${f.name} $a $b", across <= 3f || down <= 3f)
            }
        }
    }

    @Test fun `the tuning knob and its mark are inside the area that rolls it`() {
        for (f in forms) for (b in listOf(f.wheel, f.tuneMark))
            assertTrue("${f.name} $b", b.x >= f.wheelHit.x && b.y >= f.wheelHit.y && b.right <= f.wheelHit.right + 0.1f && b.bottom <= f.wheelHit.bottom)
    }

    @Test fun `the logo and the show sit side by side on the display`() {
        for (f in forms) {
            assertTrue(f.logo.right < f.screen.x)
            for (b in listOf(f.logo, f.screen)) assertTrue("${f.name} $b", b.x >= f.display.x && b.y >= f.display.y && b.right <= f.display.right + 0.1f && b.bottom <= f.display.bottom + 0.1f)
        }
    }

    @Test fun `a meter's scale stays in its window`() {
        for (m in forms.flatMap { it.meters }) {
            val s = RadioMath.meterShape(m.w, m.h); val a = Math.toRadians(s.swing.toDouble())
            assertTrue(Math.sin(a) * s.radius <= m.w * 0.41 && s.pivot - Math.cos(a) * s.radius < m.h)
        }
    }

    @Test fun `the phone's station buttons are one row, without names`() {
        val keys = forms[0].keys
        assertTrue(keys.all { it.row == null && it.button.y == keys[0].button.y })
        for ((a, b) in keys.zipWithNext()) assertTrue(a.button.right < b.button.x)
    }

    @Test fun `on the wide set a station's button, logo and lettering sit apart on its own row`() {
        for (f in forms.filter { it.wide }) for (k in f.keys) {
            val r = k.row!!
            assertTrue(k.button.right < r.logo.x && r.logo.right < r.title.x && r.title.right < r.till.x && r.show.right < r.till.x)
            for (b in listOf(k.button, r.logo, r.title, r.show, r.till)) assertTrue("${f.name} $b", b.x >= k.box.x && b.right <= k.box.right && b.y >= k.box.y - 2 && b.bottom <= k.box.bottom + 2)
        }
    }
}
