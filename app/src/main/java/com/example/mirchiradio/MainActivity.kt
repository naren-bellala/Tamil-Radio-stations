package com.example.mirchiradio

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

/**
 * The main screen. A top bar (title, time, cast, share) over two parts:
 *  - the player: station logos in a carousel (swipe, or the previous/next buttons),
 *    LIVE badge, current and next show, Record, Play/Stop, sleep timer, and a
 *    panel with the recording's progress and the volume;
 *  - in tabs: Live (every station and what's on), Schedules (a station's day) and
 *    Recordings (past recordings, to play, share or delete).
 * Phones stack them (player first); wide screens (tablets, unfolded foldables) put
 * the list on the left and the player on the right, split at the fold.
 */
class MainActivity : Activity() {

    /** Background: dark, with a glow in the station logo's colour behind the player; fades on change. */
    private var glowColor = Color.TRANSPARENT
    private val glow = GradientDrawable().apply { gradientType = GradientDrawable.RADIAL_GRADIENT }
    private val bgDrawable = android.graphics.drawable.LayerDrawable(arrayOf(
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Ui.BASE_LIGHT, Ui.BASE)), glow))
    private var bgAnimator: android.animation.ValueAnimator? = null
    private val colorCache = mutableMapOf<Int, Int>()

    private lateinit var carousel: Carousel
    private lateinit var headerSub: TextView
    private lateinit var title: TextView
    private lateinit var liveBadge: TextView
    private lateinit var artist: TextView
    private lateinit var status: TextView
    private lateinit var next: TextView
    private lateinit var dots: TextView
    private lateinit var playButton: FrameLayout
    private lateinit var playIcon: ImageView
    private lateinit var sleepButton: FrameLayout
    private lateinit var sleepBadge: TextView
    private lateinit var recordButton: FrameLayout
    private lateinit var recordDot: View
    private lateinit var recordStatus: LinearLayout
    private lateinit var recordTitle: TextView
    private lateinit var recordInfo: TextView
    private lateinit var recordBar: android.widget.ProgressBar
    private lateinit var volume: android.widget.SeekBar
    private var recordBlink = false
    private val onRecorder: () -> Unit = { updateRecording() }
    private lateinit var updateButton: TextView
    private lateinit var castButton: ImageView
    private val onSpeakers: () -> Unit = { refresh() }
    private val onSleep: () -> Unit = { updateSleep() }
    private lateinit var tabs: List<LinearLayout>
    private lateinit var liveList: StationList
    private lateinit var recordingsView: RecordingsView
    private lateinit var listLabel: TextView
    private lateinit var scheduleView: ScheduleView
    private var tab = 0
    /** The station shown/selected; follows the player once it has stations loaded. */
    private var selected = 0
    private var lastPlaying = false
    private var shownArt: ByteArray? = null
    private var dp = 1f
    /** The volume slider controls a Wi-Fi speaker (0-100) rather than the phone. */
    private var volumeOnSpeaker = false
    private val audio by lazy { getSystemService(android.media.AudioManager::class.java) }
    private val volumeChanged = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, i: Intent) { if (!volumeOnSpeaker) readVolume() }
    }

    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refresh(); ui.postDelayed(this, 30_000) }
    }
    private var controllerFuture: ListenableFuture<MediaController>? = null
    /** The Modern look's root; the Radio look ([radio]) is built the first time it's chosen. */
    private lateinit var modernRoot: View
    private var radio: RadioSkin? = null
    private var shownTheme = Themes.MODERN
    private var wide = false
    private var update: Updates.Release? = null
    private val controller: MediaController?
        get() = controllerFuture?.takeIf { it.isDone }?.get()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Stations.init(this)
        ScheduleChanges.load(this)
        Speakers.init(this)
        if (Build.VERSION.SDK_INT >= 33) {
            // So the playback notification (with its stop button) is shown.
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        dp = resources.displayMetrics.density
        val screenH = resources.displayMetrics.heightPixels
        val pad = (20 * dp).toInt()
        // Wide and not portrait-tall: station list on the left, player on the right,
        // split in half so the fold of a book-style foldable falls between them.
        val cfg = resources.configuration
        wide = cfg.screenWidthDp >= 600 && cfg.screenWidthDp >= cfg.screenHeightDp * 0.8f
        val screenW = resources.displayMetrics.widthPixels.let { if (wide) it / 2 else it }
        selected = Stations.lastIndex(this)
        tab = getSharedPreferences("radio", MODE_PRIVATE).getInt("tab", 0)

        glow.gradientRadius = maxOf(resources.displayMetrics.widthPixels, screenH) * 0.55f
        glow.setGradientCenter(if (wide) 0.75f else 0.5f, if (wide) 0.4f else 0.22f)
        glow.colors = intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT)

        // ---- Top bar: title, "Chennai · 5 stations live · time", cast, share ----
        headerSub = Ui.text(this, 13f, Ui.DIM)
        val iconSize = (40 * dp).toInt()
        fun roundButton(res: Int, label: String, onClick: () -> Unit) = ImageView(this).apply {
            setImageResource(res)
            scaleType = ImageView.ScaleType.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0x1A, 255, 255, 255)) }
            contentDescription = label
            isClickable = true
            setOnClickListener { onClick() }
        }
        castButton = roundButton(R.drawable.ic_cast, "Play on a Wi-Fi speaker") { showSpeakerDialog() }
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // On narrow phones the four buttons need the room: the title comes first.
            if (cfg.screenWidthDp >= 400) addView(Ui.icon(this@MainActivity, R.drawable.ic_live, Color.argb(0xCC, 255, 255, 255)),
                LinearLayout.LayoutParams((32 * dp).toInt(), (32 * dp).toInt()).apply { marginEnd = (12 * dp).toInt() })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(Ui.text(this@MainActivity, 20f, Color.WHITE, bold = true).apply { text = "Tamil Radio" })
                addView(headerSub)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(roundButton(R.drawable.ic_settings, "Settings") { showSettings() },
                LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = (10 * dp).toInt() })
            addView(roundButton(R.drawable.ic_radio, "Switch to Radio look") { applyTheme(Themes.RADIO) },
                LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = (10 * dp).toInt() })
            addView(castButton, LinearLayout.LayoutParams(iconSize, iconSize).apply { marginEnd = (10 * dp).toInt() })
            addView(roundButton(R.drawable.ic_share, "Share Tamil Radio") { shareApp() }, LinearLayout.LayoutParams(iconSize, iconSize))
        }

        // ---- Player ----
        val artSize = if (wide) minOf((screenW * 0.55f).toInt(), (screenH * 0.36f).toInt())
            else minOf((screenW * 0.62f).toInt(), (screenH * 0.30f).toInt())
        carousel = Carousel(this, artSize, Stations.all.size) { i -> Ui.logo(i) }
        carousel.onSwipe = { direction -> onCarouselSwipe(direction) }
        dots = text(11f, Ui.FAINT).apply { letterSpacing = 0.3f; setPadding(0, (2 * dp).toInt(), 0, (6 * dp).toInt()) }
        title = text(24f, Color.WHITE, bold = true)
        liveBadge = Ui.text(this, 13f, Color.WHITE, bold = true).apply {
            text = "●  LIVE"
            letterSpacing = 0.04f
            setPadding((9 * dp).toInt(), (3 * dp).toInt(), (9 * dp).toInt(), (3 * dp).toInt())
            background = Ui.card(dp, radius = 7f, fill = Ui.LIVE, stroke = Ui.LIVE, strokeDp = 0f)
            visibility = View.GONE
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(title)
            addView(liveBadge, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = (10 * dp).toInt() })
        }
        artist = text(17f, Color.WHITE, bold = true).apply { setPadding(0, (4 * dp).toInt(), 0, 0) }
        status = text(13f, Ui.DIM).apply { setPadding(0, (4 * dp).toInt(), 0, 0) }
        next = Ui.text(this, 14f, Color.argb(0xDD, 255, 255, 255), lines = 2).apply {
            setPadding((16 * dp).toInt(), (12 * dp).toInt(), (16 * dp).toInt(), (12 * dp).toInt())
            background = Ui.card(dp, radius = 14f, strokeDp = 1f)
        }
        val reportLink = text(12f, Ui.FAINT).apply {
            text = "Wrong show? Tell us what's on"
            paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            setPadding((8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            isClickable = true
            setOnClickListener { showReportDialog() }
        }

        // Controls: record, previous, Play/Stop, next, sleep timer.
        fun control(res: Int, label: String, size: Float, onClick: () -> Unit) = Ui.icon(this, res, Color.argb(0xDD, 255, 255, 255)).apply {
            val p = ((48 - size) / 2 * dp).toInt()
            setPadding(p, p, p, p)
            contentDescription = label
            isClickable = true
            background = with(TypedValue()) {
                theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, this, true)
                getDrawable(resourceId)
            }
            setOnClickListener { onClick() }
        }
        recordDot = View(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(REC_RED) }
        }
        recordButton = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0x40, 0xFF, 0x4D, 0x4D)) }
            addView(recordDot, FrameLayout.LayoutParams((20 * dp).toInt(), (20 * dp).toInt(), Gravity.CENTER))
            isClickable = true
            contentDescription = "Record"
            setOnClickListener { onRecordTapped() }
        }
        playIcon = Ui.icon(this, R.drawable.ic_play, Ui.BASE_LIGHT)
        playButton = FrameLayout(this).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            elevation = 8 * dp
            isClickable = true
            setOnClickListener { togglePlay() }
            addView(playIcon, FrameLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt(), Gravity.CENTER))
        }
        sleepBadge = Ui.text(this, 10f, Ui.BASE, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding((5 * dp).toInt(), 0, (5 * dp).toInt(), 0)
            background = Ui.card(dp, radius = 9f, fill = Color.WHITE, stroke = Color.WHITE, strokeDp = 0f)
            visibility = View.GONE
        }
        sleepButton = FrameLayout(this).apply {
            addView(control(R.drawable.ic_timer, "Sleep timer", 28f) { showSleepDialog() }, FrameLayout.LayoutParams((48 * dp).toInt(), (48 * dp).toInt()))
            addView(sleepBadge, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, (18 * dp).toInt(), Gravity.END or Gravity.TOP))
            clipChildren = false
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            clipChildren = false
            val gap = (10 * dp).toInt()
            fun lp(size: Int) = LinearLayout.LayoutParams(size, size).apply { marginStart = gap; marginEnd = gap }
            addView(recordButton, lp((48 * dp).toInt()))
            addView(control(R.drawable.ic_skip_prev, "Previous station", 34f) { carousel.slideTo(-1) }, lp((48 * dp).toInt()))
            addView(playButton, lp((76 * dp).toInt()))
            addView(control(R.drawable.ic_skip_next, "Next station", 34f) { carousel.slideTo(1) }, lp((48 * dp).toInt()))
            addView(sleepButton, lp((48 * dp).toInt()))
        }

        // Panel: the recording (time and size while recording, then what was saved) and volume.
        recordTitle = Ui.text(this, 16f, Color.WHITE, bold = true)
        recordInfo = Ui.text(this, 13f, Ui.DIM, lines = 3)
        recordBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = (Recording.LIMIT_MS / 1000).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(REC_RED)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(0x40, 255, 255, 255))
        }
        volume = android.widget.SeekBar(this).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(0x50, 255, 255, 255))
            contentDescription = "Volume"
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: android.widget.SeekBar, v: Int, fromUser: Boolean) {
                    radio?.setVolume(v, b.max)
                    if (!fromUser) return
                    if (volumeOnSpeaker) Speakers.setVolume(v)
                    else audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0)
                }
                override fun onStartTrackingTouch(b: android.widget.SeekBar) {}
                override fun onStopTrackingTouch(b: android.widget.SeekBar) {}
            })
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (14 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
            background = Ui.card(dp, radius = 18f, strokeDp = 1f)
            recordStatus = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(recordTitle); addView(recordInfo)
                addView(recordBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (4 * dp).toInt())
                    .apply { topMargin = (10 * dp).toInt() })
                addView(View(this@MainActivity).apply { setBackgroundColor(Ui.LINE) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * dp).toInt()).apply { topMargin = (12 * dp).toInt(); bottomMargin = (6 * dp).toInt() })
            }
            addView(recordStatus)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                addView(Ui.icon(this@MainActivity, R.drawable.ic_volume, Ui.DIM), LinearLayout.LayoutParams((24 * dp).toInt(), (24 * dp).toInt()))
                addView(volume, LinearLayout.LayoutParams(0, (40 * dp).toInt(), 1f))
            })
        }

        // Shown only when GitHub has a newer release than this one.
        val version = installedVersion()
        updateButton = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = Ui.card(dp, radius = 22f, fill = Color.argb(0x30, 255, 255, 255), stroke = Color.WHITE)
            setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
            isClickable = true
            visibility = View.GONE
        }

        fun label(t: String) = Ui.text(this, 12f, Ui.FAINT).apply {
            text = t.uppercase()
            letterSpacing = 0.1f
            setPadding(0, (18 * dp).toInt(), 0, (10 * dp).toInt())
        }
        val wideLp = { LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
        val player = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipToPadding = false
            clipChildren = false
            addView(updateButton, wideLp().apply { topMargin = (12 * dp).toInt() })
            addView(label("Now playing"), wideLp())
            // Full pane width (past the padding), so side logos run off the edges.
            val edge = if (wide) 2 * pad else pad
            addView(carousel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, artSize + (24 * dp).toInt())
                .apply { leftMargin = -edge; rightMargin = -edge })
            addView(dots)
            addView(titleRow); addView(artist); addView(status)
            addView(next, wideLp().apply { topMargin = (14 * dp).toInt() })
            addView(reportLink)
            addView(controls, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = (10 * dp).toInt(); bottomMargin = (12 * dp).toInt() })
            addView(panel, wideLp())
            addView(text(12f, Ui.FAINT).apply {
                text = "v$version · Times are India time · Schedules are unofficial"
                setPadding(0, (14 * dp).toInt(), 0, (8 * dp).toInt())
            })
        }

        // ---- Station list, in tabs ----
        liveList = StationList(this) { i -> pickStation(i) }
        recordingsView = RecordingsView(this,
            onOpen = { openRecording(it.uri, it.mime, it.name) },
            onShare = ::shareRecording,
            onDelete = ::confirmDelete,
            onAllow = { requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_LIST) },
        )
        scheduleView = ScheduleView(this) { i, day, show -> showScheduleDialog(i, day, show) }
        tabs = listOf(
            "Live (${Stations.all.size})" to R.drawable.ic_live,
            "Schedules" to R.drawable.ic_calendar,
            "Recordings" to R.drawable.ic_recordings,
        ).mapIndexed { i, (name, icon) ->
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding((4 * dp).toInt(), (10 * dp).toInt(), (4 * dp).toInt(), (10 * dp).toInt())
                addView(Ui.icon(this@MainActivity, icon, Ui.DIM), LinearLayout.LayoutParams((18 * dp).toInt(), (18 * dp).toInt())
                    .apply { marginEnd = (6 * dp).toInt() })
                addView(Ui.text(this@MainActivity, 14f, Ui.DIM).apply { text = name })
                contentDescription = name
                isClickable = true
                setOnClickListener { showTab(i) }
            }
        }
        val tabBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            val p = (4 * dp).toInt()
            setPadding(p, p, p, p)
            background = Ui.card(dp, radius = 14f, strokeDp = 1f)
            tabs.forEach { addView(it, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)) }
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            listLabel = label("On air now")
            addView(listLabel)
            addView(tabBar, wideLp().apply { bottomMargin = (14 * dp).toInt() })
            addView(liveList); addView(scheduleView); addView(recordingsView)
        }

        // ---- Put it together ----
        val divider = { View(this).apply { setBackgroundColor(Ui.LINE) } }
        val body: View
        val pads: (Int, Int, Int) -> Unit   // left, right, bottom insets
        if (wide) {
            val listScroll = ScrollView(this).apply { isFillViewport = true; addView(list) }
            val playerScroll = ScrollView(this).apply {
                isFillViewport = true
                addView(FrameLayout(this@MainActivity).apply {
                    addView(player, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                })
            }
            body = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(listScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
                addView(divider(), LinearLayout.LayoutParams((1 * dp).toInt(), LinearLayout.LayoutParams.MATCH_PARENT))
                addView(playerScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            }
            pads = { left, right, bottom ->
                list.setPadding(pad + left, 0, pad, bottom + pad)
                player.setPadding(pad * 2, 0, pad * 2 + right, bottom + pad)
            }
        } else {
            val column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                addView(player); addView(list)
            }
            body = ScrollView(this).apply { addView(column) }
            pads = { left, right, bottom ->
                player.setPadding(pad + left, 0, pad + right, 0)
                list.setPadding(pad + left, 0, pad + right, bottom + pad)
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = bgDrawable
            addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(divider(), LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * dp).toInt()))
            addView(body, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        // Android 15 draws apps edge to edge: keep content clear of the system bars
        // (and of a side navigation bar or camera cut-out in landscape).
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    .let { intArrayOf(it.left, it.top, it.right, it.bottom) }
            } else {
                @Suppress("DEPRECATION")
                intArrayOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            val (left, top, right, bottom) = bars.toList()
            topBar.setPadding(pad + left, top + (12 * dp).toInt(), pad + right, (12 * dp).toInt())
            pads(left, right, bottom)
            insets
        }
        // Until the system reports its bars (insets), pad as if there were none.
        topBar.setPadding(pad, (12 * dp).toInt(), pad, (12 * dp).toInt())
        pads(0, 0, 0)
        modernRoot = root
        setContentView(root)

        showTab(tab)
        showStation(Stations.all[selected])
        status.text = "Connecting…"
        playButton.isEnabled = false
        updateButtons(playing = false)
        updateRecording()
        updateSleep()
        checkForUpdate(version)
        RadioSounds.init(this)
        KnobFeel.init(this)
        applyTheme(Themes.saved(this))
        if (savedInstanceState == null) Crash.pending(this)?.let { showCrashDialog(it) }
    }

    /**
     * Shows [theme] (one of [Themes.all]) and remembers it. Playback, recording and speakers
     * carry on. A new theme needs a branch here.
     */
    private fun applyTheme(theme: Theme) {
        Themes.save(this, theme)
        if (theme == shownTheme) return
        shownTheme = theme
        when (theme) {
            Themes.RADIO -> showRadio()
            else -> {
                radio?.closePanels()
                setContentView(modernRoot)
                modernRoot.requestApplyInsets()
            }
        }
    }

    private fun showRadio() {
        val skin = this.radio ?: RadioSkin(this, radioActions).also { this.radio = it }
        setContentView(skin)
        skin.requestApplyInsets()
        renderRadio()
        skin.renderRecording()
        skin.renderSleep()
        skin.setVolume(volume.progress, volume.max)
        skin.refreshTapes()
        update?.let { skin.showUpdate(it.version) }
    }

    /** Feeds the Radio look the same values the Modern look shows. */
    private fun renderRadio() {
        val r = radio ?: return
        r.render(RadioState(
            selected = selected,
            playing = lastPlaying,
            live = liveBadge.visibility == View.VISIBLE,
            title = title.text.toString(),
            subtitle = artist.text.toString(),
            next = next.text.toString().takeIf { next.visibility == View.VISIBLE && it.isNotEmpty() },
            status = status.text.toString(),
            casting = Speakers.target != null,
            playEnabled = playButton.isEnabled,
        ))
    }

    private fun updateRecordings() {
        if (tab == 2) recordingsView.update(Recordings.list(this))
        radio?.refreshTapes()
    }

    private val radioActions = object : RadioSkin.Actions {
        override fun pick(index: Int) = pickStation(index)
        override fun tune(index: Int) = tuneTo(index)
        override fun togglePlay() = this@MainActivity.togglePlay()
        override fun record() = onRecordTapped()
        override fun openSaved() { Recorder.lastSaved?.let { s -> s.uri?.let { openRecording(it, s.mime, s.name) } } }
        override fun sleep() = showSleepDialog()
        override fun cast() = showSpeakerDialog()
        override fun share() = shareApp()
        override fun wrongShow() = showReportDialog()
        override fun editSchedule(station: Int, day: java.time.DayOfWeek, show: Show?) = showScheduleDialog(station, day, show)
        override fun setVolume(level: Int) {
            volume.progress = level
            if (volumeOnSpeaker) Speakers.setVolume(level)
            else audio.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, level, 0)
        }
        override fun openRecording(item: Recordings.Item) = openRecording(item.uri, item.mime, item.name)
        override fun shareRecording(item: Recordings.Item) = this@MainActivity.shareRecording(item)
        override fun deleteRecording(item: Recordings.Item) = confirmDelete(item)
        override fun allowStorage() = requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_LIST)
        override fun openSettings() = showSettings()
        override fun openUpdate() { update?.let { openUpdatePage(it) } }
    }

    @Deprecated("Back closes the Radio look's drawer first")
    override fun onBackPressed() {
        if (radio?.parent != null && radio?.closePanels() == true) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun showTab(i: Int) {
        tab = i
        getSharedPreferences("radio", MODE_PRIVATE).edit().putInt("tab", i).apply()
        tabs.forEachIndexed { k, t ->
            val on = k == i
            (t.getChildAt(0) as ImageView).imageTintList = android.content.res.ColorStateList.valueOf(if (on) Color.WHITE else Ui.DIM)
            (t.getChildAt(1) as TextView).apply {
                setTextColor(if (on) Color.WHITE else Ui.DIM)
                typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            t.background = if (on) Ui.card(dp, radius = 10f, fill = Color.argb(0x22, 255, 255, 255), stroke = Color.TRANSPARENT, strokeDp = 0f) else null
            t.isSelected = on
        }
        liveList.visibility = if (i == 0) View.VISIBLE else View.GONE
        scheduleView.visibility = if (i == 1) View.VISIBLE else View.GONE
        recordingsView.visibility = if (i == 2) View.VISIBLE else View.GONE
        listLabel.text = listOf("On air now", "Programme guide", "Your recordings")[i].uppercase()
        if (i == 1) scheduleView.update(selected)
        if (i == 2) recordingsView.update(Recordings.list(this))
    }

    private fun toast(msg: String) = android.widget.Toast.makeText(this, msg,
        if (msg.length > 60) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show()

    /** Sleep timer: 15 min, 30 min, 1 hour, or the end of the show; or off. */
    private fun showSleepDialog() {
        val show = Schedule.current(Stations.all[selected].id)
        val options = mutableListOf("15 minutes" to 15, "30 minutes" to 30, "1 hour" to 60)
        if (show != null) options += "End of this show (${Schedule.endLabel(show).removePrefix("till ")})" to -1
        if (SleepTimer.isSet) options += "Turn off timer" to 0
        android.app.AlertDialog.Builder(this)
            .setTitle(if (SleepTimer.isSet) "Sleep timer: stops in ${SleepTimer.minutesLeft} min" else "Stop playing after")
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                when (val m = options[which].second) {
                    0 -> { SleepTimer.cancel(); toast("Sleep timer off") }
                    else -> {
                        val minutes = if (m == -1) Schedule.minutesLeft(show!!) else m
                        SleepTimer.set(minutes)
                        val at = Schedule.now().plusMinutes(minutes.toLong())
                            .format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH))
                        toast("Sleep timer: stops at $at India time")
                    }
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun updateSleep() {
        val on = SleepTimer.isSet
        sleepBadge.text = if (on) "${SleepTimer.minutesLeft}m" else ""
        sleepBadge.visibility = if (on) View.VISIBLE else View.GONE
        (sleepButton.getChildAt(0) as ImageView).imageTintList =
            android.content.res.ColorStateList.valueOf(if (on) Ui.LIVE else Color.argb(0xDD, 255, 255, 255))
        sleepButton.getChildAt(0).contentDescription =
            if (on) "Sleep timer: stops in ${SleepTimer.minutesLeft} minutes" else "Sleep timer"
        radio?.renderSleep()
    }

    /** Points the volume slider at the phone (music volume) or the Wi-Fi speaker. */
    private fun readVolume() {
        val onSpeaker = Speakers.target != null
        volumeOnSpeaker = onSpeaker
        if (onSpeaker) {
            volume.max = 100
            Speakers.readVolume { v -> if (v != null && volumeOnSpeaker) volume.progress = v }
            volume.contentDescription = "Speaker volume"
        } else {
            volume.max = audio.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            volume.progress = audio.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            volume.contentDescription = "Volume"
        }
    }

    /** Settings: the theme, the radio's clock, and its sounds and knob vibration. */
    private fun showSettings() {
        val pad = (20 * dp).toInt()
        lateinit var dialog: android.app.AlertDialog
        fun heading(t: String) = Ui.text(this, 13f, Ui.DIM, bold = true).apply {
            text = t.uppercase(); letterSpacing = 0.08f; setPadding(0, (12 * dp).toInt(), 0, (4 * dp).toInt())
        }
        val themes = android.widget.RadioGroup(this).apply {
            orientation = android.widget.RadioGroup.VERTICAL
            for ((i, t) in Themes.all.withIndex()) addView(android.widget.RadioButton(this@MainActivity).apply {
                id = View.generateViewId()
                text = t.label
                textSize = 16f
                tag = i
                isChecked = t == shownTheme
            })
            setOnCheckedChangeListener { g, checked ->
                val i = g.findViewById<View>(checked)?.tag as? Int ?: return@setOnCheckedChangeListener
                dialog.dismiss()
                applyTheme(Themes.all[i])
            }
        }
        val clockZone = RadioClock.saved(this)
        val clocks = android.widget.RadioGroup(this).apply {
            orientation = android.widget.RadioGroup.VERTICAL
            for ((i, z) in RadioClock.Zone.values().withIndex()) addView(android.widget.RadioButton(this@MainActivity).apply {
                id = View.generateViewId()
                text = z.label
                textSize = 16f
                tag = i
                isChecked = z == clockZone
            })
            setOnCheckedChangeListener { g, checked ->
                val i = g.findViewById<View>(checked)?.tag as? Int ?: return@setOnCheckedChangeListener
                val z = RadioClock.Zone.values()[i]
                RadioClock.save(this@MainActivity, z)
                radio?.setClock(z)
            }
        }
        val sounds = android.widget.Switch(this).apply {
            text = "Radio sounds"
            textSize = 16f
            isChecked = RadioSounds.enabled
            setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
            setOnCheckedChangeListener { _, on ->
                RadioSounds.setEnabled(this@MainActivity, on)
                if (on) RadioSounds.play(RadioSounds.Kind.KEY)
            }
        }
        val feel = android.widget.Switch(this).apply {
            text = "Knob vibration"
            textSize = 16f
            isChecked = KnobFeel.enabled
            setPadding(0, (8 * dp).toInt(), 0, (8 * dp).toInt())
            setOnCheckedChangeListener { _, on ->
                KnobFeel.setEnabled(this@MainActivity, on)
                if (on) KnobFeel.play(KnobFeel.Kind.CLICK)
            }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (4 * dp).toInt(), pad, 0)
            addView(heading("Theme"))
            addView(themes)
            addView(heading("Radio clock"))
            addView(clocks)
            addView(heading(if (KnobFeel.available) "Sounds and vibration" else "Sounds"))
            addView(sounds)
            addView(Ui.text(this@MainActivity, 13f, Ui.FAINT, lines = 2).apply {
                text = "Clicks for the Radio look's switches, knobs and buttons."
            })
            if (KnobFeel.available) {
                addView(feel)
                addView(Ui.text(this@MainActivity, 13f, Ui.FAINT, lines = 2).apply {
                    text = "Feel each station and volume step as you turn the Radio look's knobs."
                })
            }
            addView(Ui.text(this@MainActivity, 12f, Ui.FAINT).apply {
                text = "Version ${installedVersion()}"
                setPadding(0, (16 * dp).toInt(), 0, 0)
            })
        }
        dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Settings")
            .setView(android.widget.ScrollView(this).apply { addView(body) })
            .setNegativeButton("Close", null)
            .show()
    }

    private fun installedVersion(): String =
        try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (e: Exception) { "" }

    private fun shareApp() {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Tamil Radio")
            putExtra(Intent.EXTRA_TEXT, Updates.SHARE_TEXT)
        }
        startActivity(Intent.createChooser(send, "Share Tamil Radio"))
    }

    /** Asks GitHub (in the background) for the latest release; shows Update if newer. */
    private fun checkForUpdate(installed: String) {
        Thread {
            val release = Updates.checkForUpdate(installed) ?: return@Thread
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                updateButton.text = "⬆  Update available: v${release.version}"
                updateButton.contentDescription = "Update available, version ${release.version}. Opens the download page."
                update = release
                updateButton.setOnClickListener { openUpdatePage(release) }
                updateButton.visibility = View.VISIBLE
                radio?.showUpdate(release.version)
            }
        }.start()
    }

    private fun openUpdatePage(release: Updates.Release) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl)))
        } catch (e: ActivityNotFoundException) {
            status.text = release.pageUrl
            renderRadio()
        }
    }

    /**
     * "Play on": this phone, or a Wi-Fi speaker found on the network (Google Cast and
     * DLNA/UPnP). Picking a speaker moves playback there; the speaker streams by itself.
     */
    private fun showSpeakerDialog() {
        val p = (20 * dp).toInt()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val volumeLabel = TextView(this).apply {
            text = "Speaker volume"; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(p, (12 * dp).toInt(), p, 0)
        }
        val volume = android.widget.SeekBar(this).apply {
            max = 100
            setPadding(p, (8 * dp).toInt(), p, (8 * dp).toInt())
            setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(b: android.widget.SeekBar, v: Int, fromUser: Boolean) { if (fromUser) Speakers.setVolume(v) }
                override fun onStartTrackingTouch(b: android.widget.SeekBar) {}
                override fun onStopTrackingTouch(b: android.widget.SeekBar) {}
            })
        }
        val hint = TextView(this).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(p, (10 * dp).toInt(), p, (4 * dp).toInt()) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(list); addView(volumeLabel); addView(volume); addView(hint)
        }
        lateinit var dialog: android.app.AlertDialog

        fun row(label: String, sub: String, chosen: Boolean, onPick: () -> Unit) = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, (12 * dp).toInt(), p, (12 * dp).toInt())
            isClickable = true
            background = with(TypedValue()) {
                theme.resolveAttribute(android.R.attr.selectableItemBackground, this, true)
                getDrawable(resourceId)
            }
            addView(TextView(this@MainActivity).apply {
                text = (if (chosen) "✓  " else "") + label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
                if (chosen) typeface = Typeface.DEFAULT_BOLD
            })
            addView(TextView(this@MainActivity).apply { text = sub; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); alpha = 0.7f })
            setOnClickListener { onPick() }
        }

        fun fill() {
            val target = Speakers.target
            list.removeAllViews()
            list.addView(row("This phone", "Plays here and in Android Auto", target == null) {
                if (Speakers.target != null) {
                    val wasPlaying = Speakers.isActive
                    Speakers.disconnect()
                    if (wasPlaying) controller?.let { play(it, selected) }
                }
                dialog.dismiss()
            })
            for (s in Speakers.found()) {
                list.addView(row(s.name, s.kind, s.id == target?.id) {
                    if (s.id != Speakers.target?.id) {
                        controller?.let { c -> if (isActive(c)) { c.pause(); c.stop() } }   // stop the phone
                        Speakers.play(s, selected)
                    }
                    dialog.dismiss()
                })
            }
            val connected = target != null
            volumeLabel.visibility = if (connected) View.VISIBLE else View.GONE
            volume.visibility = if (connected) View.VISIBLE else View.GONE
            hint.text = when {
                Speakers.isSearching -> "Looking for speakers on your Wi-Fi…"
                Speakers.found().isEmpty() -> "No speakers found. The phone and the speaker need to be on the same Wi-Fi."
                else -> "Google Cast and DLNA speakers (Sonos, Denon, Bose, smart TVs…) on your Wi-Fi."
            }
        }

        val update: () -> Unit = { if (dialog.isShowing) fill() }
        dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Play on")
            .setView(ScrollView(this).apply { addView(body) })
            .setNegativeButton("Close", null)
            .create()
        dialog.setOnDismissListener { Speakers.removeListener(update); Speakers.stopSearch() }
        Speakers.addListener(update)
        Speakers.startSearch()
        dialog.show()
        fill()
        Speakers.readVolume { v -> if (v != null) volume.progress = v }
    }

    /**
     * "What's on right now?": the listener types the real show name; it goes to the
     * relay for the owner to approve (see Reports).
     */
    /**
     * Correct a show in the Schedules tab (its name, RJ or times), or add one that's
     * missing ([show] null). It goes to the owner for review, like "Wrong show?".
     */
    private fun showScheduleDialog(station: Int, day: java.time.DayOfWeek, show: Show?) {
        val st = Stations.all[station]
        val p = (20 * dp).toInt()
        val dayName = day.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
        val timeFmt = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)
        fun label(m: Int?) = m?.let { java.time.LocalTime.of((it / 60) % 24, it % 60).format(timeFmt) } ?: "Pick a time"
        fun field(hint: String, value: String, max: Int, lines: Int = 1) = android.widget.EditText(this).apply {
            this.hint = hint
            setText(value)
            filters = arrayOf(android.text.InputFilter.LengthFilter(max))
            if (lines == 1) isSingleLine = true else { minLines = lines; gravity = Gravity.TOP or Gravity.START }
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                (if (lines > 1) android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        }
        val name = field("Show name, e.g. Hello Chennai", show?.name.orEmpty(), 80)
        val rj = field("RJ (optional)", show?.rj.orEmpty(), 60)
        val note = field(if (show == null) "Which days? Anything else? (optional)" else "Anything else? e.g. weekdays only (optional)", "", 200, lines = 2)
        var start: Int? = show?.start
        var end: Int? = show?.end?.let { it % (24 * 60) }
        fun timeButton(title: String, get: () -> Int?, set: (Int) -> Unit) = android.widget.Button(this).apply {
            isAllCaps = false
            fun refresh() { text = "$title: ${label(get())}" }
            refresh()
            setOnClickListener {
                val m = get() ?: 12 * 60
                android.app.TimePickerDialog(this@MainActivity, { _, h, min -> set(h * 60 + min); refresh() }, m / 60 % 24, m % 60, false).show()
            }
        }
        val startButton = timeButton("Starts", { start }) { start = it }
        val endButton = timeButton("Ends", { end }) { end = it }
        val error = TextView(this).apply { setTextColor(Color.rgb(0xC6, 0x28, 0x28)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f) }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, (8 * dp).toInt(), p, 0)
            addView(TextView(this@MainActivity).apply {
                text = "${st.title} · $dayName, India time\n" +
                    (show?.let { "We list: ${it.name} (${it.rj.ifEmpty { "no RJ" }}), ${Schedule.formatRange(it.start, it.end)}" }
                        ?: "A show we don't list yet")
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, 0, 0, (8 * dp).toInt())
            })
            addView(name); addView(rj)
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                addView(startButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                addView(endButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            })
            addView(note); addView(error)
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle(if (show == null) "Add a missing show" else "Correct this show")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Send", null)        // set below, so a mistake keeps the dialog open
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            val send = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            send.setOnClickListener {
                Reports.problem(name.text.toString())?.let { error.text = it; return@setOnClickListener }
                val s0 = start; val e0 = end
                if (s0 == null || e0 == null) { error.text = "Please pick when it starts and ends."; return@setOnClickListener }
                val change = Reports.times(day.value, s0, e0) ?: run { error.text = "It can't start and end at the same time."; return@setOnClickListener }
                if (change.end - change.start > 12 * 60) { error.text = "That's over 12 hours: check AM and PM."; return@setOnClickListener }
                val listedSlot = show?.let { Reports.Slot(day.value, it.start, it.end) }
                if (show != null && name.text.toString().trim() == show.name && rj.text.toString().trim() == show.rj &&
                    change == listedSlot && note.text.isBlank()) {
                    error.text = "Change the name, RJ or times first."
                    return@setOnClickListener
                }
                send.isEnabled = false
                error.text = ""
                val body = Reports.payload(st.id, show?.label(), name.text.toString(), rj.text.toString(), note.text.toString(),
                    if (show == null) Reports.Kind.ADD else Reports.Kind.EDIT, listedSlot, change)
                Thread {
                    val code = Reports.send(body)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        if (code == 200 || code == 201) {
                            dialog.dismiss()
                            android.widget.Toast.makeText(this, Reports.outcome(code), android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            error.text = Reports.outcome(code)
                            send.isEnabled = true
                        }
                    }
                }.start()
            }
        }
        dialog.show()
    }

    /** After a crash: ask whether to send the report, with an optional note. */
    private fun showCrashDialog(report: org.json.JSONObject) {
        val p = (20 * dp).toInt()
        val note = android.widget.EditText(this).apply {
            hint = "What were you doing? (optional)"
            filters = arrayOf(android.text.InputFilter.LengthFilter(500))
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, (8 * dp).toInt(), p, 0)
            addView(TextView(this@MainActivity).apply {
                text = "Send a crash report so it can be fixed? It has the error, the app's last few actions, " +
                    "the app version and your phone model and Android version. Nothing personal."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, 0, 0, (8 * dp).toInt())
            })
            addView(note)
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(if (report.optString("kind") == "crash") "Tamil Radio closed unexpectedly" else "Tamil Radio stopped responding")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Send") { _, _ ->
                val text = note.text.toString()
                val app = applicationContext
                Thread {
                    val ok = Crash.send(app, report, text)
                    runOnUiThread {
                        android.widget.Toast.makeText(app, if (ok) "Thanks, the crash report was sent." else "Couldn't send it. It'll ask again next time.",
                            android.widget.Toast.LENGTH_SHORT).show()
                    }
                }.start()
            }
            .setNegativeButton("Don't send") { _, _ -> Crash.discard(this) }
            .setCancelable(false)
            .show()
    }

    private fun showReportDialog() {
        val st = Stations.all[selected]
        val listed = Schedule.current(st.id)
        val now = Schedule.now()
        val time = now.format(java.time.format.DateTimeFormatter.ofPattern("EEE h:mm a", java.util.Locale.ENGLISH))
        val p = (20 * dp).toInt()
        fun field(hint: String, max: Int, lines: Int = 1) = android.widget.EditText(this).apply {
            this.hint = hint
            filters = arrayOf(android.text.InputFilter.LengthFilter(max))
            if (lines == 1) isSingleLine = true else { minLines = lines; gravity = Gravity.TOP or Gravity.START }
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_WORDS or
                (if (lines > 1) android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0)
        }
        val show = field("Show name, e.g. Hello Chennai", 80)
        val rj = field("RJ (optional)", 60)
        val note = field("Anything else? (optional)", 200, lines = 2)
        val error = TextView(this).apply { setTextColor(Color.rgb(0xC6, 0x28, 0x28)); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f) }
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(p, (8 * dp).toInt(), p, 0)
            addView(TextView(this@MainActivity).apply {
                text = "${st.title} · $time India time\n" +
                    (listed?.let { "We list: ${it.name} (${it.rj})" } ?: "Nothing listed now")
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(0, 0, 0, (8 * dp).toInt())
            })
            addView(show); addView(rj); addView(note); addView(error)
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("What's on right now?")
            .setView(ScrollView(this).apply { addView(form) })
            .setPositiveButton("Send", null)        // set below, so a mistake keeps the dialog open
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            val send = dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE)
            send.setOnClickListener {
                Reports.problem(show.text.toString())?.let { error.text = it; return@setOnClickListener }
                send.isEnabled = false
                error.text = ""
                // The day the listed show started: yesterday if it runs on past midnight.
                val slot = listed?.let {
                    val minute = now.hour * 60 + now.minute
                    val day = if (minute < it.start) now.dayOfWeek.minus(1) else now.dayOfWeek
                    Reports.Slot(day.value, it.start, it.end)
                }
                val body = Reports.payload(st.id, listed?.label(), show.text.toString(), rj.text.toString(), note.text.toString(), slot = slot)
                Thread {
                    val code = Reports.send(body)
                    runOnUiThread {
                        if (isDestroyed) return@runOnUiThread
                        if (code == 200 || code == 201) {
                            dialog.dismiss()
                            android.widget.Toast.makeText(this, Reports.outcome(code), android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            error.text = Reports.outcome(code)
                            send.isEnabled = true
                        }
                    }
                }.start()
            }
        }
        dialog.show()
        show.requestFocus()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }

    private fun text(sp: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        gravity = Gravity.CENTER
        maxLines = 2
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync().also { f ->
            f.addListener({
                val c = f.get()
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) = refresh()
                    override fun onPlayerError(error: PlaybackException) {
                        status.text = "Stream error: ${error.errorCodeName}. Tap Play to retry."
                        renderRadio()
                    }
                })
                playButton.isEnabled = true
                renderRadio()
                ui.post(tick)
            }, MoreExecutors.directExecutor())
        }
    }

    override fun onResume() {
        super.onResume()
        Speakers.addListener(onSpeakers)
        Recorder.addListener(onRecorder)
        SleepTimer.addListener(onSleep)
        // Keeps the slider in step with the phone's volume buttons.
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(volumeChanged, android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"), RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(volumeChanged, android.content.IntentFilter("android.media.VOLUME_CHANGED_ACTION"))
        }
        readVolume()
        refresh()
        updateRecording()
        // Schedule corrections approved on the relay; redraw if any arrived.
        ScheduleChanges.refresh(this) {
            ui.post {
                if (isDestroyed) return@post
                showStation(Stations.all[selected])
                refresh()
                if (tab == 1) scheduleView.update(selected)
                radio?.refreshSchedule()
            }
        }
        updateSleep()
        updateRecordings()
    }

    override fun onPause() {
        Speakers.removeListener(onSpeakers)
        Recorder.removeListener(onRecorder)
        SleepTimer.removeListener(onSleep)
        unregisterReceiver(volumeChanged)
        super.onPause()
    }

    override fun onStop() {
        ui.removeCallbacks(tick)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        super.onStop()
    }

    /** Playing, or about to (buffering). False once stopped, paused or failed. */
    private fun isActive(c: MediaController) =
        c.playWhenReady && c.playbackState != Player.STATE_IDLE && c.playbackState != Player.STATE_ENDED

    /** Tap a logo: switch to that station and play (no change if it's already playing). */
    private fun pickStation(index: Int) {
        Speakers.target?.let { speaker ->
            if (Speakers.isActive && Speakers.stationIndex == index) return
            selectOnly(index)
            Speakers.play(speaker, index)
            return
        }
        val c = controller ?: return
        if (isActive(c) && currentIndex(c) == index) return
        play(c, index)
    }

    /** The Play/Stop button: stops, or plays the selected station. */
    private fun togglePlay() {
        Speakers.target?.let { speaker ->
            if (Speakers.isActive) { Speakers.stop(); SleepTimer.cancel() } else Speakers.play(speaker, selected)
            return
        }
        val c = controller ?: return
        if (isActive(c)) {
            // pause() clears "play when ready", so the screen (and the car) show stopped;
            // stop() then closes the stream connection.
            c.pause()
            c.stop()
        } else {
            play(c, selected)
        }
    }

    /** Record / Stop recording. Recording goes with playback on this phone, so it starts playing too. */
    private fun onRecordTapped() {
        when (Recorder.state) {
            Recorder.State.RECORDING -> { Recorder.stop(); return }
            Recorder.State.SAVING -> return
            Recorder.State.IDLE -> {}
        }
        if (Speakers.target != null) {
            toast("Recording works when playing on this phone. Pick \"This phone\" in the speaker list first.")
            return
        }
        if (Build.VERSION.SDK_INT < 29 &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE), REQUEST_STORAGE)
            return
        }
        val c = controller ?: return
        if (!isActive(c) || currentIndex(c) != selected) play(c, selected)
        Recorder.start(this, selected)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQUEST_STORAGE -> if (granted) onRecordTapped() else toast("To record, allow Tamil Radio to save files to your Music folder.")
            REQUEST_LIST -> if (granted) updateRecordings()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_DELETE) {
            if (resultCode == RESULT_OK) toast("Recording deleted")
            updateRecordings()
        }
    }

    private fun shareRecording(item: Recordings.Item) {
        val send = Intent(Intent.ACTION_SEND).setType(item.mime)
            .putExtra(Intent.EXTRA_STREAM, item.uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(Intent.createChooser(send, "Share recording"))
    }

    private fun confirmDelete(item: Recordings.Item) {
        val label = item.parts.show ?: Stations.all.getOrNull(item.parts.station)?.title ?: item.name
        android.app.AlertDialog.Builder(this)
            .setTitle("Delete this recording?")
            .setMessage("$label\n${item.name}\n\nIt's removed from Music/${Recorder.FOLDER} on this phone.")
            .setPositiveButton("Delete") { _, _ ->
                try {
                    if (Recordings.delete(this, item, REQUEST_DELETE)) {
                        toast("Recording deleted")
                        updateRecordings()
                    }
                } catch (e: Exception) {
                    toast("Couldn't delete it: ${e.message ?: e.javaClass.simpleName}")
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }


    /** The record button, and the panel's recording part: live time and size, then what was saved. */
    private fun updateRecording() {
        val time = Recording.duration(Recorder.elapsedMs)
        val size = Recording.size(Recorder.bytes)
        fun dot(square: Boolean) {
            recordDot.background = GradientDrawable().apply {
                if (square) cornerRadius = 3 * dp else shape = GradientDrawable.OVAL
                setColor(REC_RED)
            }
            recordDot.layoutParams = (recordDot.layoutParams as FrameLayout.LayoutParams).apply {
                width = ((if (square) 16 else 20) * dp).toInt(); height = width
            }
        }
        when (Recorder.state) {
            Recorder.State.RECORDING -> {
                dot(square = true)
                recordBlink = !recordBlink
                recordButton.alpha = 1f
                recordButton.contentDescription = "Stop recording"
                recordButton.isEnabled = true
                recordTitle.text = android.text.SpannableString("Recording  ●").apply {
                    setSpan(android.text.style.ForegroundColorSpan(if (recordBlink) REC_RED else Color.TRANSPARENT), length - 1, length, 0)
                }
                recordInfo.text = "$time · $size · ${Stations.all[Recorder.stationIndex].title}\nStops by itself at ${Recording.duration(Recording.LIMIT_MS)}"
                recordInfo.contentDescription = "Recording, $time, $size"
                recordInfo.isClickable = false
                recordBar.progress = (Recorder.elapsedMs / 1000).toInt()
                recordBar.visibility = View.VISIBLE
                recordStatus.visibility = View.VISIBLE
            }
            Recorder.State.SAVING -> {
                recordButton.isEnabled = false
                recordButton.alpha = 0.5f
                recordTitle.text = "Saving…"
                recordInfo.text = "$time · $size"
                recordStatus.visibility = View.VISIBLE
            }
            Recorder.State.IDLE -> {
                dot(square = false)
                recordButton.alpha = 1f
                recordButton.contentDescription = "Record"
                recordButton.isEnabled = true
                recordBar.visibility = View.GONE
                val saved = Recorder.lastSaved
                recordTitle.text = if (saved != null) "Saved to Recordings" else "Recording"
                val lines = listOfNotNull(
                    saved?.let { "$time · $size" + if (it.uri != null) " · Open" else "" },
                    Recorder.message,
                )
                recordInfo.text = lines.joinToString("\n")
                recordInfo.contentDescription = null
                recordInfo.isClickable = saved?.uri != null
                recordInfo.setOnClickListener { saved?.let { s -> s.uri?.let { u -> openRecording(u, s.mime, s.name) } } }
                // Shown after a recording, until the next one; hidden before the first.
                recordStatus.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
                updateRecordings()
            }
        }
        radio?.renderRecording()
    }

    private fun openRecording(uri: Uri, mime: String, name: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: ActivityNotFoundException) {
            toast("No app found to play $name. It's in Music/${Recorder.FOLDER}.")
        }
    }

    /** The carousel moved to the next (+1) or previous (-1) station. */
    private fun onCarouselSwipe(@Suppress("UNUSED_PARAMETER") direction: Int) = tuneTo(carousel.index)

    /** Moves to station [target]: switches live if something's playing, else just selects it. */
    private fun tuneTo(target: Int) {
        Speakers.target?.let { speaker ->
            val wasPlaying = Speakers.isActive
            selectOnly(target)
            if (wasPlaying) Speakers.play(speaker, target)
            return
        }
        val c = controller
        if (c != null && isActive(c)) {
            play(c, target)                          // playing: switch live
            showStation(Stations.all[target])
            updateButtons(playing = true)
        } else {
            selected = target                        // stopped: just select it
            Stations.saveLast(this, Stations.all[target].id)
            if (c != null && c.mediaItemCount == Stations.all.size) c.seekToDefaultPosition(target)
            showStation(Stations.all[target])
            updateButtons(playing = false)
        }
    }

    /** Selects a station on screen without playing it on this phone. */
    private fun selectOnly(index: Int) {
        selected = index
        Stations.saveLast(this, Stations.all[index].id)
        controller?.let { c -> if (c.mediaItemCount == Stations.all.size && !isActive(c)) c.seekToDefaultPosition(index) }
        showStation(Stations.all[index])
        refresh()
    }

    private fun play(c: MediaController, index: Int) {
        selected = index
        if (c.mediaItemCount != Stations.all.size) {
            c.setMediaItems(Stations.mediaItems(), index, C.TIME_UNSET)
        } else {
            c.seekToDefaultPosition(index)
        }
        c.prepare()
        c.play()
    }

    private fun currentIndex(c: MediaController): Int =
        if (c.mediaItemCount == 0) -1 else Stations.indexOf(c.currentMediaItem?.mediaId)

    /** Fades the glow behind the player to the station's colour. */
    private fun setGlow(rgb: Int, animate: Boolean) {
        bgAnimator?.cancel()
        val to = Color.argb(0x70, Color.red(rgb), Color.green(rgb), Color.blue(rgb))
        val from = glowColor
        val argb = android.animation.ArgbEvaluator()
        fun apply(f: Float) {
            glowColor = argb.evaluate(f, from, to) as Int
            glow.colors = intArrayOf(glowColor, Color.TRANSPARENT)
        }
        if (!animate) { apply(1f); return }
        bgAnimator = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 450
            addUpdateListener { a -> apply(a.animatedValue as Float) }
            start()
        }
    }

    private fun showArt(bytes: ByteArray?) {
        if (bytes == null || (bytes.contentEquals(shownArt) && carousel.index == selected)) return
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let {
            carousel.show(selected, it)
            val first = shownArt == null
            shownArt = bytes
            val rgb = colorCache.getOrPut(bytes.contentHashCode()) { StationColors.primaryOf(it) }
            setGlow(rgb, animate = !first)
        }
    }

    /** Station name, current show, next show and logo, for a station not (yet) playing. */
    private fun showStation(st: Station) {
        title.text = st.title
        artist.text = Stations.subtitleNow(st)
        setNext(st)
        showArt(Stations.logo(st))
        renderRadio()
    }

    private fun setNext(st: Station) {
        next.text = Schedule.nextLabel(st.id, withRj = true).orEmpty()
        next.visibility = if (next.text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun updateButtons(playing: Boolean) {
        lastPlaying = playing
        playIcon.setImageResource(if (playing) R.drawable.ic_stop else R.drawable.ic_play)
        playButton.contentDescription = if (playing) "Stop" else "Play"
        dots.text = Stations.all.indices.joinToString(" ") { if (it == selected) "●" else "○" }
        headerSub.text = "Chennai · ${Stations.all.size} stations live · " +
            Schedule.now().format(java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.ENGLISH)) + " IST"
        liveList.update(selected, if (playing) selected else null)
        if (tab == 1) scheduleView.update(selected)
        renderRadio()
    }

    private fun refresh() {
        refreshModern()
        renderRadio()
    }

    private fun refreshModern() {
        castButton.setImageResource(if (Speakers.target != null) R.drawable.ic_cast_connected else R.drawable.ic_cast)
        if (volumeOnSpeaker != (Speakers.target != null)) readVolume()
        updateSleep()
        Speakers.target?.let { speaker ->
            updateButtons(playing = Speakers.isActive)
            val station = Stations.all[selected]
            title.text = station.title
            artist.text = Stations.subtitleNow(station)
            setNext(station)
            showArt(Stations.logo(station))
            liveBadge.visibility = if (Speakers.state == Speakers.State.PLAYING) View.VISIBLE else View.GONE
            status.text = when (Speakers.state) {
                Speakers.State.CONNECTING -> "Connecting to ${speaker.name}…"
                Speakers.State.PLAYING -> "Playing on ${speaker.name}"
                Speakers.State.ERROR -> Speakers.message ?: "Couldn't play on ${speaker.name}."
                Speakers.State.IDLE -> "Ready to play on ${speaker.name}"
            }
            playButton.isEnabled = true
            return
        }
        val c = controller ?: return
        val playing = isActive(c)
        currentIndex(c).takeIf { it >= 0 }?.let { selected = it }
        updateButtons(playing)

        val station = Stations.all[selected]
        val md = c.currentMediaItem?.mediaMetadata?.takeIf { currentIndex(c) == selected }
        title.text = md?.title ?: station.title
        artist.text = md?.artist ?: Stations.subtitleNow(station)
        setNext(station)
        showArt(md?.artworkData ?: Stations.logo(station))
        liveBadge.visibility = if (playing && c.isPlaying) View.VISIBLE else View.GONE

        if (c.playerError != null && !playing) return
        status.text = when {
            !playing -> "Stopped"
            c.playbackState == Player.STATE_BUFFERING -> "Buffering…"
            c.isPlaying -> "Playing live"
            else -> "Starting…"
        }
    }

    private companion object {
        const val REQUEST_STORAGE = 7
        const val REQUEST_LIST = 8
        const val REQUEST_DELETE = 9
        val REC_RED = Color.rgb(0xFF, 0x4D, 0x4D)
    }
}
