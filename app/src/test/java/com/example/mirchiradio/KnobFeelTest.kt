package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KnobFeelTest {
    @Test fun `each volume step is a tick, and between steps there's nothing`() {
        assertEquals(KnobFeel.Kind.TICK, KnobFeel.volume(0f, 10f, stepped = true))
        assertNull(KnobFeel.volume(0f, 2f, stepped = false))
    }

    @Test fun `the ends bump once, not for as long as the finger keeps pushing`() {
        assertEquals(KnobFeel.Kind.STOP, KnobFeel.volume(130f, 135f, stepped = false))
        assertEquals(KnobFeel.Kind.STOP, KnobFeel.volume(-130f, -135f, stepped = true))
        assertNull(KnobFeel.volume(135f, 135f, stepped = false))
        assertNull(KnobFeel.volume(135f, 132f, stepped = false))
    }
}
