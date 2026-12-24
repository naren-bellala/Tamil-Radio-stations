package com.example.mirchiradio

import android.app.Activity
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
 * The Radio look: a retro set on a table, shown whole (see [RadioStage]), with a tuning dial,
 * knobs, push buttons, bat switches and a key per station. The schedule and the recordings
 * ("tapes") slide up over it. It only shows state and passes taps on: every action is
 * MainActivity's, shared with the Modern look.
 */
class RadioSkin(private val act: Activity, private val actions: Actions) : FrameLayout(act) {

    interface Actions {
        fun pick(index: Int)           // a preset: tune in and play
        fun tune(index: Int)           // the tuning knob: like swiping the Modern carousel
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
    private fun px(v: Float) = (v * dp).toInt()
    private val order = RadioMath.dialOrder(Stations.all.map { it.title })
    private val short = mapOf("radio-city" to "CITY", "big-fm" to "BIG", "suryan-fm" to "SURYAN", "radio-mirchi" to "MIRCHI", "hello-fm" to "HELLO")
    private val mono = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)

    private var state: RadioState? = null
    private var shownStation = -1
    /** Where the tuning knob is heading while it's still being turned. */
    private var tuneTarget = -1
    private val commitTune = Runnable { if (tuneTarget >= 0) actions.tune(tuneTarget); tuneTarget = -1 }
    private var volumeMax = 15
    private var volumeLevel = 0
    private var volumeAngle = -135f
    private var recBlink = false
    private var shownStatus: String? = null
    private var shownNote: String? = null

    // ---- Views ----
    private val stage = RadioStage(act)
    private val onAir = OnAirLamp()
    private val streamMeter = PointerMeter(act, stage, 0, "STREAM")
    private val levelMeter = PointerMeter(act, stage, 1, "VOLUME")
    private val updateTag = TextView(act)
    private val clock = TextClock(act)
    private val dial = Dial(act, stage, order.map { short[Stations.all[it].id] ?: Stations.all[it].title.substringBefore(' ').uppercase() },
        order.map { RadioMath.frequency(Stations.all[it].title)?.toString() ?: "" })
    private val logo = ImageView(act)
    private val noise = StaticNoise(act)
    /** The display's lines, each with its size on the phone and wide sets. */
    private val sizes = mutableListOf<Triple<TextView, Float, Float>>()
    private val dStation = screenText(14f, 22f, Color.rgb(0xFF, 0xD3, 0x8A), bold = true)
    private val dHead = screenText(8.5f, 12f, RadioPaint.SCREEN_HEAD, bold = true).apply { text = "NOW ON AIR"; letterSpacing = 0.08f }
    private val dShow = screenText(12f, 17.5f, RadioPaint.SCREEN_TEXT, lines = 2)
    private val dNextHead = screenText(8.5f, 12f, RadioPaint.SCREEN_HEAD, bold = true).apply { text = "NEXT"; letterSpacing = 0.08f }
    private val dNext = screenText(12f, 17f, RadioPaint.SCREEN_TEXT)
    private val dStatus = screenText(9f, 14f, RadioPaint.SCREEN_DIM)
    /** The recorder: time and size while recording, then "saved" (tap to play) or what went wrong. */
    private val counter = screenText(9f, 14f, Color.rgb(0xFF, 0xB2, 0x6A), bold = true)
    private val screen = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val bottomLine = LinearLayout(act)
    /** The little window beside RECORD: how long the recording is. */
    private val recTime = StageLabel(act, stage, "00:00", 14f, 22f, 0xff8a5a22.toInt()) { it.count }
    private val rec = PushButton(act, stage, record = true)
    private val play = PushButton(act, stage, record = false)
    private val tuning = TuningWheel(act, stage, ::stepTuning)
    private val volume = Knob(act, stage)
    private val volumeLabel = StageLabel(act, stage, "VOL", 12.5f, 18f, 0xffffb84a.toInt()) { it.volumeText }
    private val switches = mutableMapOf<String, BatSwitch>()
    private val keys = Stations.all.indices.map { StationKey(act, stage, it, Stations.all[it].title, Ui.logo(it)) }
    private val airRows = mutableListOf<AirRow>()

    // Slide-up panels (phone: schedule and tapes; wide screens: schedule).
    private val scrim = View(act)
    private var openSheet: Sheet? = null
    private val scheduleView = ScheduleView(act) { i, day, show -> actions.editSchedule(i, day, show) }
    private val scheduleSheet = Sheet("SCHEDULE", "India time") {
        addView(sheetHead("ON AIR NOW"))
        for (i in Stations.all.indices) addView(AirRow(i).also { airRows += it })
        addView(sheetHead("BY STATION AND DAY"))
        addView(scheduleView)
    }
    private val tapeList = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val tapesSheet = Sheet("TAPES", "Music/${Recorder.FOLDER}") { addView(tapeList) }

    init {
        RadioSounds.init(act)
        KnobFeel.init(act)
        setBackgroundColor(RadioPaint.BACKDROP)
        setWillNotDraw(false)
        addView(stage, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        fillStage()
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
            addView(s, LayoutParams(minOf(px(640f), resources.displayMetrics.widthPixels), LayoutParams.MATCH_PARENT,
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
    }

    /** The room fills the whole window, behind the system bars too. */
    override fun onDraw(c: Canvas) { super.onDraw(c); stage.drawRoom(c, stage.left.toFloat(), stage.top.toFloat()) }

    // ---------------- Layout ----------------

    private fun fillStage() = with(stage) {
        val ink = 0xff3a2609.toInt()
        put(onAir) { it.lamp }
        put(StageLabel(act, this, "ON AIR", 7f, 10f, ink) { it.onAir }.quiet()) { it.onAir }
        put(StageLabel(act, this, "சென்னை வானொலி", 16f, 26f, ink) { it.plateName }.apply { contentDescription = "Chennai Vanoli" }) { it.plateName }
        clock.apply {
            typeface = mono
            gravity = Gravity.CENTER
            setTextColor(0xffffc766.toInt())
            setPadding(0, 0, 0, 0)
            includeFontPadding = false
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(6, 40, 1, TypedValue.COMPLEX_UNIT_PX)
        }
        setClock(RadioClock.saved(act))
        put(clock) { f -> f.clock.let { Box(it.x + 4, it.y + 5, it.w - 8, it.h - 10) } }
        put(CogKnob(act, this).apply {
            setOnClickListener { performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP); RadioSounds.play(RadioSounds.Kind.KEY); actions.openSettings() }
        }) { it.cog }
        updateTag.apply {
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.rgb(0x3A, 0x2A, 0x12))
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = RadioPaint.brass(dp, 4f)
            isClickable = true
            isFocusable = true
            visibility = GONE
            setOnClickListener { actions.openUpdate() }
        }
        put(updateTag) { it.tag }
        put(streamMeter) { it.meters[0] }
        put(levelMeter) { it.meters[1] }
        put(dial) { it.dial }

        logo.scaleType = ImageView.ScaleType.CENTER_CROP
        put(logo) { it.logo }
        screen.apply {
            addView(dStation); addView(dHead); addView(dShow); addView(dNextHead); addView(dNext)
            addView(View(act), LinearLayout.LayoutParams(0, 0, 1f))
            bottomLine.apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(dStatus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(counter)
            }
            addView(bottomLine, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        counter.setOnClickListener { actions.openSaved() }
        put(screen) { it.screen }
        put(noise) { it.display }

        put(StageLabel(act, this, "STOP / PLAY", 8.5f, 10.5f) { it.playCap }.quiet()) { it.playCap }
        put(StageLabel(act, this, "RECORD", 8.5f, 10.5f) { it.recCap }.quiet()) { it.recCap }
        put(StageLabel(act, this, "REC TIME", 8.5f, 10.5f) { it.countCap }.quiet()) { it.countCap }
        put(recTime.quiet()) { it.count }
        put(volumeLabel.quiet()) { it.volumeText }
        for (i in 0 until forms.maxOf { it.heads.size }) {
            val head = { f: StageForm -> f.heads.getOrNull(i) }
            val text = forms.firstNotNullOf(head)
            put(StageLabel(act, this, text.text, text.box.h * 0.72f, text.box.h * 0.72f) { head(it)?.box ?: text.box }.quiet()) { head(it)?.box }
        }
        rec.contentDescription = "Record"
        rec.setOnClickListener { actions.record() }
        play.setOnClickListener { actions.togglePlay() }
        put(rec) { it.rec }
        put(play) { it.play }
        put(tuning) { it.wheelHit }
        volume.onTurn = { d -> turnVolume(d) }
        volume.onStep = { side -> setLevel(volumeLevel + side * maxOf(1, volumeMax / 15)) }
        put(volume) { it.knob }

        form.switches.forEachIndexed { i, part ->
            val n = part.name
            val sw = BatSwitch(act, this, i, if (n == "WRONG") "WRONG?" else n, momentary = n == "SHARE" || n == "WRONG").apply {
                onFlip = when (n) {
                    "SCHEDULE" -> { { toggle(scheduleSheet) } }
                    "TAPES" -> { { toggle(tapesSheet) } }
                    "SLEEP" -> { { actions.sleep() } }
                    "CAST" -> { { actions.cast() } }
                    "SHARE" -> { { actions.share() } }
                    else -> { { actions.wrongShow() } }
                }
            }
            if (n == "WRONG") sw.contentDescription = "Wrong show?"
            switches[n] = sw
            put(sw) { it.switches[i].box }
        }
        keys.forEachIndexed { i, key ->
            key.setOnClickListener { pick(i) }
            put(key) { it.keys.getOrNull(i)?.box }
        }

        // Lettering that Android lays out itself is sized to the picture here.
        onFit = {
            val wide = form.wide
            for ((view, phone, large) in sizes) view.setTextSize(TypedValue.COMPLEX_UNIT_PX, (if (wide) large else phone) * scale)
            updateTag.setTextSize(TypedValue.COMPLEX_UNIT_PX, 10.5f * scale)
            val side = ((if (wide) 15 else 10) * scale).toInt()
            dNext.maxLines = if (wide) 2 else 1
            screen.setPadding(side, ((if (wide) 9 else 4) * scale).toInt(), side, ((if (wide) 8 else 2) * scale).toInt())
            for (head in listOf(dHead, dNextHead)) (head.layoutParams as MarginLayoutParams).topMargin = ((if (wide) 6f else 1.5f) * scale).toInt()
            counter.setPadding(side, ((if (wide) 3 else 1) * scale).toInt(), 0, ((if (wide) 3 else 1) * scale).toInt())
            Ui.round(logo, form.logo.w * 0.18f * scale)
        }
    }

    private fun pick(i: Int) {
        if (tuneTarget >= 0) {
            removeCallbacks(commitTune)
            tuneTarget = -1
            // Re-selecting the playing station may not trigger a player callback.
            state?.takeIf { it.selected == i }?.let { render(it) }
        }
        actions.pick(i)
    }

    /** Shows India time or the phone's own time on the radio's clock. */
    fun setClock(zone: RadioClock.Zone) {
        clock.timeZone = zone.timeZone
        clock.format12Hour = zone.pattern
        clock.format24Hour = zone.pattern
        clock.contentDescription = zone.label
    }

    // ---------------- State ----------------

    fun render(s: RadioState) {
        state = s
        val slot = order.indexOf(s.selected)
        if (s.selected != shownStation && tuneTarget < 0) {
            val first = shownStation < 0
            shownStation = s.selected
            dial.moveTo(slot, animate = !first)
            logo.setImageBitmap(Ui.logo(s.selected))
            if (!first) tuned()
        }
        onAir.on = s.live
        when {
            s.live -> streamMeter.indicate(0.84f, "Live")
            s.playing -> streamMeter.indicate(0.5f, "Buffering")
            else -> streamMeter.indicate(0f, "Stopped")
        }
        dStation.text = SpannableStringBuilder(s.title).apply {
            if (s.live) { append(" · "); val a = length; append("LIVE"); setSpan(ForegroundColorSpan(Color.rgb(0xFF, 0x6A, 0x4D)), a, length, 0) }
        }
        dShow.text = s.subtitle
        dNext.text = s.next.orEmpty().removePrefix("Next: ")
        dNext.visibility = if (s.next.isNullOrEmpty()) GONE else VISIBLE
        dNextHead.visibility = dNext.visibility
        if (s.status != shownStatus) { shownStatus = s.status; dStatus.text = s.status }
        play.stop = s.playing
        play.latched = s.playing
        play.contentDescription = if (s.playing) "Stop" else "Play"
        play.isEnabled = s.playEnabled
        switches["CAST"]?.apply { on = s.casting; sub = if (s.casting) "ON" else null }
        keys.forEachIndexed { i, key ->
            val on = i == s.selected
            val now = Stations.subtitleNow(Stations.all[i])
            key.latched = on
            val show = Schedule.current(Stations.all[i].id)
            key.show = show?.name ?: "Live"
            key.till = if (on && s.live) "ON AIR" else show?.let(Schedule::endLabel).orEmpty()
            key.contentDescription = "${Stations.all[i].title}, $now" + if (on) ", selected" else ""
        }
        if (scheduleSheet.visibility == VISIBLE) updateSchedule(s)
    }

    /** The REC button and counter (and the deck's reels), from the recorder. */
    fun renderRecording() {
        val time = Recording.duration(Recorder.elapsedMs)
        val size = Recording.size(Recorder.bytes)
        val saved = Recorder.lastSaved
        val running = Recorder.state != Recorder.State.IDLE
        recTime.text = if (running) time else "00:00"
        recTime.color = if (running) 0xffffb84a.toInt() else 0xff8a5a22.toInt()
        when (Recorder.state) {
            Recorder.State.RECORDING -> {
                recBlink = !recBlink
                rec.latched = true; rec.lit = recBlink; rec.isEnabled = true
                rec.contentDescription = "Stop recording"
                say("● REC $time · $size")
                counter.contentDescription = "Recording, $time, $size"
                counter.isClickable = false
            }
            Recorder.State.SAVING -> {
                rec.latched = true; rec.lit = false; rec.isEnabled = false
                say("SAVING…")
                counter.isClickable = false
            }
            Recorder.State.IDLE -> {
                rec.latched = false; rec.lit = false; rec.isEnabled = true
                rec.contentDescription = "Record"
                val message = Recorder.message
                // Why a saved recording ended early: takes the status line until the status next changes.
                if (saved != null && message != null && message != shownNote) dStatus.text = message
                shownNote = message
                if (saved != null) say("SAVED $time" + if (saved.uri != null) " · PLAY ▸" else "")
                else say(message.orEmpty(), alone = message != null)
                counter.contentDescription = if (saved?.uri != null) "Saved recording, $time. Tap to play" else null
                counter.isClickable = saved?.uri != null
            }
        }
    }

    /** Shows the recorder's [text] on the display's bottom line, beside the status or [alone]. */
    private fun say(text: String, alone: Boolean = false) {
        counter.text = text
        counter.visibility = if (text.isEmpty()) GONE else VISIBLE
        dStatus.visibility = if (alone) GONE else VISIBLE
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
        volumeLabel.text = "VOL $pct%"
        volume.contentDescription = "Volume $pct percent"
    }

    fun showUpdate(version: String) {
        updateTag.text = "⬆  UPDATE v$version"
        updateTag.contentDescription = "Update available, version $version. Opens the download page."
        updateTag.visibility = VISIBLE
    }

    /** Re-reads the recordings if their drawer is open. */
    fun refreshTapes() {
        if (tapesSheet.visibility == VISIBLE) setRecordings(Recordings.list(act))
    }

    fun refreshSchedule() { state?.let { if (scheduleSheet.visibility == VISIBLE) updateSchedule(it) } }

    private fun updateSchedule(s: RadioState) {
        scheduleView.update(s.selected)
        airRows.forEach { it.update(s.selected) }
    }

    private fun setRecordings(items: List<Recordings.Item>?) {
        val list = tapeList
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

    /** Moves the needle now; tells the player once the knob has rested for a moment. */
    private fun stepTuning(steps: Int) {
        val from = if (tuneTarget >= 0) tuneTarget else state?.selected ?: return
        val to = RadioMath.step(order, from, steps)
        KnobFeel.play(if (to == from) KnobFeel.Kind.STOP else KnobFeel.Kind.CLICK)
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
        val was = volumeAngle
        volumeAngle = (was + d).coerceIn(-RadioMath.SWEEP / 2, RadioMath.SWEEP / 2)
        volume.angle = volumeAngle
        val v = RadioMath.volumeFromAngle(volumeAngle, volumeMax)
        val stepped = RadioSounds.volumeTick(volumeLevel, v, volumeMax)
        KnobFeel.volume(was, volumeAngle, stepped)?.let(KnobFeel::play)
        if (v != volumeLevel) {
            if (stepped) RadioSounds.play(RadioSounds.Kind.TICK_FINE)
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
            if (sheet == scheduleSheet) state?.let(::updateSchedule) else setRecordings(Recordings.list(act))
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

    /** The name plate's ON AIR lamp. */
    private inner class OnAirLamp : StagePart(act, stage) {
        var on = false; set(v) { if (field != v) { field = v; invalidate() } }
        init { quiet() }
        override fun drawPart(c: Canvas) { if (on) stage.drawOn(c, form.lamp) }
    }

    /** What's on now at a station, in the schedule drawer; tap to tune to it. */
    private inner class AirRow(private val index: Int) : LinearLayout(act) {
        private val show = Ui.text(act, 12.5f, RadioPaint.SCREEN_DIM)
        private val bar = Progress(act)
        private val till = Ui.text(act, 11f, RadioPaint.SCREEN_DIM)

        init {
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            setPadding(px(8f), px(7f), px(8f), px(7f))
            addView(ImageView(act).apply {
                setImageBitmap(Ui.logo(index)); scaleType = ImageView.ScaleType.CENTER_CROP; Ui.round(this, 8 * dp)
            }, LayoutParams(px(42f), px(42f)).apply { marginEnd = px(10f) })
            addView(column().apply {
                addView(Ui.text(act, 14.5f, RadioPaint.SCREEN_TEXT, bold = true).apply { text = Stations.all[index].title })
                addView(show)
            }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(column().apply {
                gravity = Gravity.END
                addView(bar, LayoutParams(px(56f), px(4f)).apply { bottomMargin = px(5f) })
                addView(till, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            }, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = px(8f) })
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                RadioSounds.play(RadioSounds.Kind.CLUNK)
                closePanels()
                pick(index)
            }
        }

        fun update(selected: Int) {
            val station = Stations.all[index]
            val cur = Schedule.current(station.id)
            show.text = Stations.subtitleNow(station)
            bar.fraction = cur?.let { Schedule.progress(it) }
            bar.visibility = if (cur != null) VISIBLE else INVISIBLE
            till.text = cur?.let { Schedule.endLabel(it) }.orEmpty()
            background = if (index == selected) GradientDrawable().apply { cornerRadius = 10 * dp; setColor(0x24FFB23F) } else null
            contentDescription = "${station.title}, ${show.text}, ${till.text}" + if (index == selected) ", selected" else ""
        }
    }

    private fun sheetHead(text: String) = Ui.text(act, 11.5f, RadioPaint.SCREEN_HEAD, bold = true).apply {
        this.text = text
        letterSpacing = 0.1f
        setPadding(px(4f), px(10f), 0, px(8f))
    }

    private fun <V : View> V.quiet() = apply { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

    private fun column() = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    /** A line on the display: [phone] and [large] are its sizes in the pictures' pixels. */
    private fun screenText(phone: Float, large: Float, color: Int, bold: Boolean = false, lines: Int = 1) = TextView(act).apply {
        sizes += Triple(this, phone, large)
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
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

}
