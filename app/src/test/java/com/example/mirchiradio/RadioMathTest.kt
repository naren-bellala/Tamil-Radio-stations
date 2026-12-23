package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioMathTest {
    private val order = RadioMath.dialOrder(Stations.all.map { it.title })

    @Test fun frequencyFromTitle() {
        assertEquals(98.3f, RadioMath.frequency("Radio Mirchi 98.3")!!, 0.001f)
        assertEquals(93.5f, RadioMath.frequency("Suryan 93.5 FM")!!, 0.001f)
        assertNull(RadioMath.frequency("x"))
    }

    @Test fun dialIsInFrequencyOrder() {
        // App order: Mirchi, Suryan, City, Big, Hello → dial: City, Big, Suryan, Mirchi, Hello.
        assertEquals(listOf(2, 3, 1, 0, 4), order)
    }

    @Test fun stopsEvenlySpaced() {
        assertEquals(1 / 6f, RadioMath.stopFraction(0, 5), 0.0001f)
        assertEquals(5 / 6f, RadioMath.stopFraction(4, 5), 0.0001f)
    }

    @Test fun tuningDetents() {
        assertEquals(0, RadioMath.tuneSteps(39f))
        assertEquals(2, RadioMath.tuneSteps(80f))
        assertEquals(-1, RadioMath.tuneSteps(-41f))
    }

    @Test fun stepAlongTheDialWithoutWrapping() {
        assertEquals(2, RadioMath.step(order, 3, -1))   // Big → City
        assertEquals(2, RadioMath.step(order, 2, -1))   // City is the first stop
        assertEquals(4, RadioMath.step(order, 4, 1))    // Hello is the last
        assertEquals(0, RadioMath.step(order, 1, 1))    // Suryan → Mirchi
        assertEquals(4, RadioMath.step(order, 2, 9))
    }

    @Test fun volumeRoundTrips() {
        for (max in listOf(15, 100)) for (v in 0..max)
            assertEquals(v, RadioMath.volumeFromAngle(RadioMath.angleFromVolume(v, max), max))
        assertEquals(-135f, RadioMath.angleFromVolume(0, 15), 0.001f)
        assertEquals(135f, RadioMath.angleFromVolume(15, 15), 0.001f)
        assertEquals(0, RadioMath.volumeFromAngle(-500f, 15))
        assertEquals(15, RadioMath.volumeFromAngle(500f, 15))
    }

    @Test fun `the tuning knob's pictures repeat every rib, both ways`() {
        assertEquals(listOf(0, 1, 5, 0), listOf(0f, 1.5f, 5.5f, 6f).map { RadioMath.wheelFrame(it, 6f, 6) })
        assertEquals(5, RadioMath.wheelFrame(-0.5f, 6f, 6))
    }
}
