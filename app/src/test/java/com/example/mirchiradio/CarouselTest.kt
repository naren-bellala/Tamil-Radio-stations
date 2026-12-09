package com.example.mirchiradio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarouselTest {
    @Test fun middleIsSharpSidesSmallerDimmerBlurred() {
        val mid = Carousel.look(0f)
        assertEquals(1f, mid.scale, 0f); assertEquals(1f, mid.alpha, 0f); assertEquals(0f, mid.blur, 0f)
        val side = Carousel.look(1f)
        assertEquals(0.72f, side.scale, 1e-6f); assertEquals(0.55f, side.alpha, 1e-6f); assertEquals(4f, side.blur, 0f)
        assertEquals(Carousel.look(-1f), side)
        // Halfway through a drag, both are half in focus.
        assertEquals(2f, Carousel.look(0.5f).blur, 1e-6f)
        // The outer slides fade out as they leave.
        assertEquals(0f, Carousel.look(2f).alpha, 1e-6f)
        assertTrue(Carousel.look(1.5f).alpha < side.alpha)
    }

    @Test fun releasePastAThirdChangesStation() {
        assertEquals(1, Carousel.decide(-0.4f, 0f))   // dragged left: next
        assertEquals(-1, Carousel.decide(0.4f, 0f))   // dragged right: previous
        assertEquals(0, Carousel.decide(-0.3f, 0f))   // not far enough: back
        assertEquals(0, Carousel.decide(0f, 0f))
    }

    @Test fun quickFlickChangesStationEvenIfShort() {
        assertEquals(1, Carousel.decide(-0.15f, -900f))
        assertEquals(-1, Carousel.decide(0.15f, 900f))
        assertEquals(0, Carousel.decide(-0.15f, 900f))  // flicked back the other way
        assertEquals(0, Carousel.decide(-0.05f, -900f)) // barely moved
    }

    @Test fun tapOnASideLogo() {
        assertEquals(1, Carousel.tapSide(150f, 100f))
        assertEquals(-1, Carousel.tapSide(-150f, 100f))
        assertEquals(0, Carousel.tapSide(40f, 100f))
    }
}
