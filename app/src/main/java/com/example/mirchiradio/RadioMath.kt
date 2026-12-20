package com.example.mirchiradio

import kotlin.math.roundToInt

/** The Radio look's dial and knobs, as numbers (kept apart from the drawing so it can be tested). */
object RadioMath {
    /** Degrees of turn on the tuning knob per station. */
    const val DETENT = 40f
    /** How far the volume knob turns, end to end (-135° to +135°). */
    const val SWEEP = 270f

    /** The station's frequency: the last number in its name ("Suryan 93.5 FM" → 93.5). */
    fun frequency(title: String): Float? =
        Regex("""\d+(\.\d+)?""").findAll(title).lastOrNull()?.value?.toFloatOrNull()

    /** Station indexes in dial order, lowest frequency first. */
    fun dialOrder(titles: List<String>): List<Int> =
        titles.indices.sortedBy { frequency(titles[it]) ?: Float.MAX_VALUE }

    /** Where stop [slot] sits across the scale (0..1); the stops are evenly spaced. */
    fun stopFraction(slot: Int, count: Int): Float = (slot + 1f) / (count + 1f)

    /** Whole detents in [totalDegrees] of turn (toward zero). */
    fun tuneSteps(totalDegrees: Float): Int = (totalDegrees / DETENT).toInt()

    /** The station [steps] stops along the dial from [current]; stops at the ends. */
    fun step(order: List<Int>, current: Int, steps: Int): Int {
        val at = order.indexOf(current).coerceAtLeast(0)
        return order[(at + steps).coerceIn(0, order.size - 1)]
    }

    fun angleFromVolume(v: Int, max: Int): Float =
        if (max <= 0) -SWEEP / 2 else -SWEEP / 2 + SWEEP * v.coerceIn(0, max) / max

    fun volumeFromAngle(a: Float, max: Int): Int =
        ((a.coerceIn(-SWEEP / 2, SWEEP / 2) + SWEEP / 2) / SWEEP * max).roundToInt().coerceIn(0, max)
}
