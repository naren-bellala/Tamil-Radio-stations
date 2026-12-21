package com.example.mirchiradio

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.min

/** A recessed flywheel viewed edge-on. Each notch tunes one available stream. */
internal class TuningWheel(context: Context, private val step: (Int) -> Unit) : View(context) {
    private val dp = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val travel = RadioMath.DETENT * dp
    private val pitch = 5.5f * dp
    private var downX = 0f
    private var downY = 0f
    private var start = 0f
    private var phase = 0f
    private var dragging = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val window = Path()
    private val pointer = Path()
    private var rim: Shader? = null
    private var flutes: Shader? = null
    private var shade: Shader? = null

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Fine tuning. Slide left or right, or tap either end to change station"
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize((210 * dp).toInt(), widthMeasureSpec),
            resolveSize((66 * dp).toInt(), heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val x = w / 2f
        val y = h / 2f
        val r = min(20 * dp, y * 0.75f)
        if (w <= 12 * dp || r <= 5 * dp) return
        window.rewind()
        window.addRoundRect(5 * dp, y-r+5*dp, w-5*dp, y+r-5*dp, 3*dp, 3*dp, Path.Direction.CW)
        pointer.rewind()
        pointer.moveTo(x-4*dp, y-r-7*dp)
        pointer.lineTo(x+4*dp, y-r-7*dp)
        pointer.lineTo(x, y-r-dp)
        pointer.close()
        rim = LinearGradient(0f, y-r, 0f, y+r,
            intArrayOf(0xff362b1e.toInt(), 0xff948268.toInt(), 0xff514536.toInt(), 0xfff7e3bd.toInt()),
            floatArrayOf(0f, .15f, .84f, 1f), Shader.TileMode.CLAMP)
        flutes = LinearGradient(0f, 0f, pitch, 0f,
            intArrayOf(0xff080808.toInt(), 0xff151515.toInt(), 0xff696967.toInt(),
                0xff333332.toInt(), 0xff1d1d1c.toInt(), 0xff080808.toInt()),
            floatArrayOf(0f, .12f, .25f, .43f, .76f, 1f), Shader.TileMode.REPEAT)
        shade = LinearGradient(5*dp, 0f, w-5*dp, 0f,
            intArrayOf(0xfc000000.toInt(), 0x89000000.toInt(), 0x18ffffff, 0x03000000,
                0x77000000, 0xfc000000.toInt()),
            floatArrayOf(0f, .11f, .38f, .58f, .88f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val y = height / 2f
        val r = min(20 * dp, y * .75f)
        paint.shader = null
        paint.color = if (isPressed || isFocused) RadioPaint.RED else RadioPaint.INK
        canvas.drawPath(pointer, paint)
        paint.shader = rim
        canvas.drawRoundRect(0f, y-r, width.toFloat(), y+r, 7*dp, 7*dp, paint)
        paint.shader = null
        paint.color = 0xff0c0907.toInt()
        canvas.drawRoundRect(2*dp, y-r+2*dp, width-2*dp, y+r-2*dp, 5*dp, 5*dp, paint)
        canvas.save()
        canvas.clipPath(window)
        canvas.save()
        canvas.translate(phase, 0f)
        paint.shader = flutes
        canvas.drawRect(-pitch, y-r, width+pitch, y+r, paint)
        canvas.restore()
        paint.shader = shade
        canvas.drawRect(0f, y-r, width.toFloat(), y+r, paint)
        canvas.restore()
    }

    private fun turn(steps: Int) {
        phase = (phase + steps * travel) % pitch
        step(steps)
        invalidate()
    }

    override fun performClick(): Boolean {
        super.performClick()
        turn(1)
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                start = downX
                dragging = false
                isPressed = true
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (!isPressed) return true
                val dx = event.x - downX
                if (!dragging && abs(event.y - downY) > slop && abs(event.y - downY) > abs(dx)) {
                    isPressed = false
                    invalidate()
                    return true
                }
                if (!dragging && abs(dx) > slop) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) {
                    val steps = RadioMath.tuneSteps((event.x - start) / dp)
                    if (steps != 0) {
                        start += steps * travel
                        step(steps)
                    }
                    phase = (event.x - downX) % pitch
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    isPressed = false
                    if (!dragging) {
                        if (event.x < width / 2f) turn(-1) else performClick()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> isPressed = false
        }
        invalidate()
        return true
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DPAD_LEFT -> { turn(-1); true }
        KeyEvent.KEYCODE_DPAD_RIGHT -> { turn(1); true }
        else -> super.onKeyDown(keyCode, event)
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.isScrollable = true
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { turn(1); true }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { turn(-1); true }
        else -> super.performAccessibilityAction(action, arguments)
    }
}
