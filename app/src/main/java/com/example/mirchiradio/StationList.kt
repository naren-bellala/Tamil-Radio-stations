package com.example.mirchiradio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/** Shared look: colours and station artwork used by the list, schedules and player. */
object Ui {
    val BASE = Color.rgb(0x0B, 0x0F, 0x1A)
    val BASE_LIGHT = Color.rgb(0x12, 0x1A, 0x2C)
    val PANEL = Color.argb(0x0C, 255, 255, 255)
    val LINE = Color.argb(0x17, 255, 255, 255)
    val DIM = Color.argb(0xA8, 255, 255, 255)
    val FAINT = Color.argb(0x73, 255, 255, 255)
    val LIVE = Color.rgb(0xFF, 0x4D, 0x4D)
    val STAR = Color.rgb(0xFF, 0xC9, 0x3C)

    private val logos = mutableMapOf<Int, Bitmap>()
    private val accents = mutableMapOf<Int, Int>()

    fun logo(i: Int): Bitmap = logos.getOrPut(i) {
        Stations.logo(Stations.all[i]).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
    }

    /** The station's colour, made bright enough to show on the dark background. */
    fun accent(i: Int): Int = accents.getOrPut(i) { StationColors.shade(StationColors.primaryOf(logo(i)), 0.55f, 0.95f) }

    fun card(dp: Float, radius: Float = 18f, fill: Int = PANEL, stroke: Int = LINE, strokeDp: Float = 1.5f) =
        GradientDrawable().apply {
            cornerRadius = radius * dp
            setColor(fill)
            setStroke((strokeDp * dp).toInt(), stroke)
        }

    fun text(ctx: Context, sp: Float, color: Int, bold: Boolean = false, lines: Int = 1) = TextView(ctx).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        maxLines = lines
        ellipsize = TextUtils.TruncateAt.END
    }

    fun icon(ctx: Context, res: Int, color: Int) = ImageView(ctx).apply {
        setImageResource(res)
        imageTintList = android.content.res.ColorStateList.valueOf(color)
        scaleType = ImageView.ScaleType.FIT_CENTER
    }

    fun round(v: View, radius: Float) {
        v.clipToOutline = true
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) = o.setRoundRect(0, 0, view.width, view.height, radius)
        }
    }
}

/**
 * The stations as rows: logo, name, show and RJ, how far through the show we are,
 * when it ends, and a star to make it a favourite. The selected row is outlined; the
 * playing one shows a small equaliser. With [favouritesOnly], only starred stations.
 */
class StationList(
    context: Context,
    private val favouritesOnly: Boolean,
    private val onPick: (Int) -> Unit,
) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private val rows = mutableListOf<Row>()
    private val empty: TextView

    private class Row(
        val card: FrameLayout, val now: TextView, val bar: ShowBar, val end: TextView,
        val liveIcon: ImageView, val eq: Equaliser, val star: ImageView,
    )

    init {
        orientation = VERTICAL
        Stations.all.indices.forEach(::addRow)
        empty = Ui.text(context, 14f, Ui.DIM, lines = 3).apply {
            text = "Tap ☆ on a station, or ♡ in the player, to add it here."
            gravity = Gravity.CENTER
            setPadding(0, (24 * dp).toInt(), 0, (24 * dp).toInt())
        }
        addView(empty)
    }

    private fun addRow(i: Int) {
        val s = Stations.all[i]
        val colour = Ui.accent(i)
        val logoSize = (60 * dp).toInt()
        val logo = ImageView(context).apply {
            setImageBitmap(Ui.logo(i))
            scaleType = ImageView.ScaleType.CENTER_CROP
            Ui.round(this, 14 * dp)
            elevation = 4 * dp
        }
        val name = Ui.text(context, 17f, Color.WHITE, bold = true).apply { text = s.title }
        val eq = Equaliser(context, colour).apply { visibility = GONE }
        val liveIcon = Ui.icon(context, R.drawable.ic_live, Ui.LIVE)
        val end = Ui.text(context, 12f, Ui.DIM)
        val nameAndEq = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(name, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(eq, LayoutParams((14 * dp).toInt(), (14 * dp).toInt()).apply { marginStart = (8 * dp).toInt() })
        }
        val top = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(nameAndEq, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(liveIcon, LayoutParams((16 * dp).toInt(), (16 * dp).toInt()).apply { marginStart = (6 * dp).toInt(); marginEnd = (4 * dp).toInt() })
            addView(end)
        }
        val now = Ui.text(context, 14f, Ui.DIM)
        val bar = ShowBar(context, colour)
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(top, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(now, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (2 * dp).toInt() })
            addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, (14 * dp).toInt()).apply {
                topMargin = (6 * dp).toInt(); marginEnd = (44 * dp).toInt()
            })
        }
        val line = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
            addView(logo, LayoutParams(logoSize, logoSize))
            addView(body, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (14 * dp).toInt() })
        }
        val star = Ui.icon(context, R.drawable.ic_star, Ui.FAINT).apply {
            setPadding((8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt())
            isClickable = true
            isFocusable = true
            setOnClickListener {
                val on = Favourites.toggle(s.id)
                Toast.makeText(context, if (on) "${s.title} added to Favourites" else "Removed from Favourites", Toast.LENGTH_SHORT).show()
            }
        }
        val card = FrameLayout(context).apply {
            addView(line, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(star, FrameLayout.LayoutParams((42 * dp).toInt(), (42 * dp).toInt(), Gravity.END or Gravity.BOTTOM).apply {
                marginEnd = (6 * dp).toInt(); bottomMargin = (6 * dp).toInt()
            })
            line.isClickable = true
            line.isFocusable = true
            line.setOnClickListener { onPick(i) }
        }
        addView(card, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = (10 * dp).toInt() })
        rows += Row(card, now, bar, end, liveIcon, eq, star)
    }

    /** Updates every row: selection, playing indicator, what's on now and favourites. */
    fun update(selected: Int, playing: Int?) {
        rows.forEachIndexed { i, r ->
            val st = Stations.all[i]
            val fav = st.id in Favourites
            r.card.visibility = if (favouritesOnly && !fav) GONE else VISIBLE
            val show = Schedule.current(st.id)
            r.now.text = show?.label() ?: "Chennai · Live"
            if (show != null) {
                r.bar.visibility = VISIBLE
                r.bar.progress = Schedule.progress(show)
                r.end.text = Schedule.endLabel(show).replaceFirstChar { it.uppercase() }
                r.liveIcon.visibility = VISIBLE
            } else {
                r.bar.visibility = INVISIBLE
                r.end.text = ""
                r.liveIcon.visibility = GONE
            }
            val isSelected = i == selected
            r.card.background = Ui.card(dp,
                fill = if (isSelected) Color.argb(0x17, 255, 255, 255) else Ui.PANEL,
                stroke = if (isSelected) Color.argb(0x6B, 255, 255, 255) else Ui.LINE)
            r.eq.visibility = if (playing == i) VISIBLE else GONE
            r.star.setImageResource(if (fav) R.drawable.ic_star_filled else R.drawable.ic_star)
            r.star.imageTintList = android.content.res.ColorStateList.valueOf(if (fav) Ui.STAR else Ui.FAINT)
            r.star.contentDescription = if (fav) "Remove ${st.title} from Favourites" else "Add ${st.title} to Favourites"
            (r.card.getChildAt(0)).contentDescription = buildString {
                append(st.title)
                if (playing == i) append(", playing")
                append(". ").append(r.now.text)
                if (r.end.text.isNotEmpty()) append(", ").append(r.end.text)
            }
        }
        empty.visibility = if (favouritesOnly && Favourites.isEmpty) VISIBLE else GONE
    }

    /** How far through the show: a thin track, the elapsed part in the station's colour, and a dot. */
    private class ShowBar(context: Context, colour: Int) : View(context) {
        var progress = 0f
            set(v) { field = v; invalidate() }
        private val dp = resources.displayMetrics.density
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(0x24, 255, 255, 255) }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour }

        override fun onDraw(canvas: Canvas) {
            val r = 5.5f * dp
            val y = height / 2f
            val h = 1.5f * dp
            val x = r + (width - 2 * r) * progress
            canvas.drawRoundRect(r, y - h, width - r, y + h, h, h, track)
            canvas.drawRoundRect(r, y - h, x, y + h, h, h, fill)
            canvas.drawCircle(x, y, r, fill)
        }
    }

    /** Three bouncing bars: shown on the row that's playing. */
    private class Equaliser(context: Context, colour: Int) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour }
        private val animate = android.animation.ValueAnimator.areAnimatorsEnabled()

        override fun onDraw(canvas: Canvas) {
            val t = if (animate) System.currentTimeMillis() / 1000.0 else 0.0
            val w = width / 5f
            for (b in 0 until 3) {
                val phase = if (animate) (Math.sin(t * (5.0 + b * 1.7) + b * 2.0) + 1) / 2 else listOf(0.6, 1.0, 0.4)[b]
                val h = height * (0.3f + 0.7f * phase.toFloat())
                val x = b * 2 * w
                canvas.drawRoundRect(x, height - h, x + w, height.toFloat(), w / 2, w / 2, paint)
            }
            if (animate && visibility == VISIBLE && isAttachedToWindow) postInvalidateDelayed(60)
        }

        override fun onVisibilityChanged(changedView: View, visibility: Int) {
            super.onVisibilityChanged(changedView, visibility)
            if (visibility == VISIBLE) invalidate()
        }
    }
}
