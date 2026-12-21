package com.example.mirchiradio

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * Source rectangles in the supplied 2048 × 1546 radio artwork (drawable-nodpi).
 * Share one texture across the skin. Only the fittings are sampled: all lettering,
 * station art, needles and button states are drawn by the Android controls.
 */
internal object RadioHardware {
    private lateinit var atlas: Bitmap
    private fun load(res: Resources) {
        if (!::atlas.isInitialized) atlas = BitmapFactory.decodeResource(res, R.drawable.radio_hardware)
    }
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mask = Path()

    enum class Part(val src: Rect) {
        KNOB(Rect(1093, 1248, 1249, 1404)),
        RED(Rect(123, 659, 263, 767)),
        AMBER(Rect(123, 822, 263, 930)),
        BLUE(Rect(123, 982, 263, 1090)),
        VIOLET(Rect(123, 1309, 263, 1417)),
        RECORD(Rect(1269, 1055, 1393, 1148)),
        SWITCH(Rect(1307, 1239, 1360, 1292)),
        SCREW(Rect(94, 544, 121, 571)),
        CLOTH(Rect(1517, 1216, 1753, 1436))
    }

    private val tinted = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun draw(res: Resources, c: Canvas, part: Part, target: RectF, radius: Float, filter: ColorFilter? = null) {
        load(res)
        mask.rewind()
        mask.addRoundRect(target, radius, radius, Path.Direction.CW)
        c.save()
        c.clipPath(mask)
        c.drawBitmap(atlas, part.src, target, if (filter == null) brush else tinted.apply { colorFilter = filter })
        c.restore()
    }

    // Sample the edges and a clean strip of the material between printed details.
    // The four outer corners keep their proportions as the panel grows.
    enum class Finish(val x: IntArray, val y: IntArray, val edge: Float) {
        GLASS(intArrayOf(294, 321, 775, 790, 941, 967), intArrayOf(640, 665, 681, 742, 762, 786), 9f),
        GOLD(intArrayOf(294, 321, 779, 794, 941, 967), intArrayOf(1126, 1151, 1170, 1220, 1248, 1272), 9f),
        KEY(intArrayOf(1096, 1112, 1120, 1148, 1231, 1247), intArrayOf(1055, 1071, 1075, 1126, 1132, 1148), 8f),
        METAL(intArrayOf(1060, 1071, 1403, 1428, 1934, 1946), intArrayOf(1009, 1021, 1049, 1150, 1165, 1178), 6f),
        PLAQUE(intArrayOf(773, 806, 1047, 1052, 1246, 1276), intArrayOf(245, 257, 258, 293, 296, 307), 6f),
        /** The plaque's brass without the screws at its ends: its middle strip, edge to edge. */
        PLATE(intArrayOf(1047, 1052, 1047, 1052, 1047, 1052), intArrayOf(245, 257, 258, 293, 296, 307), 6f)
    }

    fun panel(res: Resources, finish: Finish): Drawable {
        load(res)
        return Trim(finish, res.displayMetrics.density)
    }

    private class Trim(val finish: Finish, val dp: Float) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        private val src = Rect()
        private val dst = Rect()
        private val clip = Path()
        private var radius = 0f

        override fun onBoundsChange(bounds: Rect) {
            radius = minOf(finish.edge * dp, bounds.height() / 2f, bounds.width() / 2f)
            clip.rewind()
            clip.addRoundRect(RectF(bounds), radius, radius, Path.Direction.CW)
        }

        override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)

        override fun draw(canvas: Canvas) {
            if (bounds.isEmpty) return
            val e = radius.toInt()
            val horizontal = if (finish == Finish.PLAQUE) minOf(e * 3, bounds.width() / 2) else e
            val xs = intArrayOf(bounds.left, bounds.left + horizontal, bounds.right - horizontal, bounds.right)
            val ys = intArrayOf(bounds.top, bounds.top + e, bounds.bottom - e, bounds.bottom)
            canvas.save()
            canvas.clipPath(clip)
            for (j in 0..2) for (i in 0..2) {
                src.set(finish.x[i * 2], finish.y[j * 2], finish.x[i * 2 + 1], finish.y[j * 2 + 1])
                dst.set(xs[i], ys[j], xs[i+1], ys[j+1])
                canvas.drawBitmap(atlas, src, dst, paint)
            }
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) { paint.alpha = alpha; invalidateSelf() }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter; invalidateSelf() }
        @Deprecated("Deprecated in Android")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}
