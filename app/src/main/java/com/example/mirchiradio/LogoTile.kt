package com.example.mirchiradio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View

/**
 * A station logo button: rounded corners, a diagonal gradient (lighter top-left,
 * darker bottom-right), a soft drop shadow to the bottom-right, and a white
 * border when it's the selected station.
 */
class LogoTile(context: Context, private val logo: Bitmap) : View(context) {

    var selectedStation: Boolean = false
        set(value) {
            if (field != value) { field = value; invalidate() }
        }

    private val dp = resources.displayMetrics.density
    private val shadowOffset = 6 * dp
    private val shadowBlur = 8 * dp
    private val margin = 4 * dp
    private val radius = 14 * dp

    private val rect = RectF()
    private val clip = Path()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(0x3A, 0x08, 0x08)
        setShadowLayer(shadowBlur, shadowOffset, shadowOffset, Color.argb(0xB0, 0, 0, 0))
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * dp
        color = Color.WHITE
    }
    private val src = android.graphics.Rect(0, 0, logo.width, logo.height)

    init {
        // Shadow layers on shapes need software drawing before Android 9.
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        isClickable = true
        isFocusable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        // Leave room on the bottom-right for the shadow.
        rect.set(margin, margin, w - margin - shadowOffset, h - margin - shadowOffset)
        clip.reset()
        clip.addRoundRect(rect, radius, radius, Path.Direction.CW)
        fadePaint.shader = LinearGradient(
            rect.left, rect.top, rect.right, rect.bottom,
            intArrayOf(Color.argb(0x40, 255, 255, 255), Color.TRANSPARENT, Color.argb(0x70, 0, 0, 0)),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(rect, radius, radius, shadowPaint)
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawBitmap(logo, src, rect, bitmapPaint)
        canvas.drawRect(rect, fadePaint)
        canvas.restore()
        if (selectedStation) {
            val half = borderPaint.strokeWidth / 2
            canvas.drawRoundRect(
                rect.left + half, rect.top + half, rect.right - half, rect.bottom - half,
                radius, radius, borderPaint
            )
        }
    }
}
