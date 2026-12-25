package com.example.mirchiradio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import android.view.ViewGroup
import org.json.JSONArray
import org.json.JSONObject

/** A rectangle in the radio picture's own pixels. */
data class Box(val x: Float, val y: Float, val w: Float, val h: Float) {
    val right get() = x + w
    val bottom get() = y + h
    val cx get() = x + w / 2
    val cy get() = y + h / 2
}

/** One set (phone or wide): its size, and where tools/radio3d put each part on it. */
class StageForm(val name: String, o: JSONObject) {
    class Switch(val name: String, val box: Box, val art: Box, val label: Box)
    /** A station key: its coloured [button], and on the wide set where its [row]'s logo and lettering go. */
    class Key(val box: Box, val button: Box, val row: Row?)
    class Row(val logo: Box, val title: Box, val show: Box, val till: Box)
    class Heading(val text: String, val box: Box)

    val w = o.getDouble("w").toFloat()
    val h = o.getDouble("h").toFloat()
    val roomW = o.getJSONArray("room").getDouble(0).toFloat()
    val roomH = o.getJSONArray("room").getDouble(1).toFloat()
    val knobRadius = o.getDouble("knobRadius").toFloat()
    val plateName = box(o, "name"); val clock = box(o, "clock"); val lamp = box(o, "lamp"); val onAir = box(o, "onAir")
    val cog = box(o, "cog"); val tag = box(o, "tag")
    val meters = boxes(o.getJSONArray("meters")); val dial = box(o, "dial")
    val display = box(o, "display"); val logo = box(o, "logo"); val screen = box(o, "screen")
    val play = box(o, "play"); val playFace = boxes(o.getJSONArray("playFace")); val playCap = box(o, "playCap")
    val sleep = box(o, "sleep"); val sleepFace = boxes(o.getJSONArray("sleepFace")); val sleepCap = box(o, "sleepCap")
    val timer = box(o, "timer"); val timerCap = box(o, "timerCap")
    /** The tuning knob on the right side: its pictures, the area a finger can roll it from, and its mark on the case. */
    val wheel = box(o, "wheel"); val wheelHit = box(o, "wheelHit"); val tuneMark = box(o, "tuneMark")
    val wheelFrames = o.getInt("wheelFrames"); val wheelPitch = o.getDouble("wheelPitch").toFloat()
    val knob = box(o, "knob"); val knobCap = box(o, "knobCap"); val volumeText = box(o, "volumeText")
    val switches = o.getJSONArray("switches").let { a ->
        List(a.length()) { i -> a.getJSONObject(i).let { Switch(it.getString("name"), box(it, "box"), box(it, "art"), box(it, "label")) } }
    }
    val keys = o.getJSONArray("keys").let { a ->
        List(a.length()) { i ->
            a.getJSONObject(i).let { Key(box(it, "box"), box(it, "button"), if (it.has("logo")) Row(box(it, "logo"), box(it, "title"), box(it, "show"), box(it, "till")) else null) }
        }
    }
    /** The panels' titles (the wide set only). */
    val heads = o.getJSONArray("heads").let { a -> List(a.length()) { i -> a.getJSONObject(i).let { Heading(it.getString("text"), box(it, "box")) } } }
    val wide get() = name == "wide"

    companion object {
        fun parse(json: String): List<StageForm> = JSONObject(json).let { o -> listOf("phone", "wide").map { StageForm(it, o.getJSONObject(it)) } }

        private fun box(a: JSONArray) = Box(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getDouble(3).toFloat())
        private fun box(o: JSONObject, key: String) = box(o.getJSONArray(key))
        private fun boxes(a: JSONArray) = List(a.length()) { box(a.getJSONArray(it)) }
    }
}

/**
 * The radio itself: a picture of a 3D set, scaled to fit, with the live parts laid over it.
 * There are two pictures of each set, everything off and everything on; a control that's on
 * shows its own piece of the second one ([drawOn]).
 */
class RadioStage(context: Context) : ViewGroup(context) {
    val forms = StageForm.parse(resources.openRawResource(R.raw.radio_stage).use { it.readBytes().decodeToString() })
    var form = forms[0]; private set
    /** Screen pixels per picture pixel, and where the picture starts in this view. */
    var scale = 1f; private set
    var originX = 0f; private set
    var originY = 0f; private set
    /** Called when the size or the set changes, before the parts are laid out. */
    var onFit: (() -> Unit)? = null

    private var loaded: String? = null
    private lateinit var off: Bitmap
    private lateinit var on: Bitmap
    private lateinit var wheel: Bitmap
    private var room: Bitmap? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val src = Rect()
    private val dst = RectF()
    private val places = HashMap<View, (StageForm) -> Box?>()

    init { setWillNotDraw(false) }

    /** Lays [view] over the part of the picture that [place] gives; null hides it on that set. */
    fun put(view: View, place: (StageForm) -> Box?) { places[view] = place; addView(view) }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec); val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        if (w == 0 || h == 0) return
        val fit = RadioMath.stageFit(w.toFloat(), h.toFloat(), forms[0].w, forms[0].h, forms[1].w, forms[1].h)
        form = forms[if (fit.wide) 1 else 0]
        scale = fit.scale
        originX = (w - form.w * scale) / 2
        originY = (h - form.h * scale) / 2
        load()
        onFit?.invoke()
        for (i in 0 until childCount) {
            val b = places[getChildAt(i)]?.invoke(form)
            getChildAt(i).measure(exactly((b?.w ?: 0f) * scale), exactly((b?.h ?: 0f) * scale))
        }
    }

    private fun exactly(v: Float) = MeasureSpec.makeMeasureSpec(Math.round(v), MeasureSpec.EXACTLY)

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val v = getChildAt(i)
            val at = places[v]?.invoke(form) ?: Box(0f, 0f, 0f, 0f)
            val x = Math.round(originX + at.x * scale); val y = Math.round(originY + at.y * scale)
            v.layout(x, y, x + v.measuredWidth, y + v.measuredHeight)
        }
    }

    private fun load() {
        if (loaded == form.name) return
        loaded = form.name
        fun read(id: Int) = BitmapFactory.decodeResource(resources, id, BitmapFactory.Options().apply { inScaled = false })
        val wide = form.wide
        off = read(if (wide) R.drawable.radio_wide else R.drawable.radio_phone)
        on = read(if (wide) R.drawable.radio_wide_on else R.drawable.radio_phone_on)
        wheel = read(if (wide) R.drawable.radio_wide_wheel else R.drawable.radio_phone_wheel)
        room = read(if (wide) R.drawable.radio_wide_room else R.drawable.radio_phone_room)
    }

    /** The wall and table behind the radio, for the whole window; this view starts at [left], [top] in it. */
    fun drawRoom(c: Canvas, left: Float, top: Float) {
        val b = room ?: return
        val w = form.w * scale; val h = form.h * scale
        val x = left + originX - w * (form.roomW - 1) / 2; val y = top + originY - h * (form.roomH - 1) / 2
        paint.alpha = 255
        dst.set(x, y, x + w * form.roomW, y + h * form.roomH)
        c.drawBitmap(b, null, dst, paint)
    }

    override fun onDraw(c: Canvas) {
        if (loaded == null) return
        paint.alpha = 255
        dst.set(originX, originY, originX + form.w * scale, originY + form.h * scale)
        c.drawBitmap(off, null, dst, paint)
    }

    /** Draws the tuning knob rolled up by [travel] of the picture's pixels. */
    fun drawWheel(c: Canvas, travel: Float) {
        val b = form.wheel; val h = wheel.height / form.wheelFrames
        val y = RadioMath.wheelFrame(travel, form.wheelPitch, form.wheelFrames) * h
        paint.alpha = 255
        src.set(0, y, wheel.width, y + h)
        dst.set(b.x, b.y, b.right, b.bottom)
        c.drawBitmap(wheel, src, dst, paint)
    }

    /** Draws the "on" picture's piece for [b], on a canvas in the picture's pixels. */
    fun drawOn(c: Canvas, b: Box, alpha: Float = 1f) {
        val k = on.width / form.w
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        // Whole source pixels, so the piece lines up with the picture under it.
        src.set((b.x * k).toInt() + 1, (b.y * k).toInt() + 1, (b.right * k).toInt() - 1, (b.bottom * k).toInt() - 1)
        dst.set(src.left / k, src.top / k, src.right / k, src.bottom / k)
        c.drawBitmap(on, src, dst, paint)
    }
}

/** A live part of the radio. It draws in the picture's pixels, at the picture's own coordinates. */
abstract class StagePart(context: Context, protected val stage: RadioStage) : View(context) {
    protected val form get() = stage.form

    final override fun onDraw(c: Canvas) {
        if (width == 0) return
        c.save()
        c.translate(stage.originX - left, stage.originY - top)
        c.scale(stage.scale, stage.scale)
        drawPart(c)
        c.restore()
    }

    protected abstract fun drawPart(c: Canvas)
}
