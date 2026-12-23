package com.example.mirchiradio

import kotlin.math.roundToInt

/** The Radio look's dial and knobs, as numbers (kept apart from the drawing so it can be tested). */
object RadioMath {
    /** How far a finger rolls the tuning knob per station (dp). */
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

    /** Whole detents in [travelDp] of turn (toward zero). */
    fun tuneSteps(travelDp: Float): Int = (travelDp / DETENT).toInt()

    /** Which picture of the tuning knob shows it rolled by [travel]; they repeat every [pitch], one rib. */
    fun wheelFrame(travel: Float, pitch: Float, frames: Int): Int = Math.floorMod(Math.floor((travel / pitch * frames).toDouble()).toInt(), frames)

    /** The station [steps] stops along the dial from [current]; stops at the ends. */
    fun step(order: List<Int>, current: Int, steps: Int): Int {
        val at = order.indexOf(current).coerceAtLeast(0)
        return order[(at + steps).coerceIn(0, order.size - 1)]
    }

    fun angleFromVolume(v: Int, max: Int): Float =
        if (max <= 0) -SWEEP / 2 else -SWEEP / 2 + SWEEP * v.coerceIn(0, max) / max

    fun volumeFromAngle(a: Float, max: Int): Int =
        ((a.coerceIn(-SWEEP / 2, SWEEP / 2) + SWEEP / 2) / SWEEP * max).roundToInt().coerceIn(0, max)

    class Fit(val wide: Boolean, val scale: Float)

    /** Which set fits a [w] x [h] screen better, and its scale. The wide one shows more on each key, so it wins when close. */
    fun stageFit(w: Float, h: Float, phoneW: Float, phoneH: Float, wideW: Float, wideH: Float): Fit {
        val phone = minOf(w / phoneW, h / phoneH); val wide = minOf(w / wideW, h / wideH)
        return if (wide * 1.25f >= phone) Fit(true, wide) else Fit(false, phone)
    }

    /** A meter's needle: its [pivot] below the middle of the window, the scale's [radius] from it, and its [swing] each way (degrees). */
    class MeterShape(val pivot: Float, val radius: Float, val swing: Float)

    fun meterShape(w: Float, h: Float): MeterShape {
        val pivot = h * if (w > h * 2.2f) 1.5f else 1.08f
        val radius = pivot - h * 0.36f
        val reach = Math.toDegrees(kotlin.math.asin((w * 0.4f / radius).coerceAtMost(1f).toDouble())).toFloat()
        return MeterShape(pivot, radius, minOf(46f, reach))
    }
}
