package com.example.mirchiradio

import com.example.mirchiradio.RadioHardware.Finish
import com.example.mirchiradio.RadioHardware.Part
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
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
import kotlin.math.atan2
import kotlin.math.min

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

    fun brass(dp: Float, radius: Float = 6f) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.rgb(0xF2, 0xDC, 0x9C), BRASS, Color.rgb(0xA8, 0x84, 0x3E))).apply { cornerRadius = radius * dp }

    /** What the radio sits on: a dark wall, behind the system bars too. */
    val BACKDROP = Color.rgb(0x1C, 0x14, 0x0E)

    /**
     * The cabinet: a sage front inside a rounded wooden bezel [rim] wide, with a dark lip
     * where the wood meets the front.
     */
    fun cabinet(dp: Float, radius: Float, rim: Float) = android.graphics.drawable.LayerDrawable(arrayOf(
        GradientDrawable().apply { cornerRadius = radius * dp; setColor(Color.rgb(0x2E, 0x19, 0x0C)) },
        GradientDrawable(GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.rgb(0xA8, 0x6E, 0x3E), WOOD, Color.rgb(0x8A, 0x55, 0x2E), WOOD_DARK))
            .apply { cornerRadius = (radius - 1.5f) * dp },
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(Color.argb(0x55, 0xFF, 0xE8, 0xC8), Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(0x55, 0, 0, 0)))
            .apply { cornerRadius = (radius - 1.5f) * dp },
        GradientDrawable().apply { cornerRadius = maxOf(2f, radius - rim + 2) * dp; setColor(Color.rgb(0x33, 0x1D, 0x0F)) },
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(SAGE_LIGHT, SAGE, SAGE_DARK))
            .apply { cornerRadius = maxOf(2f, radius - rim) * dp },
    )).apply {
        val e = (1.5f * dp).toInt()
        setLayerInset(1, e, e, e, e)
        setLayerInset(2, e, e, e, e)
        val lip = ((rim - 2) * dp).toInt()
        setLayerInset(3, lip, lip, lip, lip)
        val r = (rim * dp).toInt()
        setLayerInset(4, r, r, r, r)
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
    internal var lens = Part.RED; set(v) { field = v; invalidate() }
    var glyph = when (kind) { Kind.PLAY_STOP -> Glyph.PLAY; Kind.RECORD -> Glyph.DOT; Kind.PRESET -> Glyph.NONE }
        set(v) { if (field != v) { field = v; invalidate() } }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val key = RadioHardware.panel(resources, Finish.KEY)
    private val path = Path()
    /** An unlit lamp: its colour faded and darkened. */
    private val unlit = ColorMatrixColorFilter(ColorMatrix().apply {
        setSaturation(0.75f)
        postConcat(ColorMatrix().apply { setScale(0.6f, 0.6f, 0.6f, 1f) })
    })

    private fun glowColor(part: Part) = when (part) {
        Part.RED -> 0xffff5a3c.toInt()
        Part.BLUE -> 0xff7cc4ff.toInt()
        Part.VIOLET -> 0xffe0a6f0.toInt()
        else -> 0xffffc46b.toInt()
    }

    init { isClickable = true; isFocusable = true }

    override fun performClick(): Boolean {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (isEnabled) RadioSounds.play(RadioSounds.Kind.CLUNK)
        return super.performClick()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(resolveSize(suggestedMinimumWidth, widthMeasureSpec),
            resolveSize(suggestedMinimumHeight, heightMeasureSpec))
    }

    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }

    override fun onDraw(c: Canvas) {
        val travel = if (isPressed) 3f else if (latched) 1.5f else 0f
        val inset = (1f + travel * 0.35f) * dp
        rect.set(inset, (1f + travel) * dp, width - inset, height - (5f - travel) * dp)
        val corner = rect.height() * 0.16f
        paint.shader = null
        paint.color = 0x680f0904
        c.drawRoundRect(dp, 4 * dp, width - dp, height - dp, corner, corner, paint)
        if (kind == Kind.PRESET) {
            // The lamp sits dim in its colour until its station is picked, then lights up like a toggle.
            val room = 4 * dp
            rect.inset(room, room)
            val r = rect.height() * 0.16f
            if (latched) {
                paint.color = glowColor(lens)
                for (k in 6 downTo 1) {
                    paint.alpha = 0x16
                    val g = room * k / 6f
                    c.drawRoundRect(rect.left - g, rect.top - g, rect.right + g, rect.bottom + g, r + g, r + g, paint)
                }
                RadioHardware.draw(resources, c, lens, rect, r)
            } else {
                RadioHardware.draw(resources, c, lens, rect, r, unlit)
            }
            return
        }
        if (kind == Kind.RECORD) {
            RadioHardware.draw(resources, c, Part.RECORD, rect, corner)
        } else {
            key.setBounds(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
            key.draw(c)
        }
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
                val a = s * 0.175f
                if (lit) {
                    paint.shader = RadialGradient(cx, cy, a * 2.7f, 0xffffeaa2.toInt(), 0x00ff2400, Shader.TileMode.CLAMP)
                    c.drawCircle(cx, cy, a * 2.7f, paint)
                    paint.shader = null
                } else {
                    paint.color = 0x902e0602.toInt()
                    c.drawCircle(cx, cy, a, paint)
                }
            }
            Glyph.NONE -> Unit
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
        val cy = 34 * dp
        val bh = min(17 * dp, cx - dp)
        c.save()
        c.rotate(180f * pos, cx, cy)
        RadioHardware.draw(resources, c, Part.SWITCH, RectF(cx-bh, cy-bh, cx+bh, cy+bh), bh)
        c.restore()
        // Label (and a value line under it, e.g. minutes left on the sleep timer).
        var y = cy + bh + 13 * dp
        for (line in label.split("\n")) {
            labelPaint.textScaleX = 1f
            labelPaint.textScaleX = min(1f, (width - 2 * dp) / labelPaint.measureText(line))
            c.drawText(line, cx, y, labelPaint)
            y += 11 * dp
        }
        sub?.let { c.drawText(it, cx, y, subPaint) }
    }
}

/**
 * A knurled knob. Drag round it to turn ([onTurn] gets the change in degrees); a tap
 * on the left or right half gives [onTap] -1 or +1, as do TalkBack's scroll actions.
 */
class Knob(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    var angle = 0f; set(v) { field = v; invalidate() }
    var onTurn: ((Float) -> Unit)? = null
    var onTap: ((Int) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var last = 0f
    private var travelled = 0f

    init { isClickable = true; isFocusable = true }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (116 * dp).toInt()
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
        val r = outer * 0.79f
        paint.strokeWidth = dp
        paint.color = RadioPaint.INK
        c.save()
        c.rotate(-135f, cx, cy)
        for (i in 0..54) {
            val tick = if (i % 3 == 0) 0.99f else 0.93f
            c.drawLine(cx, cy - outer * 0.85f, cx, cy - outer * tick, paint)
            c.rotate(5f, cx, cy)
        }
        c.restore()
        for (i in 1..5) {
            paint.color = 0x200f0904
            c.drawCircle(cx + dp, cy + 3 * dp, r + i * dp * 0.5f, paint)
        }
        // Keep the reflected light stationary as the engraved mark moves.
        RadioHardware.draw(resources, c, Part.KNOB, RectF(cx-r, cy-r, cx+r, cy+r), r)
        c.save()
        c.rotate(angle, cx, cy)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 3.5f * dp
        paint.color = 0xff30251b.toInt()
        c.drawLine(cx, cy - r * 0.9f, cx, cy - r * 0.57f, paint)
        paint.strokeWidth = 1.7f * dp
        paint.color = 0xffffdea1.toInt()
        c.drawLine(cx, cy - r * 0.9f, cx, cy - r * 0.57f, paint)
        paint.strokeCap = Paint.Cap.BUTT
        c.restore()
    }
}

/**
 * Gives a panel depth: a soft shadow under it, then the panel's own face, then a bevel
 * (lit top edge, shaded bottom edge). The shadow falls outside the panel's bounds, into
 * the gap below it, so the parent must not clip its children.
 */
class Raised(private val face: android.graphics.drawable.Drawable, private val dp: Float,
             private val radius: Float, private val lift: Float = 1f) : android.graphics.drawable.Drawable() {
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bevel = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val r = RectF()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        face.bounds = bounds
        bevel.strokeWidth = 1.6f * dp
        bevel.shader = LinearGradient(0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(),
            intArrayOf(0x8CFFFFFF.toInt(), 0x00FFFFFF, 0x00000000, 0x66000000),
            floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(c: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        // Stacked translucent outlines: soft on every Android version, no blur filter needed.
        for (i in 6 downTo 1) {
            val g = i * 0.7f * dp * lift
            shadow.color = Color.argb(0x0E, 0x14, 0x0C, 0x05)
            r.set(b.left - g * 0.6f, b.top + g * 0.3f, b.right + g * 0.6f, b.bottom + g)
            c.drawRoundRect(r, radius + g, radius + g, shadow)
        }
        face.draw(c)
        val h = bevel.strokeWidth / 2
        r.set(b.left + h, b.top + h, b.right - h, b.bottom - h)
        c.drawRoundRect(r, radius, radius, bevel)
    }

    override fun getOutline(outline: android.graphics.Outline) = face.getOutline(outline)
    override fun getPadding(padding: android.graphics.Rect) = face.getPadding(padding)
    override fun setAlpha(alpha: Int) { face.alpha = alpha }
    override fun setColorFilter(filter: android.graphics.ColorFilter?) { face.colorFilter = filter }
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
}

/** A small knob with a cog on its cap: opens Settings when tapped. */
class CogKnob(context: Context) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cog = context.getDrawable(R.drawable.ic_settings)!!.mutate().apply { setTint(0xff3a2a12.toInt()) }

    init { isClickable = true; isFocusable = true; contentDescription = "Settings" }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val s = (40 * dp).toInt()
        setMeasuredDimension(resolveSize(s, widthMeasureSpec), resolveSize(s, heightMeasureSpec))
    }

    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); invalidate() }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val r = min(cx, cy) * 0.9f
        for (i in 1..3) {
            paint.color = 0x200f0904
            c.drawCircle(cx + dp * 0.5f, cy + 2 * dp, r + i * dp * 0.4f, paint)
        }
        RadioHardware.draw(resources, c, Part.KNOB, RectF(cx - r, cy - r, cx + r, cy + r), r)
        val g = (r * 0.62f).toInt()
        cog.setBounds((cx - g).toInt(), (cy - g).toInt(), (cx + g).toInt(), (cy + g).toInt())
        cog.alpha = if (isPressed) 255 else 215
        cog.draw(c)
        if (isPressed) { paint.color = 0x30000000; c.drawCircle(cx, cy, r, paint) }
    }
}

/** A mechanical indicator of player state or output volume, independent of audio capture. */
internal class PointerMeter(context: Context, private val caption: String) : View(context) {
    private val dp = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = RadioPaint.text(dp, 10f, RadioPaint.INK)
    private val box = RectF()
    private val arc = RectF()
    private var position = 0f
    private var target = 0f
    private var motion: ValueAnimator? = null

    fun indicate(value: Float, description: String) {
        contentDescription = "$caption: $description"
        val next = value.coerceIn(0f, 1f)
        if (target == next) return
        target = next
        motion?.cancel()
        if (!isAttachedToWindow || !RadioPaint.animationsOn()) {
            position = next
            invalidate()
            return
        }
        motion = ValueAnimator.ofFloat(position, next).apply {
            duration = 420
            interpolator = OvershootInterpolator(1.3f)
            addUpdateListener { position = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        box.set(0f, 0f, w.toFloat(), h.toFloat())
        if (h > 0) paint.shader = RadialGradient(w / 2f, h * 0.65f, h.toFloat(),
            intArrayOf(0xffffecc1.toInt(), 0xfff6cc87.toInt(), 0xff955623.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(c: Canvas) {
        c.drawRoundRect(box, 5 * dp, 5 * dp, paint)
        val x = width / 2f
        val y = height * 0.94f
        val r = min(width * 0.58f, height * 0.7f)
        arc.set(x - r, y - r, x + r, y + r)
        label.style = Paint.Style.STROKE
        label.strokeWidth = dp
        label.color = RadioPaint.INK
        c.drawArc(arc, 228f, 65f, false, label)
        label.color = RadioPaint.RED
        label.strokeWidth = 2 * dp
        c.drawArc(arc, 293f, 19f, false, label)
        c.save()
        c.rotate(-42f, x, y)
        label.strokeWidth = dp
        for (i in 0..20) {
            label.color = if (i >= 16) RadioPaint.RED else RadioPaint.INK
            c.drawLine(x, y - r, x, y - r - (if (i % 5 == 0) 6 else 3) * dp, label)
            c.rotate(4.2f, x, y)
        }
        c.restore()
        label.style = Paint.Style.FILL
        label.color = RadioPaint.INK
        label.textSize = min(10 * dp, height * 0.18f)
        c.drawText(caption, x, height * 0.75f, label)
        c.save()
        c.rotate(position * 84f - 42f, x, y)
        label.strokeWidth = 1.5f * dp
        c.drawLine(x, y, x, y - r - 6 * dp, label)
        c.restore()
        c.drawCircle(x, y, 3 * dp, label)
    }
}

/** The backlit station scale uses equal preset spacing to keep nearby stations legible. */
class Dial(context: Context, private val names: List<String>, private val freqs: List<String>) : View(context) {

    private val dp = resources.displayMetrics.density
    private var pos = -1f           // needle, 0..1 across the scale
    private var slot = -1
    private var glow = 1f
    private var needleAnim: ValueAnimator? = null
    private val tip = Path()
    private val backlight = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        if (h > 0) backlight.shader = LinearGradient(0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xff895027.toInt(), 0xffedc17e.toInt(), 0xffffe9b7.toInt(),
                0xfff7d599.toInt(), 0xffbe8851.toInt()),
            floatArrayOf(0f, 0.13f, 0.54f, 0.9f, 1f), Shader.TileMode.CLAMP)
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
        contentDescription = "Dial: ${names.getOrNull(slot)?.lowercase()?.replaceFirstChar { it.uppercase() }} ${freqs.getOrNull(slot)} MHz"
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
        val r = 5 * dp
        c.drawRoundRect(rect, r, r, backlight)
        val sx = 12 * dp
        val sw = width - 2 * sx
        if (sw <= 0f) return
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
        val divisions = (names.size + 1) * 10
        for (i in 0..divisions) {
            val x = sx + sw * i / divisions
            c.drawLine(x, ty, x, ty + (if (i % 5 == 0) 12 else 7) * dp, paint)
        }
        c.drawLine(sx, ty + 12 * dp, sx + sw, ty + 12 * dp, paint)
        // The pin passes behind the lettering and ends in a triangular foot.
        if (pos >= 0) {
            paint.color = 0x38ac310b
            c.drawRect(nx - 3 * dp, 0f, nx + 3 * dp, h, paint)
            paint.color = 0xe6bb3212.toInt()
            c.drawRect(nx - dp, 0f, nx + dp, h, paint)
            tip.rewind()
            tip.moveTo(nx - 6 * dp, h)
            tip.lineTo(nx, h - 7 * dp)
            tip.lineTo(nx + 6 * dp, h)
            tip.close()
            c.drawPath(tip, paint)
        }
        val spacing = sw / (names.size + 1)
        freqPaint.textSize = min(16 * dp, spacing * 0.32f)
        namePaint.textSize = min(11 * dp, spacing * 0.224f)
        endPaint.textSize = min(10 * dp, spacing * 0.21f)
        endPaint.textAlign = Paint.Align.LEFT; c.drawText("87.5", sx, h * 0.25f, endPaint)
        endPaint.textAlign = Paint.Align.RIGHT; c.drawText("108", sx + sw, h * 0.25f, endPaint)
        c.drawText("MHz", sx + sw, h - 8 * dp, endPaint)
        for (i in names.indices) {
            val x = sx + sw * RadioMath.stopFraction(i, names.size)
            c.drawText(freqs[i], x, h * 0.30f, freqPaint)
            namePaint.color = if (i == slot) 0xff6b210d.toInt() else RadioPaint.TICK
            c.drawText(names[i], x, h * 0.80f, namePaint)
        }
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
