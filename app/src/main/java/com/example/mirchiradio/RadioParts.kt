package com.example.mirchiradio

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
    val INK = Color.rgb(0x2B, 0x21, 0x18)
    val INK_SOFT = Color.rgb(0x5A, 0x4A, 0x35)
    val BRASS = Color.rgb(0xC9, 0xA5, 0x5A)
    val SCREEN_TEXT = Color.rgb(0xF3, 0xDC, 0xAE)
    val SCREEN_HEAD = Color.rgb(0xD9, 0xA0, 0x4A)
    val SCREEN_DIM = Color.rgb(0xB7, 0x9C, 0x74)
    val TICK = Color.rgb(0x6B, 0x5A, 0x45)

    fun brass(dp: Float, radius: Float = 6f) = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Color.rgb(0xF2, 0xDC, 0x9C), BRASS, Color.rgb(0xA8, 0x84, 0x3E))).apply { cornerRadius = radius * dp }

    /** The room round the radio, until its picture is drawn. */
    val BACKDROP = Color.rgb(0x3A, 0x31, 0x26)

    /** False when the system's "remove animations" setting is on. */
    fun animationsOn() = ValueAnimator.areAnimatorsEnabled()

    fun text(dp: Float, sp: Float, color: Int, bold: Boolean = true) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sp * dp; this.color = color; textAlign = Paint.Align.CENTER
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }
}

/** Lettering on the radio: one line, or as many as [text] has, shrunk to fit its box. */
class StageLabel(context: Context, stage: RadioStage, text: String, private val size: Float, private val wideSize: Float,
                 color: Int = 0xff33291d.toInt(), private val box: (StageForm) -> Box) : StagePart(context, stage) {
    var text = text; set(v) { if (field != v) { field = v; invalidate() } }
    var color = color; set(v) { if (field != v) { field = v; paint.color = v; invalidate() } }
    private val paint = RadioPaint.text(1f, size, color).apply { letterSpacing = 0.05f; setShadowLayer(0.6f, 0f, 0.6f, 0x66FFF4D6) }

    override fun drawPart(c: Canvas) {
        val b = box(form)
        val lines = text.split("\n")
        paint.textSize = if (form.wide) wideSize else size
        paint.textSize *= min(1f, (b.w - 2) / lines.maxOf { paint.measureText(it) })
        val step = paint.textSize * 1.02f
        var y = b.cy - step * (lines.size - 1) / 2 + paint.textSize * 0.36f
        for (line in lines) { c.drawText(line, b.cx, y, paint); y += step }
    }
}

/** A push button that goes down when pressed, and stays down while [latched]: STOP / PLAY, or RECORD. */
class PushButton(context: Context, stage: RadioStage, private val record: Boolean) : StagePart(context, stage) {
    var latched = false; set(v) { if (field != v) { field = v; invalidate() } }
    /** RECORD's lamp, which blinks while it's down. */
    var lit = true; set(v) { if (field != v) { field = v; invalidate() } }
    /** Whether the key shows a square (stop) rather than a triangle (play). */
    var stop = false; set(v) { if (field != v) { field = v; invalidate() } }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init { isClickable = true; isFocusable = true }

    override fun performClick(): Boolean {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        if (isEnabled) RadioSounds.play(RadioSounds.Kind.CLUNK)
        return super.performClick()
    }

    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }

    override fun drawPart(c: Canvas) {
        val down = latched || isPressed
        if (down) stage.drawOn(c, if (record) form.rec else form.play)
        if (record) {
            if (down && !lit) { paint.color = 0xff5a0f08.toInt(); c.drawCircle(form.recDot.cx, form.recDot.cy, form.recDot.w / 2, paint) }
            return
        }
        val f = form.playFace[if (down) 1 else 0]
        val a = f.h * 0.2f
        paint.color = if (isEnabled) RadioPaint.INK else 0x772B2118
        if (stop) c.drawRoundRect(f.cx - a, f.cy - a, f.cx + a, f.cy + a, 1.5f, 1.5f, paint)
        else {
            path.rewind(); path.moveTo(f.cx - a * 0.85f, f.cy - a * 1.1f); path.lineTo(f.cx + a * 1.1f, f.cy); path.lineTo(f.cx - a * 0.85f, f.cy + a * 1.1f); path.close()
            c.drawPath(path, paint)
        }
    }
}

/**
 * A bat-handle toggle switch, with a lamp above and a label below. Tapping flips the
 * lever; [momentary] ones spring back. The owner sets [on] to what's true (a timer set,
 * a speaker connected), and the lever settles there.
 */
class BatSwitch(context: Context, stage: RadioStage, private val index: Int, private val label: String,
                private val momentary: Boolean) : StagePart(context, stage) {
    /** 0 = down (off) … 1 = up (on). */
    private var pos = 0f
    private var anim: ValueAnimator? = null
    private var held = false

    var on = false
        set(v) { field = v; if (!held) settle(if (v) 1f else 0f); describe() }
    var sub: String? = null; set(v) { if (field != v) { field = v; invalidate(); describe() } }
    var onFlip: (() -> Unit)? = null

    private val labelPaint = RadioPaint.text(1f, 8.5f, 0xff33291d.toInt())
    private val subPaint = RadioPaint.text(1f, 8f, 0xff8a3a10.toInt())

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
        val name = label.lowercase().replaceFirstChar { it.uppercase() }
        contentDescription = if (momentary) name else "$name, ${sub ?: if (on) "on" else "off"}"
    }

    private fun settle(to: Float) {
        anim?.cancel()
        if (!RadioPaint.animationsOn() || !isAttachedToWindow) { pos = to; invalidate(); return }
        anim = ValueAnimator.ofFloat(pos, to).apply {
            duration = 90
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    override fun drawPart(c: Canvas) {
        val sw = form.switches[index]
        if (pos > 0f) stage.drawOn(c, sw.art, pos)
        // What's set goes beside the name: "SLEEP 29m", "CAST ON".
        val line = listOfNotNull(label, sub).joinToString(" ")
        val p = if (sub != null) subPaint else labelPaint
        p.textSize = if (form.wide) 10.5f else 8.5f
        p.textSize *= min(1f, (sw.label.w - 3) / p.measureText(line))
        c.drawText(line, sw.label.cx, sw.label.cy + p.textSize * 0.36f, p)
    }
}

/** A station's key: a coloured button that's dim until it's picked, then stays pressed in and lit; beside it, what's on. */
class StationKey(context: Context, stage: RadioStage, private val index: Int, private val title: String, private val logo: Bitmap) : StagePart(context, stage) {
    var latched = false; set(v) { if (field != v) { field = v; invalidate() } }
    var show = ""; set(v) { if (field != v) { field = v; invalidate() } }
    /** When the show ends, or "ON AIR" while it's this one playing. */
    var till = ""; set(v) { if (field != v) { field = v; invalidate() } }
    private val art = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = android.graphics.BitmapShader(logo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
    private val shade = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40000000 }
    private val text = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val matrix = android.graphics.Matrix()

    init { isClickable = true; isFocusable = true }

    override fun performClick(): Boolean {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        RadioSounds.play(RadioSounds.Kind.CLUNK)
        return super.performClick()
    }

    override fun drawableStateChanged() { super.drawableStateChanged(); invalidate() }

    override fun drawPart(c: Canvas) {
        val k = form.keys.getOrNull(index) ?: return
        if (latched || isPressed) stage.drawOn(c, k.box)
        val b = k.logo; val round = if (form.wide) 8f else 5f
        val fill = maxOf(b.w / logo.width, b.h / logo.height)
        matrix.setScale(fill, fill)
        matrix.postTranslate(b.cx - logo.width * fill / 2, b.cy - logo.height * fill / 2)
        art.shader.setLocalMatrix(matrix)
        c.drawRoundRect(b.x, b.y, b.right, b.bottom, round, round, art)
        if (!latched) c.drawRoundRect(b.x, b.y, b.right, b.bottom, round, round, shade)
        val wide = form.wide
        write(c, title, k.title, if (wide) 22f else 13f, RadioPaint.SCREEN_TEXT, bold = true)
        write(c, show, k.show, if (wide) 17f else 11f, if (latched) 0xffffdc9c.toInt() else RadioPaint.SCREEN_DIM)
        write(c, till, k.till, if (wide) 15f else 10f, if (latched) 0xffffd27a.toInt() else RadioPaint.SCREEN_HEAD, bold = true, right = true)
    }

    /** One line in [b], shrunk a little to fit and then cut short with "…". */
    private fun write(c: Canvas, s: String, b: Box, size: Float, color: Int, bold: Boolean = false, right: Boolean = false) {
        if (s.isEmpty()) return
        text.color = color
        text.typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        text.textAlign = if (right) Paint.Align.RIGHT else Paint.Align.LEFT
        text.textSize = size
        text.textSize = size * (b.w / text.measureText(s)).coerceIn(0.85f, 1f)
        val line = android.text.TextUtils.ellipsize(s, text, b.w, android.text.TextUtils.TruncateAt.END).toString()
        c.drawText(line, if (right) b.right else b.x, b.cy + size * 0.36f, text)
    }
}

/**
 * A knurled knob. Drag round it to turn ([onTurn] gets the change in degrees); taps and brushes do
 * nothing. TalkBack's scroll actions give [onStep] -1 or +1.
 */
class Knob(context: Context, stage: RadioStage) : StagePart(context, stage) {
    var angle = 0f; set(v) { field = v; invalidate() }
    var onTurn: ((Float) -> Unit)? = null
    /** One step up or down, for screen readers. */
    var onStep: ((Int) -> Unit)? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val mark = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val slop = 6 * resources.displayMetrics.density
    private var last = 0f
    private var downX = 0f
    private var downY = 0f
    private var turning = false

    init { isClickable = true; isFocusable = true }

    private fun fromCentre(e: MotionEvent) = kotlin.math.hypot(e.x - width / 2f, e.y - height / 2f)
    private fun at(e: MotionEvent) = Math.toDegrees(atan2((e.y - height / 2f).toDouble(), (e.x - width / 2f).toDouble())).toFloat()

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (fromCentre(e) > width / 2f) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                downX = e.x; downY = e.y; turning = false; isPressed = true
            }
            MotionEvent.ACTION_MOVE -> {
                val now = at(e)
                // A brush or a tap doesn't change the volume; only a finger that sets off round the knob does.
                if (!turning) {
                    if (kotlin.math.hypot(e.x - downX, e.y - downY) <= slop) return true
                    turning = true; last = now
                }
                var d = now - last
                if (d > 180) d -= 360
                if (d < -180) d += 360
                last = now
                // Near the middle a small slip is a big angle, so it doesn't count.
                if (fromCentre(e) > width * 0.15f) onTurn?.invoke(d)
            }
            MotionEvent.ACTION_UP -> isPressed = false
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
        AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { onStep?.invoke(1); true }
        AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { onStep?.invoke(-1); true }
        else -> super.performAccessibilityAction(action, arguments)
    }

    override fun drawPart(c: Canvas) {
        // The CAD model's volume scale: 41 marks round the knob's base, every fifth one longer.
        val base = form.knob; val u = form.knobRadius / 15.5f
        paint.color = 0xff33291d.toInt()
        paint.strokeWidth = 0.5f * u
        c.save()
        c.rotate(-RadioMath.SWEEP / 2, base.cx, base.cy)
        for (i in 0..40) {
            c.drawLine(base.cx, base.cy - 16.9f * u, base.cx, base.cy - (if (i % 5 == 0) 19.4f else 18.3f) * u, paint)
            c.rotate(RadioMath.SWEEP / 40, base.cx, base.cy)
        }
        c.restore()
        // The pointer is on the cap, which stands nearer.
        val cap = form.knobCap; val reach = cap.w / 2
        c.save()
        c.rotate(angle, cap.cx, cap.cy)
        for ((shift, color) in listOf(0.5f to 0x90fff6e0.toInt(), 0f to 0xff2a1e12.toInt())) {
            mark.strokeWidth = reach * 0.1f; mark.color = color
            c.drawLine(cap.cx + shift, cap.cy - reach * 0.9f, cap.cx + shift, cap.cy - reach * 0.68f, mark)
        }
        c.restore()
    }
}

/** The small knob with a cog on its cap: opens Settings when tapped. */
class CogKnob(context: Context, stage: RadioStage) : StagePart(context, stage) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x50000000 }
    init { isClickable = true; isFocusable = true; contentDescription = "Settings" }
    override fun setPressed(pressed: Boolean) { super.setPressed(pressed); invalidate() }
    override fun drawPart(c: Canvas) { if (isPressed) c.drawCircle(form.cog.cx, form.cog.cy, form.cog.w * 0.36f, paint) }
}

/** A mechanical indicator of player state or output volume, independent of audio capture. */
internal class PointerMeter(context: Context, stage: RadioStage, private val index: Int, private val caption: String) : StagePart(context, stage) {
    private val label = RadioPaint.text(1f, 9f, RadioPaint.INK).apply { letterSpacing = 0.05f }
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

    override fun drawPart(c: Canvas) {
        val b = form.meters[index]
        val m = RadioMath.meterShape(b.w, b.h)
        val x = b.cx; val y = b.y + m.pivot; val r = m.radius
        c.clipRect(b.x, b.y, b.right, b.bottom)
        arc.set(x - r, y - r, x + r, y + r)
        label.style = Paint.Style.STROKE
        label.strokeWidth = 1f
        label.color = RadioPaint.INK
        c.drawArc(arc, 270 - m.swing, m.swing * 1.6f, false, label)
        label.color = 0xffc5301d.toInt()
        label.strokeWidth = 1.5f
        c.drawArc(arc, 270 + m.swing * 0.6f, m.swing * 0.4f, false, label)
        c.save()
        c.rotate(-m.swing, x, y)
        label.strokeWidth = 1f
        for (i in 0..20) {
            label.color = if (i >= 16) 0xffc5301d.toInt() else RadioPaint.INK
            c.drawLine(x, y - r, x, y - r - b.h * (if (i % 5 == 0) 0.14f else 0.07f), label)
            c.rotate(m.swing / 10, x, y)
        }
        c.restore()
        label.style = Paint.Style.FILL
        label.color = RadioPaint.INK
        label.textSize = if (form.wide) 11f else 9f
        c.drawText(caption, x, b.y + b.h * (if (form.wide) 0.72f else 0.8f), label)
        c.save()
        c.rotate((position * 2 - 1) * m.swing, x, y)
        label.strokeWidth = 1.5f
        label.color = 0x40421a00
        c.drawLine(x + 1.5f, y, x + 1.5f, y - r - b.h * 0.14f, label)
        label.color = 0xffa31f0e.toInt()
        c.drawLine(x, y, x, y - r - b.h * 0.16f, label)
        c.restore()
    }
}

/** The backlit station scale uses equal preset spacing to keep nearby stations legible. */
class Dial(context: Context, stage: RadioStage, private val names: List<String>, private val freqs: List<String>) : StagePart(context, stage) {

    private var pos = -1f           // needle, 0..1 across the scale
    private var slot = -1
    private var glow = 1f
    private var needleAnim: ValueAnimator? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val freqPaint = RadioPaint.text(1f, 15f, RadioPaint.INK)
    private val namePaint = RadioPaint.text(1f, 9.5f, RadioPaint.INK_SOFT)
    private val endPaint = RadioPaint.text(1f, 8.5f, 0xff6b4a1c.toInt())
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

    override fun drawPart(c: Canvas) {
        val b = form.dial
        rect.set(b.x, b.y, b.right, b.bottom)
        val sx = b.x; val sw = b.w
        val nx = sx + sw * pos.coerceIn(0f, 1f)
        // The back-light brightens round the needle.
        if (pos >= 0) {
            paint.shader = RadialGradient(nx, b.cy, b.h * 1.3f, Color.argb((0xB0 * glow).toInt(), 0xFF, 0xF2, 0xC8), Color.TRANSPARENT, Shader.TileMode.CLAMP)
            c.drawRoundRect(rect, 6f, 6f, paint)
            paint.shader = null
        }
        val line = b.y + b.h * 0.65f
        paint.color = RadioPaint.INK
        paint.strokeWidth = 0.9f
        val divisions = (names.size + 1) * 8
        for (i in 0..divisions) {
            val x = sx + sw * i / divisions
            c.drawLine(x, line, x, line - b.h * (if (i % 4 == 0) 0.18f else 0.11f), paint)
        }
        c.drawLine(sx, line, sx + sw, line, paint)
        if (pos >= 0) {
            paint.strokeWidth = 2f
            paint.color = 0x40421a00; c.drawLine(nx + 2, b.y, nx + 2, b.bottom, paint)
            paint.color = 0xffc92a1a.toInt(); c.drawLine(nx, b.y, nx, b.bottom, paint)
        }
        freqPaint.textSize = if (form.wide) 21f else 13f; namePaint.textSize = if (form.wide) 13f else 8.5f; endPaint.textSize = if (form.wide) 11f else 8f
        endPaint.textAlign = Paint.Align.LEFT; c.drawText("87.5", b.x + 6, b.y + 3 + endPaint.textSize, endPaint)
        endPaint.textAlign = Paint.Align.RIGHT; c.drawText("108", b.right - 6, b.y + 3 + endPaint.textSize, endPaint)
        c.drawText("MHz", b.right - 6, b.bottom - (if (form.wide) 5 else 3), endPaint)
        for (i in names.indices) {
            val x = sx + sw * RadioMath.stopFraction(i, names.size)
            c.drawText(freqs[i], x, b.y + 1 + freqPaint.textSize, freqPaint)
            namePaint.color = if (i == slot) 0xffa3230f.toInt() else RadioPaint.INK_SOFT
            c.drawText(names[i], x, b.bottom - (if (form.wide) 5 else 3), namePaint)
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
