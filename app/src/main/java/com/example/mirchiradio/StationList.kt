package com.example.mirchiradio

import android.content.Context
import android.content.res.ColorStateList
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
import android.widget.ProgressBar
import android.widget.TextView
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Wide screens (tablets, unfolded foldables): the "On air now" list on the left.
 * One row per station: logo, name, current show and RJ, how far through the show
 * we are, and when it ends. The selected row is highlighted with a bar in the
 * station's colour; the playing one shows a small animated equaliser.
 */
class StationList(context: Context, private val onPick: (Int) -> Unit) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private val sub: TextView
    private val rows = mutableListOf<Row>()

    private class Row(
        val view: LinearLayout,
        val accent: View,
        val now: TextView,
        val bar: ProgressBar,
        val end: TextView,
        val eq: Equaliser,
        val title: String,
    )

    init {
        orientation = VERTICAL
        addView(TextView(context).apply {
            text = "Tamil Radio"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.DEFAULT_BOLD
        })
        sub = label(14f, DIM).also { addView(it) }
        addView(label(12f, DIM).apply {
            text = "ON AIR NOW"
            letterSpacing = 0.12f
            setPadding(0, (20 * dp).toInt(), 0, (10 * dp).toInt())
        })
        Stations.all.forEachIndexed { i, s -> addRow(i, s) }
    }

    private fun label(sp: Float, color: Int) = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun addRow(index: Int, s: Station) {
        val bmp = Stations.logo(s).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        val colour = StationColors.shade(StationColors.primaryOf(bmp), 0.55f, 0.95f)
        val logoSize = (56 * dp).toInt()

        val logo = ImageView(context).apply {
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.FIT_CENTER
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, o: Outline) = o.setRoundRect(0, 0, view.width, view.height, 12 * dp)
            }
            elevation = 4 * dp
        }
        val name = label(17f, Color.WHITE).apply { text = s.title; typeface = Typeface.DEFAULT_BOLD }
        val eq = Equaliser(context, colour).apply { visibility = GONE }
        val end = label(12f, DIM)
        // Name and equaliser share the space left of the end time; a long name ellipsizes.
        val nameAndEq = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(name, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            addView(eq, LayoutParams((14 * dp).toInt(), (14 * dp).toInt()).apply { marginStart = (8 * dp).toInt() })
        }
        val nameLine = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(nameAndEq, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(end, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = (8 * dp).toInt() })
        }

        val now = label(14f, Color.rgb(0xD8, 0xC8, 0xC8))
        val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000
            isIndeterminate = false
            progressTintList = ColorStateList.valueOf(colour)
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(0x40, 255, 255, 255))
        }
        val text = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(nameLine, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            addView(now, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (2 * dp).toInt() })
            addView(bar, LayoutParams(LayoutParams.MATCH_PARENT, (4 * dp).toInt()).apply { topMargin = (8 * dp).toInt() })
        }
        val accent = View(context).apply {
            background = GradientDrawable().apply { cornerRadius = 2 * dp; setColor(colour) }
            visibility = INVISIBLE
        }
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            addView(accent, LayoutParams((4 * dp).toInt(), (40 * dp).toInt()).apply { marginEnd = (8 * dp).toInt() })
            addView(FrameLayout(context).apply { addView(logo, FrameLayout.LayoutParams(logoSize, logoSize)) },
                LayoutParams(logoSize, logoSize))
            addView(text, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (14 * dp).toInt() })
            isClickable = true
            isFocusable = true
            setOnClickListener { onPick(index) }
        }
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = (10 * dp).toInt() })
        rows += Row(row, accent, now, bar, end, eq, s.title)
    }

    /** Updates every row: selection, playing indicator and what's on now. */
    fun update(selected: Int, playing: Int?) {
        sub.text = "${Stations.all.size} Chennai stations · ${Schedule.now().format(TIME)} India time"
        rows.forEachIndexed { i, r ->
            val st = Stations.all[i]
            val show = Schedule.current(st.id)
            r.now.text = show?.label() ?: st.subtitle
            if (show != null) {
                r.bar.visibility = VISIBLE
                r.bar.progress = (Schedule.progress(show) * 1000).toInt()
                r.end.text = Schedule.endLabel(show)
            } else {
                r.bar.visibility = INVISIBLE
                r.end.text = ""
            }
            val isSelected = i == selected
            r.view.background = GradientDrawable().apply {
                cornerRadius = 18 * dp
                setColor(if (isSelected) Color.rgb(0x2C, 0x28, 0x28) else Color.rgb(0x1E, 0x1B, 0x1B))
            }
            r.accent.visibility = if (isSelected) VISIBLE else INVISIBLE
            r.eq.visibility = if (playing == i) VISIBLE else GONE
            r.view.isSelected = isSelected
            r.view.contentDescription = buildString {
                append(r.title)
                if (playing == i) append(", playing")
                append(". ").append(r.now.text)
                if (r.end.text.isNotEmpty()) append(", ").append(r.end.text)
            }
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

    companion object {
        private val DIM = Color.rgb(0xA8, 0x9C, 0x9C)
        private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
    }
}
