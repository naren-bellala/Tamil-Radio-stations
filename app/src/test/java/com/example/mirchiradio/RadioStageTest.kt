package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RadioStageTest {
    private val forms = StageForm.parse(File("src/main/res/raw/radio_stage.json").readText())

    @Test fun `the set that reads larger is shown, whole`() {
        val (phone, wide) = forms
        val cases = listOf(Triple(411f, 840f, false), Triple(360f, 592f, false), Triple(844f, 390f, true),
            Triple(1280f, 752f, true), Triple(768f, 1024f, false), Triple(1024f, 768f, true))
        for ((w, h, expected) in cases) {
            val f = RadioMath.stageFit(w, h, phone.w, phone.h, wide.w, wide.h)
            assertEquals("$w x $h", expected, f.wide)
            val s = if (f.wide) wide else phone
            assertTrue(s.w * f.scale <= w + 0.01f && s.h * f.scale <= h + 0.01f)
        }
    }

    @Test fun `every part is on the picture`() {
        for (f in forms) {
            val all = listOf(f.plateName, f.clock, f.lamp, f.cog, f.tag, f.dial, f.logo, f.screen, f.play, f.rec, f.recDot, f.wheel, f.knob, f.knobCap, f.volumeCap) +
                f.meters + f.playFace + f.switches.flatMap { listOf(it.box, it.art, it.label) } + f.keys.flatMap { listOf(it.box) + it.logo + it.text }
            for (b in all) assertTrue("${f.name} $b", b.w > 0 && b.h > 0 && b.x >= 0 && b.y >= 0 && b.right <= f.w && b.bottom <= f.h)
        }
    }

    @Test fun `there is a key for every station and a switch for every action`() {
        for (f in forms) {
            assertEquals(Stations.all.size, f.keys.size)
            assertEquals(listOf("SCHEDULE", "TAPES", "SLEEP", "CAST", "SHARE", "WRONG"), f.switches.map { it.name })
        }
    }

    @Test fun `controls don't share space`() {
        for (f in forms) {
            val hit = listOf(f.cog, f.dial, f.knob, f.wheel, f.rec) + f.switches.map { it.box } + f.keys.map { it.box }
            for (i in hit.indices) for (j in 0 until i) {
                val a = hit[i]; val b = hit[j]
                val across = minOf(a.right, b.right) - maxOf(a.x, b.x); val down = minOf(a.bottom, b.bottom) - maxOf(a.y, b.y)
                assertTrue("${f.name} $a $b", across <= 3f || down <= 3f)
            }
        }
    }

    @Test fun `a meter's scale stays in its window`() {
        for (m in forms.flatMap { it.meters }) {
            val s = RadioMath.meterShape(m.w, m.h); val a = Math.toRadians(s.swing.toDouble())
            assertTrue(Math.sin(a) * s.radius <= m.w * 0.41 && s.pivot - Math.cos(a) * s.radius < m.h)
        }
    }

    @Test fun `the wheel's pictures repeat every rib`() {
        assertEquals(listOf(0, 1, 2, 3, 4, 0), listOf(0f, 1.1f, 2.1f, 3.1f, 4.1f, 5f).map { RadioMath.wheelFrame(it, 5f, 5) })
        assertEquals(4, RadioMath.wheelFrame(-0.5f, 5f, 5))
        assertEquals(RadioMath.wheelFrame(2.5f, 5f, 5), RadioMath.wheelFrame(-497.5f, 5f, 5))
    }
}
