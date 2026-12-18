package com.example.mirchiradio

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

/**
 * The Schedules tab: pick a station (its logo) and a day; lists that day's shows with
 * their times (India time), marking the one on air now.
 */
class ScheduleView(context: Context) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    /** null = follow the station selected in the player / today. */
    private var station: Int? = null
    private var day: DayOfWeek? = null
    private var lastSelected = 0

    private val chips = mutableListOf<FrameLayout>()
    private val days = mutableListOf<TextView>()
    private val slots = LinearLayout(context).apply { orientation = VERTICAL }

    init {
        orientation = VERTICAL
        val chipRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        Stations.all.indices.forEach { i ->
            val img = ImageView(context).apply {
                setImageBitmap(Ui.logo(i))
                scaleType = ImageView.ScaleType.CENTER_CROP
                Ui.round(this, 11 * dp)
            }
            val chip = FrameLayout(context).apply {
                val p = (3 * dp).toInt()
                setPadding(p, p, p, p)
                addView(img)
                contentDescription = Stations.all[i].title
                isClickable = true
                setOnClickListener { station = i; update(lastSelected) }
            }
            chipRow.addView(chip, LayoutParams((58 * dp).toInt(), (58 * dp).toInt()).apply { marginEnd = (8 * dp).toInt() })
            chips += chip
        }
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(chipRow) })

        val dayRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        DayOfWeek.values().forEach { d ->
            val t = Ui.text(context, 13f, Ui.DIM).apply {
                gravity = Gravity.CENTER
                setPadding((13 * dp).toInt(), (7 * dp).toInt(), (13 * dp).toInt(), (7 * dp).toInt())
                contentDescription = d.getDisplayName(TextStyle.FULL, Locale.ENGLISH)
                isClickable = true
                setOnClickListener { day = d; update(lastSelected) }
            }
            dayRow.addView(t, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = (6 * dp).toInt() })
            days += t
        }
        addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(dayRow) },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (10 * dp).toInt(); bottomMargin = (10 * dp).toInt() })
        addView(slots)
        addView(Ui.text(context, 12f, Ui.FAINT, lines = 2).apply {
            text = "India time. Unofficial: tap \"Wrong show?\" in the player if it's off."
            setPadding((2 * dp).toInt(), (4 * dp).toInt(), 0, 0)
        })
    }

    fun update(selected: Int) {
        lastSelected = selected
        val now = Schedule.now()
        val today = now.dayOfWeek
        val i = station ?: selected
        val d = day ?: today
        val st = Stations.all[i]
        chips.forEachIndexed { k, c ->
            c.background = if (k == i) Ui.card(dp, radius = 14f, fill = Color.TRANSPARENT, stroke = Color.WHITE, strokeDp = 2f) else null
            c.alpha = if (k == i) 1f else 0.55f
        }
        days.forEachIndexed { k, t ->
            val dd = DayOfWeek.of(k + 1)
            val on = dd == d
            t.text = if (dd == today) "Today" else dd.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
            t.setTextColor(if (on) Ui.BASE else Ui.DIM)
            t.background = Ui.card(dp, radius = 16f, fill = if (on) Color.WHITE else Color.TRANSPARENT,
                stroke = if (on) Color.WHITE else Ui.LINE, strokeDp = 1f)
        }

        slots.removeAllViews()
        val list = Schedule.daySchedule(st.id, d)
        if (list.isEmpty()) {
            slots.addView(slot("", "No shows listed for ${d.getDisplayName(TextStyle.FULL, Locale.ENGLISH)}",
                "${st.title} plays music and shows we don't have times for.", false, Ui.LINE))
            return
        }
        val onAir = Schedule.current(st.id, now)
        for (s in list) {
            val live = d == today && onAir != null && onAir.name == s.name && onAir.start == s.start
            slots.addView(slot(Schedule.formatRange(s.start, s.end), s.name, s.rj, live, Ui.accent(i)))
        }
    }

    private fun slot(time: String, name: String, rj: String, live: Boolean, accent: Int) = LinearLayout(context).apply {
        orientation = HORIZONTAL
        setPadding((14 * dp).toInt(), (12 * dp).toInt(), (14 * dp).toInt(), (12 * dp).toInt())
        background = Ui.card(dp, radius = 14f,
            fill = if (live) Color.argb(0x14, 255, 255, 255) else Ui.PANEL,
            stroke = if (live) accent else Ui.LINE, strokeDp = if (live) 1.5f else 1f)
        addView(Ui.text(context, 13f, Ui.DIM).apply { text = time }, LayoutParams((140 * dp).toInt(), LayoutParams.WRAP_CONTENT))
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.text(context, 15f, Color.WHITE, bold = true).apply { text = name },
                    LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
                if (live) addView(Ui.text(context, 10f, Color.WHITE, bold = true).apply {
                    text = "ON AIR"
                    letterSpacing = 0.05f
                    setPadding((6 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt(), (2 * dp).toInt())
                    background = Ui.card(dp, radius = 5f, fill = Ui.LIVE, stroke = Ui.LIVE, strokeDp = 0f)
                }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = (8 * dp).toInt() })
            })
            addView(Ui.text(context, 13f, Ui.DIM, lines = 2).apply { text = rj })
        }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        contentDescription = "$time, $name, $rj" + if (live) ", on air now" else ""
    }.also { v ->
        v.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = (8 * dp).toInt() }
    }
}
