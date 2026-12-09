package com.example.mirchiradio

import android.graphics.Bitmap
import androidx.palette.graphics.Palette

/**
 * Background colours taken from artwork: the logo's main colour (or its most
 * vivid one, if the main colour is near white/black/grey), darkened into a
 * top-to-bottom gradient that white text stays readable on.
 */
object StationColors {

    /** The artwork's primary colour as 0xRRGGBB. */
    fun primaryOf(art: Bitmap): Int {
        val p = Palette.from(art).maximumColorCount(16).generate()
        val dominant = p.dominantSwatch
        val usable = dominant?.takeIf { it.hsl[1] >= 0.15f && it.hsl[2] in 0.08f..0.92f }
        val swatch = usable ?: p.vibrantSwatch ?: p.darkVibrantSwatch ?: dominant
        return (swatch?.rgb ?: DEFAULT) and 0xFFFFFF
    }

    /** Top and bottom colours (opaque ARGB) of the background gradient. */
    fun gradientFor(rgb: Int): IntArray = intArrayOf(
        shade(rgb, lightness = 0.27f),
        shade(rgb, lightness = 0.09f),
    )

    /** Same colour, fixed lightness, saturation capped so it isn't garish. Opaque ARGB. */
    fun shade(rgb: Int, lightness: Float, maxSaturation: Float = 0.80f): Int {
        val (h, s, _) = toHsl(rgb)
        return 0xFF000000.toInt() or fromHsl(h, minOf(s, maxSaturation), lightness)
    }

    /** The original background colour, used until artwork is loaded. */
    const val DEFAULT = 0x8E1B1B

    // Plain HSL maths (kept free of Android classes so it can be unit-tested).
    fun toHsl(rgb: Int): Triple<Float, Float, Float> {
        val r = (rgb shr 16 and 0xFF) / 255f
        val g = (rgb shr 8 and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val l = (max + min) / 2f
        if (max == min) return Triple(0f, 0f, l)
        val d = max - min
        val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
        val h = when (max) {
            r -> ((g - b) / d + (if (g < b) 6f else 0f))
            g -> ((b - r) / d + 2f)
            else -> ((r - g) / d + 4f)
        } * 60f
        return Triple(h, s, l)
    }

    fun fromHsl(h: Float, s: Float, l: Float): Int {
        val c = (1f - Math.abs(2f * l - 1f)) * s
        val x = c * (1f - Math.abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r, g, b) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun ch(v: Float) = Math.round((v + m) * 255f).coerceIn(0, 255)
        return (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}
