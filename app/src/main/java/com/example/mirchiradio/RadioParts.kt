package com.example.mirchiradio

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The Radio look's colours and surfaces (from the approved mockups). */
object RadioPaint {
    val WOOD = Color.rgb(0x7A, 0x4A, 0x2A)
    val WOOD_DARK = Color.rgb(0x4E, 0x2C, 0x17)
    val SAGE_LIGHT = Color.rgb(0xA9, 0xBC, 0xAE)
    val SAGE = Color.rgb(0x8F, 0xA5, 0x96)
    val SAGE_DARK = Color.rgb(0x6F, 0x86, 0x76)
    val CREAM = Color.rgb(0xEF, 0xE6, 0xCF)
    val CREAM_DARK = Color.rgb(0xD9, 0xCB, 0xA8)
    val INK = Color.rgb(0x2B, 0x21, 0x18)
    val INK_SOFT = Color.rgb(0x5A, 0x4A, 0x35)
    val BRASS = Color.rgb(0xC9, 0xA5, 0x5A)
    val BRASS_DARK = Color.rgb(0x8A, 0x6A, 0x2C)
    val AMBER = Color.rgb(0xFF, 0xB2, 0x3F)
    val RED = Color.rgb(0xE2, 0x40, 0x2F)
    val SCREEN = Color.rgb(0x24, 0x1B, 0x14)
    val SCREEN_TEXT = Color.rgb(0xF3, 0xDC, 0xAE)
    val SCREEN_HEAD = Color.rgb(0xD9, 0xA0, 0x4A)
    val SCREEN_DIM = Color.rgb(0xB7, 0x9C, 0x74)
    val TICK = Color.rgb(0x6B, 0x5A, 0x45)

    fun cream(dp: Float, radius: Float = 12f) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.rgb(0xF3, 0xEA, 0xD3), CREAM, CREAM_DARK)).apply { cornerRadius = radius * dp }

    fun screen(dp: Float, radius: Float = 10f) = GradientDrawable().apply {
        cornerRadius = radius * dp; setColor(SCREEN); setStroke((2 * dp).toInt(), Color.rgb(0x4A, 0x3B, 0x2C))
    }

    fun brass(dp: Float, radius: Float = 6f) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.rgb(0xF2, 0xDC, 0x9C), BRASS, Color.rgb(0xA8, 0x84, 0x3E))).apply { cornerRadius = radius * dp }

    /** The cabinet: sage front inside a wood rim. */
    fun cabinet(dp: Float, radius: Float = 0f) = android.graphics.drawable.LayerDrawable(arrayOf(
        GradientDrawable().apply { cornerRadius = radius * dp; setColor(WOOD_DARK) },
        GradientDrawable().apply { cornerRadius = radius * dp; setColor(WOOD) },
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(SAGE_LIGHT, SAGE, SAGE_DARK))
            .apply { cornerRadius = maxOf(0f, radius - 6) * dp },
    )).apply {
        setLayerInset(1, (3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt(), (3 * dp).toInt())
        setLayerInset(2, (7 * dp).toInt(), (7 * dp).toInt(), (7 * dp).toInt(), (7 * dp).toInt())
    }

    /** False when the system's "remove animations" setting is on. */
    fun animationsOn() = ValueAnimator.areAnimatorsEnabled()

    fun text(dp: Float, sp: Float, color: Int, bold: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp * dp; this.color = color; textAlign = Paint.Align.CENTER
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
}

/**
 * A chunky push button that goes down when pressed, and stays down while [latched].
 * PLAY_STOP shows a triangle or square; RECORD a red lamp; PRESET a coloured lamp.
 */
class PushButton(context: Context, private val kind: Kind) : View(context) {
    enum class Kind { PLAY_STOP, RECORD, PRESET }
    enum class Glyph { PLAY, STOP, DOT, NONE }

    private val dp = resources.displayMetrics.density
    var latched = false; set(v) { if (field != v) { field = v; invalidate() } }
    var lit = false; set(v) { if (field != v) { field = v; invalidate() } }
    var lampColor = RadioPaint.RED; set(v) { field = v; invalidate() }
    var glyph = when (kind) { Kind.PLAY_STOP -> Glyph.PLAY; Kind.RECORD -> Glyph.DOT; Kind.PRESET -> Glyph.NONE }
        set(v) { if (field != v) { field = v; invalidate() } }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val path = Path()

    init { isClickable = true; isFocusable = true }

    override fun performClick(): Boolean {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (isEnabled) RadioSounds.play(RadioSounds.Kind.CLUNK)
        return super.performClick()
    }

    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }

    override fun onDraw(c: Canvas) {
        val ledge = 6 * dp
        val down = if (isPressed || latched) 5 * dp else 0f
        val w = width.toFloat(); val h = height.toFloat()
        val r = 9 * dp
        // Shadow and ledge (the button's side, seen below it).
        paint.shader = null
        paint.color = Color.argb(0x55, 0, 0, 0)
        rect.set(1 * dp, ledge + 2 * dp, w - 1 * dp, h); c.drawRoundRect(rect, r, r, paint)
        paint.color = if (kind == Kind.PRESET) Color.rgb(0x5D, 0x57, 0x4D) else Color.rgb(0x6E, 0x66, 0x5C)
        rect.set(0f, ledge, w, h - 1 * dp); c.drawRoundRect(rect, r, r, paint)
        // The cap.
        rect.set(0f, down, w, h - ledge + down - 1 * dp)
        val (top, bottom) = when (kind) {
            Kind.RECORD -> Color.rgb(0xF2, 0xD5, 0xCF) to Color.rgb(0xC9, 0xA3, 0x9B)
            Kind.PRESET -> Color.rgb(0xDD, 0xD7, 0xCC) to Color.rgb(0xA9, 0xA2, 0x94)
            Kind.PLAY_STOP -> Color.rgb(0xE9, 0xE4, 0xDC) to Color.rgb(0xB9, 0xB2, 0xA7)
        }
        paint.shader = LinearGradient(0f, rect.top, 0f, rect.bottom, top, bottom, Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 1 * dp; paint.color = Color.argb(0xAA, 255, 255, 255)
        c.drawLine(rect.left + r, rect.top + 1 * dp, rect.right - r, rect.top + 1 * dp, paint)
        paint.style = Paint.Style.FILL
        val cx = rect.centerX(); val cy = rect.centerY(); val s = min(rect.width(), rect.height())
        when (glyph) {
            Glyph.PLAY -> {
                paint.color = RadioPaint.INK
                val a = s * 0.22f
                path.reset(); path.moveTo(cx - a * 0.7f, cy - a); path.lineTo(cx + a, cy); path.lineTo(cx - a * 0.7f, cy + a); path.close()
                c.drawPath(path, paint)
            }
            Glyph.STOP -> {
                paint.color = RadioPaint.INK
                val a = s * 0.18f
                c.drawRoundRect(cx - a, cy - a, cx + a, cy + a, 2 * dp, 2 * dp, paint)
            }
            Glyph.DOT -> {
                val a = s * 0.2f
                if (lit) {
                    paint.shader = RadialGradient(cx, cy, a * 2.2f, Color.argb(0xAA, 0xFF, 0x46, 0x32), Color.TRANSPARENT, Shader.TileMode.CLAMP)
                    c.drawCircle(cx, cy, a * 2.2f, paint)
                }
                paint.shader = RadialGradient(cx - a * 0.3f, cy - a * 0.3f, a * 1.3f,
                    intArrayOf(if (lit) Color.rgb(0xFF, 0xC0, 0xB0) else Color.rgb(0xFF, 0x9A, 0x8A), RadioPaint.RED, Color.rgb(0x7B, 0x14, 0x09)),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(cx, cy, a, paint)
                paint.shader = null
            }
            Glyph.NONE -> {
                val inset = 7 * dp
                val lamp = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                if (lit) {   // glow spilling round the lamp
                    for (k in 3 downTo 1) {
                        paint.color = Color.argb(0x22, Color.red(lampColor), Color.green(lampColor), Color.blue(lampColor))
                        c.drawRoundRect(lamp.left - k * 2 * dp, lamp.top - k * 2 * dp, lamp.right + k * 2 * dp, lamp.bottom + k * 2 * dp, 7 * dp, 7 * dp, paint)
                    }
                }
                paint.color = if (lit) lampColor else Color.argb(0x73, Color.red(lampColor), Color.green(lampColor), Color.blue(lampColor))
                c.drawRoundRect(lamp, 5 * dp, 5 * dp, paint)
                if (lit) {
                    paint.color = Color.argb(0x66, 255, 255, 255)
                    c.drawRoundRect(lamp.left + 2 * dp, lamp.top + 2 * dp, lamp.right - 2 * dp, lamp.top + lamp.height() * 0.35f, 3 * dp, 3 * dp, paint)
                }
            }
        }
    }
}

/**
 * A bat-handle toggle switch, with a lamp above and a label below. Tapping flips the
 * lever; [momentary] ones spring back. The owner sets [on] to what's true (a timer set,
 * a speaker connected), and the lever settles there.
 */
class BatSwitch(context: Context, private val label: String, private val momentary: Boolean) : View(context) {
    private val dp = resources.displayMetrics.density
    /** 0 = down (off) … 1 = up (on). */
    private var pos = 0f
    private var anim: ValueAnimator? = null
    private var held = false

    var on = false
        set(v) { field = v; if (!held) settle(if (v) 1f else 0f); describe() }
    var sub: String? = null; set(v) { if (field != v) { field = v; invalidate(); describe() } }
    var onFlip: (() -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = RadioPaint.text(dp, 9f, Color.rgb(0x4A, 0x3B, 0x2C))
    private val subPaint = RadioPaint.text(dp, 9f, RadioPaint.BRASS_DARK)

    init {
        isClickable = true; isFocusable = true
        describe()
        setOnClickListener {
            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            held = true
            val flippedUp = !on
            settle(if (flippedUp) 1f else 0f)
            RadioSounds.play(RadioSounds.Kind.CLACK)
            onFlip?.invoke()
            postDelayed({
                held = false
                // Springs back if nothing changed (a momentary switch, or a cancelled dialog).
                if (on != flippedUp) RadioSounds.play(RadioSounds.Kind.CLACK_SOFT)
                settle(if (on) 1f else 0f)
            }, if (momentary) 250 else 450)
        }
    }

    private fun describe() {
        val name = label.replace("\n", " ").lowercase().replaceFirstChar { it.uppercase() }
        contentDescription = if (momentary) name else "$name, ${sub ?: if (on) "on" else "off"}"
    }

    private fun settle(to: Float) {
        anim?.cancel()
        if (!RadioPaint.animationsOn() || !isAttachedToWindow) { pos = to; invalidate(); return }
        anim = ValueAnimator.ofFloat(pos, to).apply {
            duration = 120
            interpolator = OvershootInterpolator(1.6f)
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize((60 * dp).toInt(), widthMeasureSpec), resolveSize((100 * dp).toInt(), heightMeasureSpec))
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        // Lamp.
        val lampY = 6 * dp
        paint.shader = null
        paint.color = if (on) RadioPaint.AMBER else RadioPaint.TICK
        if (on) {
            paint.shader = RadialGradient(cx, lampY, 8 * dp, Color.argb(0x99, 0xFF, 0xB2, 0x3F), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawCircle(cx, lampY, 8 * dp, paint)
            paint.shader = null; paint.color = RadioPaint.AMBER
        }
        c.drawCircle(cx, lampY, 3.2f * dp, paint)
        // Base plate.
        val cy = 36 * dp
        val bw = 13 * dp; val bh = 20 * dp
        paint.shader = LinearGradient(0f, cy - bh, 0f, cy + bh, Color.rgb(0xE6, 0xDF, 0xD2), Color.rgb(0xB6, 0xAD, 0x9E), Shader.TileMode.CLAMP)
        c.drawRoundRect(cx - bw, cy - bh, cx + bw, cy + bh, bw, bw, paint)
        paint.shader = null
        paint.color = Color.rgb(0x3A, 0x2F, 0x25)
        c.drawCircle(cx, cy, 6 * dp, paint)
        // Lever: flips through the base, so it looks shorter as it passes the middle.
        val len = 17 * dp
        val tipY = cy - len * cos((1 - pos) * PI).toFloat()
        val lw = 4.5f * dp
        paint.color = Color.argb(0x55, 0, 0, 0)
        c.drawRoundRect(cx - lw + 1.5f * dp, min(cy, tipY) + 2 * dp, cx + lw + 1.5f * dp, maxOf(cy, tipY) + 2 * dp, lw, lw, paint)
        paint.shader = LinearGradient(cx - lw, 0f, cx + lw, 0f, intArrayOf(Color.rgb(0x8D, 0x87, 0x7D), Color.rgb(0xF4, 0xF1, 0xEA), Color.rgb(0xA3, 0x9D, 0x92)),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(cx - lw, min(cy, tipY), cx + lw, maxOf(cy, tipY), lw, lw, paint)
        paint.shader = RadialGradient(cx - 1.5f * dp, tipY - 1.5f * dp, 7 * dp, Color.WHITE, Color.rgb(0xB6, 0xB0, 0xA5), Shader.TileMode.CLAMP)
        c.drawOval(cx - 6.5f * dp, tipY - 4.5f * dp, cx + 6.5f * dp, tipY + 4.5f * dp, paint)
        paint.shader = null
        // Label (and a value line under it, e.g. minutes left on the sleep timer).
        var y = cy + bh + 15 * dp
        for (line in label.split("\n")) { c.drawText(line, cx, y, labelPaint); y += 11 * dp }
        sub?.let { c.drawText(it, cx, y, subPaint) }
    }
}

/**
 * A knurled knob. Drag round it to turn ([onTurn] gets the change in degrees); a tap
 * on the left or right half gives [onTap] -1 or +1, as do TalkBack's scroll actions.
 */
class Knob(context: Context, private val small: Boolean = false) : View(context) {
    private val dp = resources.displayMetrics.density
    var angle = 0f; set(v) { field = v; invalidate() }
    var onTurn: ((Float) -> Unit)? = null
    var onTap: ((Int) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var last = 0f
    private var travelled = 0f

    init { isClickable = true; isFocusable = true }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = ((if (small) 64 else 76) * dp).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    private fun at(e: MotionEvent) = Math.toDegrees(atan2((e.y - height / 2f).toDouble(), (e.x - width / 2f).toDouble())).toFloat()

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                last = at(e); travelled = 0f; isPressed = true
            }
            MotionEvent.ACTION_MOVE -> {
                val now = at(e)
                var d = now - last
                if (d > 180) d -= 360
                if (d < -180) d += 360
                last = now
                travelled += kotlin.math.abs(d)
                onTurn?.invoke(d)
            }
            MotionEvent.ACTION_UP -> {
                isPressed = false
                if (travelled < 8f) { performClick(); onTap?.invoke(if (e.x < width / 2f) -1 else 1) }
            }
            MotionEvent.ACTION_CANCEL -> isPressed = false
        }
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        info.isScrollable = true
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean = when (action) {
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { onTap?.invoke(1); true }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { onTap?.invoke(-1); true }
        else -> super.performAccessibilityAction(action, arguments)
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val outer = min(cx, cy)
        // Scale ticks around the knob.
        paint.color = RadioPaint.TICK; paint.strokeWidth = 1 * dp
        for (i in 0 until 24) {
            val a = i * 15.0 * PI / 180
            c.drawLine(cx + (outer - 5 * dp) * cos(a).toFloat(), cy + (outer - 5 * dp) * sin(a).toFloat(),
                cx + outer * cos(a).toFloat(), cy + outer * sin(a).toFloat(), paint)
        }
        val skirt = outer - 8 * dp
        paint.color = Color.argb(0x66, 0, 0, 0)
        c.drawCircle(cx, cy + 3 * dp, skirt, paint)
        c.save(); c.rotate(angle, cx, cy)
        // Knurled skirt.
        paint.color = Color.rgb(0xB8, 0xB2, 0xA6); c.drawCircle(cx, cy, skirt, paint)
        paint.color = Color.rgb(0xD8, 0xD4, 0xCC); paint.strokeWidth = 2 * dp
        for (i in 0 until 60) {
            val a = i * 6.0 * PI / 180
            c.drawLine(cx + skirt * 0.78f * cos(a).toFloat(), cy + skirt * 0.78f * sin(a).toFloat(),
                cx + skirt * cos(a).toFloat(), cy + skirt * sin(a).toFloat(), paint)
        }
        // Cap.
        val cap = skirt * 0.62f
        paint.shader = RadialGradient(cx - cap * 0.3f, cy - cap * 0.35f, cap * 1.4f,
            intArrayOf(Color.rgb(0xFB, 0xFA, 0xF7), Color.rgb(0xC9, 0xC3, 0xB8), Color.rgb(0x9A, 0x93, 0x86)), floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, cap, paint)
        paint.shader = null
        // Pointer.
        paint.color = RadioPaint.INK; paint.strokeWidth = 4 * dp; paint.strokeCap = Paint.Cap.ROUND
        c.drawLine(cx, cy - skirt + 5 * dp, cx, cy - skirt * 0.45f, paint)
        paint.strokeCap = Paint.Cap.BUTT
        c.restore()
    }
}

/**
 * The tuning dial: a cream scale with the stations' frequencies, and a red needle that
 * glides to the station. An optional signal meter sits on the left (tablets).
 */
class Dial(context: Context, private val names: List<String>, private val freqs: List<String>) : View(context) {
    enum class Meter { STOPPED, BUFFERING, PLAYING }

    private val dp = resources.displayMetrics.density
    private var pos = -1f           // needle, 0..1 across the scale
    private var slot = -1
    private var glow = 1f
    private var needleAnim: ValueAnimator? = null
    private var meterAngle = -50f
    var meter: Meter? = null
        set(v) {
            field = v
            val to = when (v) { Meter.PLAYING -> 38f; Meter.BUFFERING -> 0f; else -> -50f }
            if (!RadioPaint.animationsOn()) { meterAngle = to; invalidate(); return }
            ValueAnimator.ofFloat(meterAngle, to).apply {
                duration = 800; interpolator = OvershootInterpolator(2f)
                addUpdateListener { meterAngle = it.animatedValue as Float; invalidate() }
                start()
            }
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val freqPaint = RadioPaint.text(dp, 13f, Color.rgb(0x3A, 0x2A, 0x12))
    private val namePaint = RadioPaint.text(dp, 9f, RadioPaint.TICK)
    private val endPaint = RadioPaint.text(dp, 9f, Color.rgb(0x8A, 0x75, 0x56))
    private val rect = RectF()

    fun moveTo(slot: Int, animate: Boolean) {
        val target = RadioMath.stopFraction(slot, names.size)
        val changed = slot != this.slot
        this.slot = slot
        contentDescription = "Dial: ${names.getOrNull(slot)?.lowercase()?.replaceFirstChar { it.uppercase() }} ${freqs.getOrNull(slot)}"
        if (!changed && pos >= 0) return
        needleAnim?.cancel()
        if (!animate || pos < 0 || !RadioPaint.animationsOn()) { pos = target; glow = 1f; invalidate(); return }
        val from = pos
        needleAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 650
            interpolator = PathInterpolator(0.65f, 0f, 0.35f, 1f)
            addUpdateListener {
                val f = it.animatedValue as Float
                pos = from + (target - from) * f
                // The back-light flickers on the way, then settles.
                glow = if (f < 1f) listOf(1f, 0.2f, 0.9f, 0.3f, 0.8f, 1f)[(f * 6).toInt().coerceAtMost(5)] else 1f
                invalidate()
            }
            start()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize((320 * dp).toInt(), widthMeasureSpec), resolveSize((82 * dp).toInt(), heightMeasureSpec))
    }

    override fun onDraw(c: Canvas) {
        val h = height.toFloat()
        var left = 0f
        if (meter != null) {
            val mw = 72 * dp
            drawMeter(c, RectF(0f, 0f, mw, h))
            left = mw + 8 * dp
        }
        rect.set(left, 0f, width.toFloat(), h)
        val r = 8 * dp
        paint.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(Color.rgb(0xFF, 0xF7, 0xDF), Color.rgb(0xF1, 0xE2, 0xB8), Color.rgb(0xE7, 0xD2, 0x9F)),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        c.drawRoundRect(rect, r, r, paint)
        val sx = rect.left + 10 * dp; val sw = rect.width() - 20 * dp
        val nx = sx + sw * pos.coerceIn(0f, 1f)
        // Back-light glow following the needle.
        if (pos >= 0) {
            paint.shader = RadialGradient(nx, h / 2, sw * 0.3f, Color.argb((0x73 * glow).toInt(), 0xFF, 0xBE, 0x50), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, r, r, paint)
        }
        paint.shader = null
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * dp; paint.color = Color.rgb(0xB9, 0xA3, 0x7A)
        c.drawRoundRect(rect, r, r, paint)
        paint.style = Paint.Style.FILL
        // Ticks.
        val ty = h * 0.40f
        paint.color = RadioPaint.TICK; paint.strokeWidth = 1 * dp
        for (i in 0..40) {
            val x = sx + sw * i / 40f
            c.drawLine(x, ty, x, ty + (if (i % 5 == 0) 12 else 7) * dp, paint)
        }
        c.drawLine(sx, ty + 12 * dp, sx + sw, ty + 12 * dp, paint)
        // Ends, frequencies and names.
        endPaint.textAlign = Paint.Align.LEFT; c.drawText("87.5", sx, h * 0.25f, endPaint)
        endPaint.textAlign = Paint.Align.RIGHT; c.drawText("108", sx + sw, h * 0.25f, endPaint)
        c.drawText("MHz", sx + sw, h - 8 * dp, endPaint)
        for (i in names.indices) {
            val x = sx + sw * RadioMath.stopFraction(i, names.size)
            c.drawText(freqs[i], x, h * 0.30f, freqPaint)
            namePaint.color = if (i == slot) RadioPaint.RED else RadioPaint.TICK
            c.drawText(names[i], x, h * 0.80f, namePaint)
        }
        // Needle.
        if (pos >= 0) {
            paint.color = Color.argb(0x66, 0xE2, 0x40, 0x2F)
            c.drawRect(nx - 3 * dp, 0f, nx + 3 * dp, h, paint)
            paint.color = RadioPaint.RED
            c.drawRect(nx - 1.5f * dp, 2 * dp, nx + 1.5f * dp, h - 2 * dp, paint)
            val p = Path().apply { moveTo(nx - 6 * dp, h); lineTo(nx, h - 7 * dp); lineTo(nx + 6 * dp, h); close() }
            c.drawPath(p, paint)
        }
    }

    private fun drawMeter(c: Canvas, box: RectF) {
        paint.shader = RadialGradient(box.centerX(), box.bottom, box.height(), Color.rgb(0xFF, 0xF6, 0xDC), Color.rgb(0xEA, 0xD9, 0xAD), Shader.TileMode.CLAMP)
        c.drawRoundRect(box, 8 * dp, 8 * dp, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2 * dp; paint.color = Color.rgb(0xB9, 0xA3, 0x7A)
        c.drawRoundRect(box, 8 * dp, 8 * dp, paint)
        val cx = box.centerX(); val cy = box.top + box.height() * 0.72f; val rad = box.width() * 0.38f
        val arc = RectF(cx - rad, cy - rad, cx + rad, cy + rad)
        paint.color = RadioPaint.TICK; c.drawArc(arc, 220f, 80f, false, paint)
        paint.color = RadioPaint.RED; paint.strokeWidth = 3 * dp; c.drawArc(arc, 300f, 20f, false, paint)
        paint.style = Paint.Style.FILL
        val a = Math.toRadians((meterAngle - 90).toDouble())
        paint.color = RadioPaint.INK; paint.strokeWidth = 2 * dp
        c.drawLine(cx, cy, cx + rad * 1.05f * cos(a).toFloat(), cy + rad * 1.05f * sin(a).toFloat(), paint)
        c.drawCircle(cx, cy, 3 * dp, paint)
        endPaint.textAlign = Paint.Align.CENTER
        c.drawText("SIGNAL", cx, box.bottom - 6 * dp, endPaint)
    }
}

/** Static across the display for half a second while tuning (visual only, no sound). */
class StaticNoise(context: Context) : View(context) {
    private var until = 0L
    private val bmp = Bitmap.createBitmap(64, 40, Bitmap.Config.ARGB_8888)
    private val px = IntArray(64 * 40)
    private val paint = Paint().apply { isFilterBitmap = false }
    private val rnd = java.util.Random()
    private val dst = RectF()

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    fun burst() {
        if (!RadioPaint.animationsOn()) return
        until = android.os.SystemClock.uptimeMillis() + 500
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val left = until - android.os.SystemClock.uptimeMillis()
        if (left <= 0) return
        val a = (0x90 * left / 500f).toInt().coerceIn(0, 0x90)
        for (i in px.indices) { val g = rnd.nextInt(256); px[i] = Color.argb(a, g, g, g) }
        bmp.setPixels(px, 0, 64, 0, 0, 64, 40)
        dst.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawBitmap(bmp, null, dst, paint)
        postInvalidateOnAnimation()
    }
}

/** A cassette's window: two reels and the tape between; they turn while [spinning]. */
class Reels(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    var spinning = false
        set(v) { if (field != v) { field = v; invalidate() } }
    private var turn = 0f
    private var lastFrame = 0L
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize((150 * dp).toInt(), widthMeasureSpec), resolveSize((34 * dp).toInt(), heightMeasureSpec))
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        paint.color = Color.rgb(0x1A, 0x15, 0x12)
        c.drawRoundRect(0f, 0f, w, h, h / 2, h / 2, paint)
        val r = h * 0.36f
        val lx = h / 2 + 2 * dp; val rx = w - h / 2 - 2 * dp
        paint.color = Color.rgb(0x5A, 0x44, 0x34)
        c.drawRoundRect(lx, h / 2 - 5 * dp, rx, h / 2 + 5 * dp, 5 * dp, 5 * dp, paint)
        val now = android.os.SystemClock.uptimeMillis()
        if (spinning && RadioPaint.animationsOn()) {
            if (lastFrame != 0L) turn = (turn + (now - lastFrame) * 0.225f) % 360f
            lastFrame = now
            postInvalidateOnAnimation()
        } else lastFrame = 0L
        for (x in listOf(lx, rx)) {
            paint.color = Color.rgb(0x4B, 0x3A, 0x2B); c.drawCircle(x, h / 2, r + 3 * dp, paint)
            paint.color = Color.rgb(0xE9, 0xE2, 0xD4); c.drawCircle(x, h / 2, r, paint)
            paint.color = Color.rgb(0x8D, 0x85, 0x7A)
            c.save(); c.rotate(turn, x, h / 2)
            for (k in 0 until 3) {
                c.rotate(120f, x, h / 2)
                c.drawRect(x - 2 * dp, h / 2 - r, x + 2 * dp, h / 2 - r * 0.3f, paint)
            }
            c.restore()
            paint.color = Color.rgb(0x4B, 0x3A, 0x2B); c.drawCircle(x, h / 2, r * 0.28f, paint)
        }
    }
}
