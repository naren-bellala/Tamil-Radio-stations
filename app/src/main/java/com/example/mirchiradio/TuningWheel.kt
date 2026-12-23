package com.example.mirchiradio

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * The tuning knob on the radio's right side: roll it up or down, or tap above or below its middle.
 * Each notch is one station; up goes up the dial. "TUNE", between two arrows on the case, says so. The arrows
 * light while it turns, and until it has been used once the knob rolls a little by itself when the radio opens.
 */
internal class TuningWheel(context: Context, stage: RadioStage, private val step: (Int) -> Unit) : StagePart(context, stage) {
    private val dp = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val travel = RadioMath.DETENT * dp
    private val prefs = context.getSharedPreferences("radio", Context.MODE_PRIVATE)
    private var downX = 0f
    private var downY = 0f
    private var start = 0f
    /** How far it has been rolled up, in screen pixels; [rest] is where the last turn left it. */
    private var phase = 0f
    private var rest = 0f
    private var dragging = false
    /** Which arrow is lit: 1 up, -1 down, 0 neither. */
    private var lit = 0
    private var motion: ValueAnimator? = null
    private val hint = Runnable { showHint() }
    private val unlight = Runnable { lit = 0; invalidate() }

    private val letters = RadioPaint.text(1f, 8f, INK).apply { letterSpacing = 0.14f }
    private val arrow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Tuning knob. Roll up or down to change station"
    }

    override fun drawPart(c: Canvas) {
        stage.drawWheel(c, phase / stage.scale)
        val m = form.tuneMark
        val size = m.w * 0.78f
        letters.textSize = size
        c.save()
        c.rotate(-90f, m.cx, m.cy)
        c.drawText("TUNE", m.cx, m.cy + size * 0.36f, letters)
        c.restore()
        drawArrow(c, m.cx, m.y, m.w * 0.42f, 1)
        drawArrow(c, m.cx, m.bottom, m.w * 0.42f, -1)
    }

    /** A triangle whose tip is at [tip], pointing up ([way] 1) or down (-1). */
    private fun drawArrow(c: Canvas, x: Float, tip: Float, r: Float, way: Int) {
        path.rewind()
        path.moveTo(x, tip); path.lineTo(x - r, tip + way * r * 1.7f); path.lineTo(x + r, tip + way * r * 1.7f); path.close()
        arrow.color = if (lit == way) LIT else INK
        if (lit == way) arrow.setShadowLayer(4f, 0f, 0f, LIT) else arrow.clearShadowLayer()
        c.drawPath(path, arrow)
    }

    // ---------------- The hint, until it's been used ----------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!prefs.getBoolean(USED, false) && RadioPaint.animationsOn()) postDelayed(hint, 1200)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(hint); removeCallbacks(unlight)
        motion?.cancel()
        super.onDetachedFromWindow()
    }

    /** Rolls up, down and back, lighting each arrow in turn. It only looks: the station stays. */
    private fun showHint() {
        if (width == 0) return
        val reach = form.wheelPitch * stage.scale * 2.5f
        roll(1800) { f -> phase = rest + reach * sin(2 * PI * f).toFloat(); lit = if (f >= 1f) 0 else if (f < 0.5f) 1 else -1 }
    }

    private fun roll(time: Long, frame: (Float) -> Unit) {
        motion?.cancel()
        motion = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = time
            addUpdateListener { frame(it.animatedFraction); invalidate() }
            start()
        }
    }

    private fun used() {
        removeCallbacks(hint)
        motion?.cancel(); motion = null
        phase = rest
        lit = 0
        if (!prefs.getBoolean(USED, false)) prefs.edit().putBoolean(USED, true).apply()
    }

    // ---------------- Turning ----------------

    /** One tap's worth: rolls to the next notch. */
    private fun turn(steps: Int) {
        used()
        val from = rest
        rest += steps * travel
        light(steps)
        step(steps)
        if (RadioPaint.animationsOn()) roll(180) { f -> phase = from + (rest - from) * f } else phase = rest
        invalidate()
    }

    private fun light(way: Int) {
        lit = if (way > 0) 1 else -1
        removeCallbacks(unlight)
        postDelayed(unlight, 500)
    }

    override fun performClick(): Boolean {
        super.performClick()
        turn(1)
        return true
    }

    /** It sits at the screen's edge, where a swipe would otherwise go back. */
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (Build.VERSION.SDK_INT >= 29) systemGestureExclusionRects = listOf(Rect(0, 0, width, height))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                used()
                downX = event.x
                downY = event.y
                start = downY
                dragging = false
                isPressed = true
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                if (!isPressed) return true
                val up = downY - event.y
                if (!dragging && abs(event.x - downX) > slop && abs(event.x - downX) > abs(up)) {
                    isPressed = false
                    return true
                }
                if (abs(up) > slop) dragging = true
                if (dragging) {
                    val steps = RadioMath.tuneSteps((start - event.y) / dp)
                    if (steps != 0) {
                        start -= steps * travel
                        light(steps)
                        step(steps)
                    }
                    phase = rest + up
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    isPressed = false
                    rest = phase
                    if (!dragging) {
                        if (event.y > height / 2f) turn(-1) else performClick()
                    }
                }
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> { isPressed = false; rest = phase }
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

    private companion object {
        const val USED = "tuning_knob_used"
        val INK = 0xfff3e6c4.toInt()
        val LIT = 0xffffb52e.toInt()
    }
}
