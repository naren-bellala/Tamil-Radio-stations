package com.example.mirchiradio

import android.content.Context
import android.graphics.Canvas
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs

/** The fine-tuning knob: slide across it, or tap either side. Each notch tunes one available stream. */
internal class TuningWheel(context: Context, stage: RadioStage, private val step: (Int) -> Unit) : StagePart(context, stage) {
    private val dp = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val travel = RadioMath.DETENT * dp
    private var downX = 0f
    private var downY = 0f
    private var start = 0f
    /** How far the finger has turned it, in screen pixels; [rest] is where the last turn left it. */
    private var phase = 0f
    private var rest = 0f
    private var dragging = false

    init {
        isClickable = true
        isFocusable = true
        contentDescription = "Fine tuning. Slide left or right, or tap either side to change station"
    }

    override fun drawPart(c: Canvas) = drawKnobMark(c, form.wheelKnob, phase / travel * RadioMath.TUNE_TURN)

    private fun turn(steps: Int) {
        rest += steps * travel
        phase = rest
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
                    phase = rest + event.x - downX
                }
                if (event.actionMasked == MotionEvent.ACTION_UP) {
                    isPressed = false
                    rest = phase
                    if (!dragging) {
                        if (event.x < width / 2f) turn(-1) else performClick()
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
}
