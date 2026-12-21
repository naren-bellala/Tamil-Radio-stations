package com.example.mirchiradio

import android.app.Activity
import com.example.mirchiradio.RadioHardware.Finish
import com.example.mirchiradio.RadioHardware.Part
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.view.ViewGroup
import android.widget.TextClock
import android.widget.TextView
import java.time.DayOfWeek

/** What the Radio look shows; MainActivity fills it from the same values as the Modern look. */
data class RadioState(
    val selected: Int,
    val playing: Boolean,
    val live: Boolean,
    val title: String,
    val subtitle: String,
    val next: String?,
    val status: String,
    val casting: Boolean,
    val playEnabled: Boolean,
)

/**
 * The Radio look: a retro set with a tuning dial, knobs, push buttons, bat switches and
 * station presets. Phones get a tape drawer for recordings; wide screens a built-in deck.
 * It only shows state and passes taps on: every action is MainActivity's, shared with the
 * Modern look.
 */
class RadioSkin(private val act: Activity, private val wide: Boolean, private val actions: Actions) : FrameLayout(act) {

    interface Actions {
        fun pick(index: Int)           // a preset: tune in and play
        fun tune(index: Int)           // the thumbwheel: like swiping the Modern carousel
        fun togglePlay()
        fun record()
        fun openSaved()
        fun sleep()
        fun cast()
        fun share()
        fun wrongShow()
        fun editSchedule(station: Int, day: DayOfWeek, show: Show?)
        fun setVolume(level: Int)
        fun openRecording(item: Recordings.Item)
        fun shareRecording(item: Recordings.Item)
        fun deleteRecording(item: Recordings.Item)
        fun allowStorage()
        fun openSettings()
        fun openUpdate()
    }

    private val dp = resources.displayMetrics.density
    private val compact = resources.configuration.screenWidthDp < 390 ||
        (wide && resources.configuration.screenWidthDp < 825)
    private val shortScreen = resources.configuration.screenHeightDp < 500
    /** Phones under 400dp wide, where the name plate, clock and cog share a tight row. */
    private val narrow = resources.configuration.screenWidthDp < 400
    private fun trim(finish: Finish) = RadioHardware.panel(resources, finish)
    private fun px(v: Float) = (v * dp).toInt()
    private val order = RadioMath.dialOrder(Stations.all.map { it.title })
    private val short = mapOf("radio-city" to "CITY", "big-fm" to "BIG", "suryan-fm" to "SURYAN", "radio-mirchi" to "MIRCHI", "hello-fm" to "HELLO")
    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    private var state: RadioState? = null
    private var shownStation = -1
    /** Where the thumbwheel is heading while it's still being turned. */
    private var tuneTarget = -1
    private val commitTune = Runnable { if (tuneTarget >= 0) actions.tune(tuneTarget); tuneTarget = -1 }
    private var volumeMax = 15
    private var volumeLevel = 0
    private var volumeAngle = -135f
    private var recBlink = false

    // ---- Views ----
    private val onAir = View(act)
    private val streamMeter = PointerMeter(act, "STREAM")
    private val levelMeter = PointerMeter(act, "VOLUME")
    private val updateTag = TextView(act)
    private val clock = TextClock(act)
    private val dial = Dial(act, order.map { short[Stations.all[it].id] ?: Stations.all[it].title.substringBefore(' ').uppercase() },
        order.map { RadioMath.frequency(Stations.all[it].title)?.toString() ?: "" })
    private val logo = ImageView(act)
    private val noise = StaticNoise(act)
    private val dStation = screenText(13.5f, Color.rgb(0xFF, 0xD3, 0x8A), bold = true)
    private val dShow = screenText(14f, RadioPaint.SCREEN_TEXT, lines = 2)
    private val dBar = Progress(act)
    private val dTill = screenText(11f, RadioPaint.SCREEN_DIM)
    private val dNextHead = screenText(10.5f, RadioPaint.SCREEN_HEAD, bold = true).apply { text = "NEXT"; letterSpacing = 0.08f }
    private val dNext = screenText(13f, RadioPaint.SCREEN_TEXT, lines = 2)
    private val dStatus = screenText(11f, RadioPaint.SCREEN_DIM, lines = 2)
    private val rec = PushButton(act, PushButton.Kind.RECORD)
    private val play = PushButton(act, PushButton.Kind.PLAY_STOP)
    private val tuning = TuningWheel(act, ::stepTuning)
    private val volume = Knob(act)
    private val volumeLabel = label("VOLUME")
    private val counter = TextView(act)
    private val switches = mutableMapOf<String, BatSwitch>()
    private val presetButtons = mutableMapOf<Int, PushButton>()
    private val presetCards = mutableMapOf<Int, LinearLayout>()
    private val presetTexts = mutableMapOf<Int, Triple<TextView, Progress, TextView>>()
    private val deckReels = Reels(act)
    private val deckList = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val content: View

    // Slide-up panels (phone: schedule and tapes; wide screens: schedule).
    private val scrim = View(act)
    private var openSheet: Sheet? = null
    private val scheduleView = ScheduleView(act) { i, day, show -> actions.editSchedule(i, day, show) }
    private val scheduleSheet = Sheet("SCHEDULE", "India time") { addView(scheduleView) }
    private val tapeList = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val tapesSheet = Sheet("TAPES", "Music/${Recorder.FOLDER}") { addView(tapeList) }

    init {
        RadioSounds.init(act)
        // The whole set shows, wooden bezel and all, standing a little in from the screen's edges.
        setBackgroundColor(RadioPaint.BACKDROP)
        content = (if (wide) buildWide() else buildPhone()).also { letShadowsShow(it) }
        val rim = if (wide) 16f else 12f
        val cabinet = FrameLayout(act).apply {
            background = RadioPaint.cabinet(dp, radius = if (wide) 26f else 22f, rim = rim)
            val inset = px(rim - 4f)
            setPadding(inset, inset, inset, inset)
            addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
        val margin = px(if (wide) 10f else 6f)
        addView(cabinet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(margin, margin, margin, margin) })
        scrim.apply {
            setBackgroundColor(Color.argb(0x77, 0, 0, 0))
            visibility = GONE
            isClickable = true
            contentDescription = "Close"
            setOnClickListener { closePanels() }
        }
        addView(scrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        for (s in listOf(scheduleSheet, tapesSheet)) {
            s.visibility = GONE
            addView(s, LayoutParams(if (wide) px(640f) else LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        }
        setOnApplyWindowInsetsListener { _, insets ->
            val (l, t, r, b) = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()).let { listOf(it.left, it.top, it.right, it.bottom) }
            } else {
                @Suppress("DEPRECATION")
                listOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            setPadding(l, t, r, b)
            insets
        }
        if (wide) refreshTapes()
    }

    // ---------------- Layout ----------------

    private fun buildPhone(): View {
        val col = column().apply {
            if (shortScreen) addView(header(), gap())
            addView(nowPanel(), gap())
            addView(controlsPanel(), gap())
            addView(counterPanel(), gap())
            addView(switchPanel(listOf("SCHEDULE", "TAPES", "SLEEP", "CAST", "SHARE", "WRONG\nSHOW?")), gap())
            addView(presetsPanel(), gap())
        }
        return column().apply {
            setPadding(px(10f), px(10f), px(10f), px(12f))
            if (!shortScreen) addView(header())
            addView(dialPanel(), gap())
            addView(ScrollWindow(ScrollView(act).apply { addView(col); isVerticalScrollBarEnabled = false }),
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    private fun buildWide(): View {
        val left = column().apply {
            addView(presetsPanel())
            addView(deckPanel(), gap())
        }
        val details = column().apply {
            addView(nowPanel())
            addView(switchPanel(listOf("SCHEDULE", "SLEEP", "CAST", "SHARE", "WRONG\nSHOW?")), gap())
            addView(counterPanel(), gap())
            if (shortScreen) addView(header(), gap())
        }
        fun scroll(v: View) = ScrollWindow(ScrollView(act).apply {
            addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        })
        // Keep the wheel and volume knob and both keys outside the scrolling content, even when
        // a landscape window has only enough height for one line of show info.
        val right = column().apply {
            addView(controlsPanel(), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(scroll(details), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = px(5f) })
        }
        return column().apply {
            setPadding(px(16f), px(14f), px(16f), px(16f))
            if (!shortScreen) addView(header())
            addView(dialPanel(), gap())
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(scroll(left), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
                addView(right, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = px(5f) })
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = px(10f) })
        }
    }

    /** The name plate: the lamp, "Chennai Vanoli" in Tamil, the clock and the Settings cog. */
    private fun header(): View {
        onAir.background = lamp(false)
        val onAirBox = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            addView(onAir, LinearLayout.LayoutParams(px(11f), px(11f)))
            addView(label("ON\nAIR", 8f).apply { gravity = Gravity.CENTER; setLines(2) },
                LinearLayout.LayoutParams(px(28f), LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        val name = TextView(act).apply {
            text = "சென்னை வானொலி"
            contentDescription = "Chennai Vanoli"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0x3A, 0x2A, 0x12))
            setShadowLayer(0.8f * dp, 0f, 0.8f * dp, 0x66FFF4D6)   // engraved: lit lower lip
            gravity = Gravity.CENTER
            maxLines = 1
            // Shrinks to fit on narrow phones rather than cutting the name off.
            setAutoSizeTextTypeUniformWithConfiguration(10, 20, 1, TypedValue.COMPLEX_UNIT_SP)
            setPadding(px(4f), 0, px(4f), 0)
        }
        clock.apply {
            typeface = mono
            gravity = Gravity.CENTER
            setAutoSizeTextTypeUniformWithConfiguration(8, 14, 1, TypedValue.COMPLEX_UNIT_SP)
            setTextColor(RadioPaint.SCREEN_TEXT)
            setPadding(px(8f), px(6f), px(8f), px(6f))
            background = trim(Finish.GLASS)
            maxLines = 1
        }
        setClock(RadioClock.saved(act))
        updateTag.apply { tag(this, "⬆ UPDATE"); visibility = GONE; setOnClickListener { actions.openUpdate() } }
        val cog = CogKnob(act).apply {
            setOnClickListener { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); RadioSounds.play(RadioSounds.Kind.KEY); actions.openSettings() }
        }
        val ends = px(if (narrow) 8f else 12f)
        val plate = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = raised(Finish.PLATE, lift = 1.3f)
            setPadding(ends, px(6f), ends, px(6f))
            addView(onAirBox, LinearLayout.LayoutParams(px(28f), LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(name, LinearLayout.LayoutParams(0, px(36f), 1f).apply { marginStart = px(4f); marginEnd = px(4f) })
            addView(clock, LinearLayout.LayoutParams(px(if (wide) 150f else if (narrow) 88f else 104f), px(34f)).apply { marginEnd = px(6f) })
            addView(cog, LinearLayout.LayoutParams(px(38f), px(38f)))
        }
        return column().apply {
            addView(plate, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(54f)))
            // Only shows when there's an update.
            addView(updateTag, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { gravity = Gravity.END; topMargin = px(6f) })
        }
    }

    /** Shows India time or the phone's own time on the radio's clock. */
    fun setClock(zone: RadioClock.Zone) {
        clock.timeZone = zone.timeZone
        clock.format12Hour = zone.pattern
        clock.format24Hour = zone.pattern
        clock.contentDescription = zone.label
    }

    private fun dialPanel() = panel().apply {
        background = raised(Finish.METAL)
        orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val meters = LinearLayout(act).apply {
            for (meter in listOf(streamMeter, levelMeter)) {
                addView(meter, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
                    .apply { if (meter === levelMeter) marginStart = px(6f) })
            }
        }
        val heightPx = px(if (shortScreen) 58f else 72f)
        if (wide) {
            addView(meters, LinearLayout.LayoutParams(px(if (compact) 166f else 210f), heightPx))
            addView(dial, LinearLayout.LayoutParams(0, heightPx, 1f).apply { marginStart = px(8f) })
        } else {
            addView(meters, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(50f)))
            addView(dial, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(64f))
                .apply { topMargin = px(5f) })
        }
    }

    private fun nowPanel(): View {
        val bezelSize = px(if (compact) 82f else if (wide) 132f else 108f)
        val bezel = FrameLayout(act).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Color.rgb(0xF6, 0xE4, 0xAE), RadioPaint.BRASS, RadioPaint.BRASS_DARK)).apply { cornerRadius = 22 * dp }
            elevation = 3 * dp
            val face = FrameLayout(act).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.rgb(0xFF, 0xF6, 0xDC), Color.rgb(0xEA, 0xD9, 0xAD))).apply { cornerRadius = 16 * dp }
                addView(DialRing(act), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                logo.scaleType = ImageView.ScaleType.CENTER_CROP
                Ui.round(logo, 12 * dp)
                logo.elevation = 2 * dp
                addView(logo, LayoutParams((bezelSize * 0.52f).toInt(), (bezelSize * 0.52f).toInt(), Gravity.CENTER))
            }
            addView(face, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(px(7f), px(7f), px(7f), px(7f)) })
        }
        val display = FrameLayout(act).apply {
            background = trim(Finish.GLASS)
            addView(column().apply {
                setPadding(px(11f), px(10f), px(11f), px(10f))
                addView(dStation.apply { maxLines = 2 })
                addView(screenText(10.5f, RadioPaint.SCREEN_HEAD, bold = true).apply { text = "NOW ON AIR"; letterSpacing = 0.08f },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(5f) })
                addView(dShow)
                addView(dBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(5f)).apply { topMargin = px(6f) })
                addView(dTill)
                addView(dNextHead, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(5f) })
                addView(dNext)
                addView(dStatus, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(4f) })
            })
            addView(noise, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        return panel().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = raised(Finish.METAL)
            addView(bezel, LinearLayout.LayoutParams(bezelSize, bezelSize).apply { marginEnd = px(10f) })
            addView(display, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun controlsPanel(): View {
        rec.contentDescription = "Record"
        rec.setOnClickListener { actions.record() }
        play.setOnClickListener { actions.togglePlay() }
        volume.onTurn = { d -> turnVolume(d) }
        volume.onTap = { side -> setLevel(volumeLevel + side * maxOf(1, volumeMax / 15)) }
        fun cell(v: View, w: Int, h: Int, name: String, caption: TextView = label(name)) = column().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            if (wide) {
                caption.maxLines = 1
                caption.setAutoSizeTextTypeUniformWithConfiguration(7, 10, 1, TypedValue.COMPLEX_UNIT_SP)
                addView(caption, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(17f)))
            } else addView(caption)
            v.minimumWidth = px(w * 10f)
            addView(v, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, px(h.toFloat())).apply {
                topMargin = px(3f)
            })
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, w.toFloat()).apply {
                marginStart = px(3f)
                marginEnd = px(3f)
            }
        }
        return panel().apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = raised(Finish.METAL)
            if (wide) setPadding(px(5f), px(6f), px(5f), px(6f))
            addView(cell(play, if (wide) 10 else 12, 66, "STOP / PLAY"))
            addView(cell(rec, 10, 66, "RECORD"))
            addView(cell(tuning, if (wide && compact) 14 else 18, 66, "FINE TUNE"))
            if (wide) addView(cell(volume, 12, if (shortScreen) 74 else 88, "VOLUME", volumeLabel))
        }
    }

    private fun counterPanel() = panel().apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        if (!wide) {
            val size = px(if (compact) 96f else 116f)
            addView(column().apply {
                gravity = Gravity.CENTER_HORIZONTAL
                addView(volume, LinearLayout.LayoutParams(size, size))
                addView(volumeLabel)
            }, LinearLayout.LayoutParams(size, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        counter.apply {
            typeface = mono
            setTextColor(RadioPaint.SCREEN_TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            setPadding(px(10f), px(9f), px(10f), px(9f))
            background = trim(Finish.GLASS)
            setOnClickListener { actions.openSaved() }
        }
        addView(column().apply {
            addView(counter)
            addView(Grille(act), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT,
                px(if (compact) 52f else 68f)).apply { topMargin = px(5f) })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { if (!wide) marginStart = px(8f) })
    }

    private fun switchPanel(names: List<String>) = panel().apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(px(4f), px(10f), px(4f), px(6f))
        for (n in names) {
            val momentary = n == "SHARE" || n.startsWith("WRONG")
            val sw = BatSwitch(act, n, momentary).apply {
                onFlip = when (n) {
                    "SCHEDULE" -> { { toggle(scheduleSheet) } }
                    "TAPES" -> { { toggle(tapesSheet) } }
                    "SLEEP" -> { { actions.sleep() } }
                    "CAST" -> { { actions.cast() } }
                    "SHARE" -> { { actions.share() } }
                    else -> { { actions.wrongShow() } }
                }
            }
            switches[n.substringBefore('\n')] = sw
            addView(sw, LinearLayout.LayoutParams(0, px(81f), 1f))
        }
    }

    private fun presetsPanel(): View = column().apply {
        setPadding(px(10f), px(10f), px(10f), px(4f))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(0x96, 0xAB, 0x9C), Color.rgb(0x7F, 0x95, 0x85)))
            .apply { cornerRadius = 12 * dp; setStroke(px(1f), Color.argb(0x40, 255, 255, 255)) }
        addView(object : FrameLayout(act) {
            init {
                setWillNotDraw(false)
                addView(label("STATION PRESETS · ON AIR NOW", 11f, RadioPaint.INK).apply {
                    setPadding(px(16f), px(2f), px(16f), px(2f))
                })
            }

            override fun onDraw(canvas: Canvas) {
                val r = 6 * dp
                val cy = height / 2f
                val slot = android.graphics.RectF(0f, cy - r, 2 * r, cy + r)
                RadioHardware.draw(resources, canvas, Part.SCREW, slot, r)
                slot.offset(width - 2 * r, 0f)
                RadioHardware.draw(resources, canvas, Part.SCREW, slot, r)
            }
        },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(8f) })
        for (i in Stations.all.indices) {
            val st = Stations.all[i]
            val button = PushButton(act, PushButton.Kind.PRESET).apply {
                lens = when (st.id) {
                    "radio-mirchi" -> Part.RED
                    "radio-city" -> Part.BLUE
                    "hello-fm" -> Part.VIOLET
                    else -> Part.AMBER
                }
                importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                setOnClickListener {
                    if (tuneTarget >= 0) {
                        removeCallbacks(commitTune)
                        tuneTarget = -1
                        // Re-selecting the playing station may not trigger a player callback.
                        state?.takeIf { it.selected == i }?.let { render(it) }
                    }
                    actions.pick(i)
                }
            }
            val name = TextView(act).apply { text = st.title; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(0xF2, 0xE2, 0xC0)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            val show = TextView(act).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setTextColor(Color.rgb(0xCB, 0xB5, 0x8E)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            val bar = Progress(act)
            val till = TextView(act).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f); setTextColor(RadioPaint.SCREEN_DIM); maxLines = 1; gravity = Gravity.END }
            presetTexts[i] = Triple(show, bar, till)
            val card = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(11f), px(10f), px(11f), px(10f))
                addView(ImageView(act).apply {
                    setImageBitmap(Ui.logo(i)); scaleType = ImageView.ScaleType.CENTER_CROP; Ui.round(this, 7 * dp)
                }, LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(9f) })
                addView(column().apply {
                    name.maxLines = 2
                    addView(name)
                    addView(show)
                    if (compact) {
                        addView(bar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, px(3f)))
                        addView(till)
                    }
                }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                if (!compact) addView(column().apply {
                    addView(bar, LinearLayout.LayoutParams(px(62f), px(4f)).apply { bottomMargin = px(4f); gravity = Gravity.END })
                    addView(till, LinearLayout.LayoutParams(px(70f), LinearLayout.LayoutParams.WRAP_CONTENT))
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = px(6f) })
            }
            presetButtons[i] = button
            presetCards[i] = card
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                isFocusable = true
                setOnClickListener { button.performClick() }
                // Pressing anywhere on the row presses the button.
                setOnTouchListener { _, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> button.isPressed = true
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> button.isPressed = false
                    }
                    false
                }
                addView(button, LinearLayout.LayoutParams(px(58f), px(54f)).apply { marginEnd = px(10f) })
                addView(card, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(8f) })
        }
    }

    private fun deckPanel(): View = column().apply {
        setPadding(px(12f), px(12f), px(12f), px(12f))
        background = drawerBackground()
        addView(LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(TextView(act).apply { text = "TAPE DECK"; letterSpacing = 0.15f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.rgb(0xF6, 0xD4, 0x8D)) },
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(TextView(act).apply { text = "Music/${Recorder.FOLDER}"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setTextColor(RadioPaint.SCREEN_DIM) })
        })
        addView(deckReels, LinearLayout.LayoutParams(px(180f), px(40f)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(10f); bottomMargin = px(12f) })
        addView(deckList)
    }

    // ---------------- State ----------------

    fun render(s: RadioState) {
        state = s
        val st = Stations.all[s.selected]
        val slot = order.indexOf(s.selected)
        if (s.selected != shownStation && tuneTarget < 0) {
            val first = shownStation < 0
            shownStation = s.selected
            dial.moveTo(slot, animate = !first)
            logo.setImageBitmap(Ui.logo(s.selected))
            if (!first) tuned()
        }
        onAir.background = lamp(s.live)
        when {
            s.live -> streamMeter.indicate(0.84f, "Live")
            s.playing -> streamMeter.indicate(0.5f, "Buffering")
            else -> streamMeter.indicate(0f, "Stopped")
        }
        dStation.text = SpannableStringBuilder(s.title).apply {
            if (s.live) { append(" · "); val a = length; append("LIVE"); setSpan(ForegroundColorSpan(Color.rgb(0xFF, 0x6A, 0x4D)), a, length, 0) }
        }
        dShow.text = s.subtitle
        val show = Schedule.current(st.id)
        dBar.fraction = show?.let { Schedule.progress(it) }
        dBar.visibility = if (show != null) VISIBLE else GONE
        dTill.text = show?.let { Schedule.endLabel(it) }.orEmpty()
        dTill.visibility = if (show != null) VISIBLE else GONE
        dNext.text = s.next.orEmpty().removePrefix("Next: ")
        dNext.visibility = if (s.next.isNullOrEmpty()) GONE else VISIBLE
        dNextHead.visibility = dNext.visibility
        dStatus.text = s.status
        play.glyph = if (s.playing) PushButton.Glyph.STOP else PushButton.Glyph.PLAY
        play.contentDescription = if (s.playing) "Stop" else "Play"
        play.isEnabled = s.playEnabled
        switches["CAST"]?.apply { on = s.casting; sub = if (s.casting) "ON" else null }
        for (i in order) {
            val on = i == s.selected
            presetButtons[i]?.apply { latched = on; lit = on }
            presetCards[i]?.let { card ->
                if (card.background == null || card.isSelected != on) {
                    card.isSelected = on
                    card.background = trim(if (on) Finish.GOLD else Finish.GLASS)
                }
            }
            val cur = Schedule.current(Stations.all[i].id)
            presetTexts[i]?.let { (showText, bar, till) ->
                showText.text = Stations.subtitleNow(Stations.all[i])
                bar.fraction = cur?.let { Schedule.progress(it) }
                bar.visibility = if (cur != null) VISIBLE else INVISIBLE
                till.text = cur?.let { Schedule.endLabel(it) }.orEmpty()
            }
            (presetCards[i]?.parent as? View)?.contentDescription =
                "${Stations.all[i].title}, ${Stations.subtitleNow(Stations.all[i])}" + if (on) ", selected" else ""
        }
        if (scheduleSheet.visibility == VISIBLE) scheduleView.update(s.selected)
    }

    /** The REC button and counter (and the deck's reels), from the recorder. */
    fun renderRecording() {
        val time = Recording.duration(Recorder.elapsedMs)
        val size = Recording.size(Recorder.bytes)
        val saved = Recorder.lastSaved
        when (Recorder.state) {
            Recorder.State.RECORDING -> {
                recBlink = !recBlink
                rec.latched = true; rec.lit = recBlink; rec.isEnabled = true
                rec.contentDescription = "Stop recording"
                counter.text = "● REC  $time · $size\n${Stations.all.getOrNull(Recorder.stationIndex)?.title.orEmpty()} · stops at ${Recording.duration(Recording.LIMIT_MS)}"
                counter.contentDescription = "Recording, $time, $size"
                counter.isClickable = false
            }
            Recorder.State.SAVING -> {
                rec.latched = true; rec.lit = false; rec.isEnabled = false
                counter.text = "SAVING…  $time · $size"
                counter.isClickable = false
            }
            Recorder.State.IDLE -> {
                rec.latched = false; rec.lit = false; rec.isEnabled = true
                rec.contentDescription = "Record"
                counter.text = listOfNotNull(
                    if (saved != null) "SAVED  $time · $size" + (if (saved.uri != null) " · TAP TO PLAY" else "") else "--:--",
                    Recorder.message ?: "RECORDER · Music/${Recorder.FOLDER}",
                ).joinToString("\n")
                counter.contentDescription = if (saved?.uri != null) "Saved recording, $time. Tap to play" else null
                counter.isClickable = saved?.uri != null
            }
        }
        deckReels.spinning = Recorder.state == Recorder.State.RECORDING
    }

    fun renderSleep() {
        switches["SLEEP"]?.apply {
            on = SleepTimer.isSet
            sub = if (SleepTimer.isSet) "${SleepTimer.minutesLeft}m" else null
        }
    }

    /** The volume knob shows [level] out of [max] (the phone's music volume, or a speaker's 0-100). */
    fun setVolume(level: Int, max: Int) {
        volumeMax = maxOf(1, max)
        volumeLevel = level.coerceIn(0, volumeMax)
        // While a finger turns the knob it follows the finger, not the stepped level.
        if (!volume.isPressed) {
            volumeAngle = RadioMath.angleFromVolume(volumeLevel, volumeMax)
            volume.angle = volumeAngle
        }
        val pct = volumeLevel * 100 / volumeMax
        levelMeter.indicate(volumeLevel.toFloat() / volumeMax, "$pct percent")
        volumeLabel.text = "VOLUME $pct%"
        volume.contentDescription = "Volume $pct percent"
    }

    fun showUpdate(version: String) {
        updateTag.text = "⬆ UPDATE v$version"
        updateTag.contentDescription = "Update available, version $version. Opens the download page."
        updateTag.visibility = VISIBLE
    }

    /** Re-reads the recordings for whatever shows them (the deck, or the drawer if open). */
    fun refreshTapes() {
        if (wide || tapesSheet.visibility == VISIBLE) setRecordings(Recordings.list(act))
    }

    fun refreshSchedule() { state?.let { if (scheduleSheet.visibility == VISIBLE) scheduleView.update(it.selected) } }

    private fun setRecordings(items: List<Recordings.Item>?) {
        val list = if (wide) deckList else tapeList
        list.removeAllViews()
        val lp = { LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(12f) } }
        when {
            items == null -> list.addView(slot("Recordings are saved in Music/${Recorder.FOLDER}.\nTap here to allow Tamil Radio to list them.").apply {
                isClickable = true; setOnClickListener { actions.allowStorage() }
            }, lp())
            items.isEmpty() -> list.addView(slot("No tapes yet.\nPress RECORD to record the station you're on, up to 1 hour."), lp())
            else -> items.forEach { list.addView(cassette(it), lp()) }
        }
    }

    /** Back: closes an open panel. True if there was one. */
    fun closePanels(): Boolean {
        val s = openSheet ?: return false
        slide(s, open = false)
        return true
    }

    // ---------------- Behaviour ----------------

    /** The station changed: static on the display and the logo settles in. */
    private fun tuned() {
        noise.burst()
        if (RadioPaint.animationsOn()) {
            logo.alpha = 0f; logo.scaleX = 0.85f; logo.scaleY = 0.85f
            logo.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(250).setDuration(250).start()
        }
    }

    /** Moves the needle now; tells the player once the wheel has rested for a moment. */
    private fun stepTuning(steps: Int) {
        val from = if (tuneTarget >= 0) tuneTarget else state?.selected ?: return
        val to = RadioMath.step(order, from, steps)
        tuning.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        RadioSounds.play(RadioSounds.Kind.TICK)
        if (to == from) return
        tuneTarget = to
        dial.moveTo(order.indexOf(to), animate = true)
        logo.setImageBitmap(Ui.logo(to))
        tuned()
        shownStation = to
        removeCallbacks(commitTune)
        postDelayed(commitTune, 350)
    }

    private fun turnVolume(d: Float) {
        volumeAngle = (volumeAngle + d).coerceIn(-RadioMath.SWEEP / 2, RadioMath.SWEEP / 2)
        volume.angle = volumeAngle
        val v = RadioMath.volumeFromAngle(volumeAngle, volumeMax)
        if (v != volumeLevel) {
            if (RadioSounds.volumeTick(volumeLevel, v, volumeMax)) RadioSounds.play(RadioSounds.Kind.TICK_FINE)
            volumeLevel = v
            actions.setVolume(v)
            setVolume(v, volumeMax)
        }
    }

    private fun setLevel(v: Int) {
        val level = v.coerceIn(0, volumeMax)
        if (level != volumeLevel) RadioSounds.play(RadioSounds.Kind.TICK_FINE)
        actions.setVolume(level)
        setVolume(level, volumeMax)
    }

    private fun toggle(sheet: Sheet) {
        if (openSheet == sheet) { slide(sheet, open = false); return }
        openSheet?.let { slide(it, open = false) }
        slide(sheet, open = true)
    }

    private fun slide(sheet: Sheet, open: Boolean) {
        val sw = switches[if (sheet == scheduleSheet) "SCHEDULE" else "TAPES"]
        if (open) {
            openSheet = sheet
            sw?.on = true
            if (sheet == scheduleSheet) state?.let { scheduleView.update(it.selected) } else setRecordings(Recordings.list(act))
            (sheet.layoutParams as LayoutParams).topMargin = (height * 0.25f).toInt()
            sheet.visibility = VISIBLE
            scrim.visibility = VISIBLE
            RadioSounds.play(RadioSounds.Kind.SLIDE)
            sheet.requestLayout()
            if (RadioPaint.animationsOn()) {
                sheet.translationY = height.toFloat()
                scrim.alpha = 0f
                scrim.animate().alpha(1f).setDuration(250).start()
                sheet.animate().translationY(0f).setDuration(450).setInterpolator(OvershootInterpolator(0.8f)).start()
            } else sheet.translationY = 0f
            sheet.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED)
        } else {
            if (openSheet == sheet) openSheet = null
            sw?.on = false
            val done = { sheet.visibility = GONE; if (openSheet == null) scrim.visibility = GONE }
            if (RadioPaint.animationsOn()) {
                if (openSheet == null) scrim.animate().alpha(0f).setDuration(250).start()
                sheet.animate().translationY(height.toFloat()).setDuration(300).withEndAction(done).start()
            } else done()
        }
    }

    // ---------------- Pieces ----------------

    /** A slide-up drawer with a title bar; drag the bar down (or tap ✕) to close. */
    private inner class Sheet(title: String, sub: String, fill: LinearLayout.() -> Unit) : LinearLayout(act) {
        init {
            orientation = VERTICAL
            background = drawerBackground()
            elevation = 16 * dp
            isClickable = true      // taps on the drawer don't fall through to the scrim
            var downY = 0f
            val bar = LinearLayout(act).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(16f), px(12f), px(8f), px(6f))
                addView(TextView(act).apply { text = title; letterSpacing = 0.2f; typeface = Typeface.DEFAULT_BOLD; setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setTextColor(Color.rgb(0xF6, 0xD4, 0x8D)) })
                addView(TextView(act).apply { text = "  ·  $sub"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setTextColor(RadioPaint.SCREEN_DIM) },
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(TextView(act).apply {
                    text = "✕"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); setTextColor(Color.rgb(0xF6, 0xD4, 0x8D))
                    gravity = Gravity.CENTER; contentDescription = "Close $title"
                    isClickable = true; setOnClickListener { slide(this@Sheet, open = false) }
                }, LayoutParams(px(44f), px(44f)))
                setOnTouchListener { _, e ->
                    when (e.actionMasked) {
                        MotionEvent.ACTION_DOWN -> downY = e.rawY
                        MotionEvent.ACTION_MOVE -> this@Sheet.translationY = (e.rawY - downY).coerceAtLeast(0f)
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                            if (e.rawY - downY > 80 * dp) slide(this@Sheet, open = false)
                            else this@Sheet.animate().translationY(0f).setDuration(200).start()
                    }
                    true
                }
            }
            addView(bar)
            addView(ScrollView(act).apply {
                addView(LinearLayout(act).apply {
                    orientation = VERTICAL
                    setPadding(px(12f), px(4f), px(12f), px(16f))
                    fill()
                })
            }, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
    }

    /** A recording as a cassette: a label in the station's colour, the reels, and PLAY / SHARE / ERASE. */
    private fun cassette(item: Recordings.Item): View {
        val station = Stations.all.getOrNull(item.parts.station)
        val stripe = if (station != null) Ui.accent(item.parts.station) else RadioPaint.BRASS
        val l1 = item.parts.show ?: station?.title ?: item.name
        val l2 = listOfNotNull(
            station?.title.takeIf { item.parts.show != null },
            item.parts.time?.let { Recording.whenLabel(it, Schedule.now().toLocalDate()) },
            item.durationMs.takeIf { it > 0 }?.let(Recording::duration),
            Recording.size(item.bytes),
        ).joinToString(" · ")
        val reels = Reels(act)
        val label = column().apply {
            setPadding(px(8f), px(10f), px(8f), px(8f))
            background = android.graphics.drawable.LayerDrawable(arrayOf(
                GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(0xFB, 0xF3, 0xDC), Color.rgb(0xEF, 0xE0, 0xB8))).apply { cornerRadius = 5 * dp },
                GradientDrawable().apply { setColor(stripe); cornerRadii = floatArrayOf(5 * dp, 5 * dp, 5 * dp, 5 * dp, 0f, 0f, 0f, 0f) },
            )).apply { setLayerHeight(1, px(6f)) }
            addView(TextView(act).apply {
                text = l1; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); typeface = Typeface.create("casual", Typeface.BOLD)
                setTextColor(RadioPaint.INK); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
            })
            addView(TextView(act).apply { text = l2; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); setTextColor(RadioPaint.INK_SOFT); maxLines = 2 })
        }
        fun key(text: String, red: Boolean, onClick: () -> Unit) = TextView(act).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.05f
            setTextColor(RadioPaint.INK)
            gravity = Gravity.CENTER
            setPadding(px(12f), px(8f), px(12f), px(8f))
            background = keycap(red)
            elevation = 3 * dp
            contentDescription = "${text.lowercase().replaceFirstChar { it.uppercase() }} $l1"
            isClickable = true
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { v.translationY = 3 * dp; v.elevation = 0f }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { v.translationY = 0f; v.elevation = 3 * dp }
                }
                false
            }
            setOnClickListener { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); RadioSounds.play(RadioSounds.Kind.KEY); onClick() }
        }
        return column().apply {
            setPadding(px(10f), px(9f), px(10f), px(10f))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(0x4A, 0x44, 0x40), Color.rgb(0x2F, 0x2A, 0x27)))
                .apply { cornerRadius = 10 * dp }
            elevation = 3 * dp
            addView(label)
            addView(reels, LinearLayout.LayoutParams(px(160f), px(32f)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = px(8f) })
            addView(LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                val gap = { LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = px(5f); marginEnd = px(5f) } }
                addView(key("▶ PLAY", false) {
                    reels.spinning = true
                    postDelayed({ reels.spinning = false }, 1500)
                    actions.openRecording(item)
                }, gap())
                addView(key("SHARE", false) { actions.shareRecording(item) }, gap())
                addView(key("ERASE", true) { actions.deleteRecording(item) }, gap())
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(10f) })
        }
    }

    private fun slot(text: String) = TextView(act).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(Color.rgb(0x8A, 0x75, 0x56))
        gravity = Gravity.CENTER
        setPadding(px(16f), px(20f), px(16f), px(20f))
        background = GradientDrawable().apply { cornerRadius = 10 * dp; setStroke(px(2f), Color.rgb(0x5F, 0x4F, 0x42), 8 * dp, 5 * dp) }
    }

    private fun keycap(red: Boolean) = android.graphics.drawable.LayerDrawable(arrayOf(
        GradientDrawable().apply { cornerRadius = 7 * dp; setColor(Color.rgb(0x6E, 0x66, 0x5C)) },
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            if (red) intArrayOf(Color.rgb(0xF2, 0xD5, 0xCF), Color.rgb(0xC9, 0xA3, 0x9B)) else intArrayOf(Color.rgb(0xE9, 0xE4, 0xDC), Color.rgb(0xB9, 0xB2, 0xA7)))
            .apply { cornerRadius = 7 * dp },
    )).apply { setLayerInset(1, 0, 0, 0, px(3f)) }

    private fun drawerBackground() = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.rgb(0x3B, 0x30, 0x29), Color.rgb(0x24, 0x1C, 0x16)))
        .apply { cornerRadius = 18 * dp; setStroke(px(3f), Color.rgb(0x5F, 0x40, 0x26)) }

    private fun lamp(on: Boolean) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        gradientType = GradientDrawable.RADIAL_GRADIENT
        gradientRadius = 7 * dp
        colors = if (on) intArrayOf(Color.rgb(0xFF, 0xF2, 0xC4), RadioPaint.AMBER, Color.rgb(0xA3, 0x5B, 0x00))
            else intArrayOf(Color.rgb(0xB9, 0xA7, 0x8A), Color.rgb(0x6B, 0x5A, 0x45))
    }

    private fun tag(v: TextView, text: String) = v.apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.08f
        setTextColor(Color.rgb(0x3A, 0x2A, 0x12))
        setPadding(px(10f), px(6f), px(10f), px(6f))
        background = RadioPaint.brass(dp, 12f)
        isClickable = true
        isFocusable = true
    }

    private fun panel() = column().apply {
        setPadding(px(8f), px(8f), px(8f), px(8f))
        background = Raised(RadioPaint.cream(dp), dp, 12 * dp)
    }

    /** A sampled finish, raised off the cabinet. */
    private fun raised(finish: Finish, lift: Float = 1f) = Raised(trim(finish), dp, finish.edge * dp, lift)

    /**
     * Panels cast their shadows into the gaps between them, so the layouts holding them
     * mustn't clip. Scrolling views keep clipping, or content would spill past them.
     */
    private fun letShadowsShow(v: View) {
        if (v !is ViewGroup) return
        if (v !is ScrollView && v !is android.widget.HorizontalScrollView && v !is ScrollWindow) { v.clipChildren = false; v.clipToPadding = false }
        for (i in 0 until v.childCount) letShadowsShow(v.getChildAt(i))
    }

    private fun column() = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    /**
     * Holds a scrolling area and clips it to its own edges. The layouts around it don't clip
     * (so panel shadows show), and without this, content scrolled past the top would draw
     * over the panels above it instead of going under them.
     */
    private class ScrollWindow(scroll: ScrollView) : FrameLayout(scroll.context) {
        init { addView(scroll, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }
    }

    private fun gap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = px(5f) }

    private fun label(t: String, sp: Float = 10f, color: Int = RadioPaint.INK_SOFT) = TextView(act).apply {
        text = t
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        typeface = Typeface.DEFAULT_BOLD
        letterSpacing = 0.06f
        setTextColor(color)
        gravity = Gravity.CENTER
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun screenText(sp: Float, color: Int, bold: Boolean = false, lines: Int = 1) = TextView(act).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        maxLines = lines
        ellipsize = android.text.TextUtils.TruncateAt.END
    }

    /** A thin amber progress bar (how far through the show). */
    private class Progress(ctx: android.content.Context) : View(ctx) {
        var fraction: Float? = null; set(v) { field = v; invalidate() }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val r = height / 2f
            paint.color = Color.rgb(0x4A, 0x3B, 0x2C)
            c.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, paint)
            val f = fraction ?: return
            paint.color = RadioPaint.SCREEN_HEAD
            c.drawRoundRect(0f, 0f, width * f.coerceIn(0f, 1f), height.toFloat(), r, r, paint)
        }
    }

    private class DialRing(ctx: android.content.Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(c: Canvas) {
            val r = minOf(width, height) / 2f
            c.save()
            c.translate(width / 2f, height / 2f)
            paint.strokeWidth = r * 0.032f
            for (i in 0 until 100) {
                paint.color = if (i < 26) 0xffb65d39.toInt() else 0xffb99965.toInt()
                c.drawLine(0f, -r * 0.82f, 0f, -r * (if (i % 5 == 0) 0.98f else 0.92f), paint)
                c.rotate(3.6f)
            }
            c.restore()
        }
    }

    private class Grille(ctx: android.content.Context) : View(ctx) {
        private val dp = resources.displayMetrics.density
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }
        override fun onDraw(c: Canvas) {
            val box = android.graphics.RectF(0f, 0f, width.toFloat(), height.toFloat())
            paint.color = RadioPaint.BRASS_DARK
            c.drawRoundRect(box, 10 * dp, 10 * dp, paint)
            box.inset(2 * dp, 2 * dp)
            paint.color = RadioPaint.INK
            c.drawRoundRect(box, 8 * dp, 8 * dp, paint)
            box.inset(2 * dp, 2 * dp)
            RadioHardware.draw(resources, c, Part.CLOTH, box, 6 * dp)
        }
    }
}
