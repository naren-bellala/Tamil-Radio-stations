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
 * Phone screen, top to bottom: artwork (song cover or station logo; swipe it left
 * or right to change station), page dots, what's on (station, show/RJ, status,
 * next show), a full-width Play/Stop button, and a grid of station logos.
 * Tapping a logo switches to that station and plays it.
 * Wide screens (tablets, unfolded foldables): an "On air now" station list on the
 * left ([StationList]) replaces the logo grid, and the player sits on the right.
 */
class MainActivity : Activity() {

    /** Background: a gradient from the artwork's main colour; fades on change. */
    private var bgColors = StationColors.gradientFor(StationColors.DEFAULT)
    private val bgDrawable = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, bgColors)
    private var bgAnimator: android.animation.ValueAnimator? = null
    private val colorCache = mutableMapOf<Int, Int>()
    private val dim = Color.rgb(0xC8, 0xA0, 0xA0)

    private lateinit var carousel: Carousel
    /** Decoded station logos, by station index (for the carousel). */
    private val logoBitmaps = mutableMapOf<Int, android.graphics.Bitmap?>()
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var status: TextView
    private lateinit var next: TextView
    private lateinit var dots: TextView
    private lateinit var playButton: TextView
    private lateinit var recordButton: TextView
    private lateinit var recordInfo: TextView
    private lateinit var recordBar: android.widget.ProgressBar
    private var recordBlink = false
    private val onRecorder: () -> Unit = { updateRecording() }
    private lateinit var updateButton: TextView
    private lateinit var castButton: ImageView
    private val onSpeakers: () -> Unit = { refresh() }
    private val tiles = mutableListOf<LogoTile>()
    /** The left-hand station list on wide screens (tablets, unfolded foldables); else null. */
    private var stationList: StationList? = null
    /** The station shown/selected; follows the player once it has stations loaded. */
    private var selected = 0
    private var shownArt: ByteArray? = null
    private var dp = 1f

    private val ui = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() { refresh(); ui.postDelayed(this, 30_000) }
    }
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val controller: MediaController?
        get() = controllerFuture?.takeIf { it.isDone }?.get()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Stations.init(this)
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
        val wide = cfg.screenWidthDp >= 600 && cfg.screenWidthDp >= cfg.screenHeightDp * 0.8f
        val screenW = resources.displayMetrics.widthPixels.let { if (wide) it / 2 else it }

        selected = Stations.lastIndex(this)

        // Artwork: a carousel of station logos; swipe or tap a side logo to change station.
        val artSize = if (wide) minOf((screenW * 0.55f).toInt(), (screenH * 0.38f).toInt())
            else minOf((screenW * 0.62f).toInt(), (screenH * 0.30f).toInt())
        carousel = Carousel(this, artSize, Stations.all.size) { i ->
            logoBitmaps.getOrPut(i) {
                Stations.logo(Stations.all[i]).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
            }
        }
        carousel.onSwipe = { direction -> onCarouselSwipe(direction) }
        dots = text(12f, dim).apply { letterSpacing = 0.3f; setPadding(0, 0, 0, (10 * dp).toInt()) }
        title = text(22f, Color.WHITE, bold = true)
        artist = text(15f, Color.rgb(0xF0, 0xD0, 0xD0))
        status = text(13f, dim).apply { setPadding(0, (4 * dp).toInt(), 0, 0) }
        next = text(13f, dim)

        // The one Play/Stop button: full width, white, rounded.
        playButton = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(bgColors[0])
            background = GradientDrawable().apply { cornerRadius = 28 * dp; setColor(Color.WHITE) }
            elevation = 6 * dp
            isClickable = true
            setOnClickListener { togglePlay() }
        }

        // Record: under Play/Stop. Shows time and size while recording, then where it was saved.
        recordButton = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 24 * dp
                setColor(Color.argb(0x26, 255, 255, 255))
                setStroke((1.5f * dp).toInt(), Color.argb(0xCC, 255, 255, 255))
            }
            isClickable = true
            setOnClickListener { onRecordTapped() }
        }
        recordInfo = text(13f, Color.WHITE).apply {
            setPadding((8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
        }
        recordBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = (Recording.LIMIT_MS / 1000).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(REC_RED)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.argb(0x40, 255, 255, 255))
        }

        // Station logos, 3 per row.
        val cols = 3
        val gap = (10 * dp).toInt()
        val tileSize = (screenW - 2 * pad - (cols - 1) * gap) / cols
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        Stations.all.chunked(cols).forEachIndexed { rowIndex, rowStations ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_HORIZONTAL }
            rowStations.forEachIndexed { col, s ->
                val index = rowIndex * cols + col
                row.addView(stationTile(s, index), LinearLayout.LayoutParams(tileSize, tileSize).apply {
                    if (col > 0) leftMargin = gap
                })
            }
            grid.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { if (rowIndex > 0) topMargin = gap })
        }

        // Top row: installed version (left), share (right).
        val version = installedVersion()
        val topBar = FrameLayout(this).apply {
            addView(text(12f, dim).apply { text = "v$version"; gravity = Gravity.START or Gravity.CENTER_VERTICAL },
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START))
            val shareSize = (40 * dp).toInt()
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_share)
                scaleType = ImageView.ScaleType.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0x33, 255, 255, 255)) }
                contentDescription = "Share Tamil Radio"
                isClickable = true
                setOnClickListener { shareApp() }
            }, FrameLayout.LayoutParams(shareSize, shareSize, Gravity.END or Gravity.CENTER_VERTICAL))
            castButton = ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_cast)
                scaleType = ImageView.ScaleType.CENTER
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.argb(0x33, 255, 255, 255)) }
                contentDescription = "Play on a Wi-Fi speaker"
                isClickable = true
                setOnClickListener { showSpeakerDialog() }
            }
            addView(castButton, FrameLayout.LayoutParams(shareSize, shareSize, Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = shareSize + (12 * dp).toInt()
            })
        }
        // Shown only when GitHub has a newer release than this one.
        updateButton = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = 22 * dp
                setColor(Color.argb(0x40, 255, 255, 255))
                setStroke((1.5f * dp).toInt(), Color.WHITE)
            }
            setPadding(0, (10 * dp).toInt(), 0, (10 * dp).toInt())
            isClickable = true
            visibility = View.GONE
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            clipToPadding = false
            addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (44 * dp).toInt()))
            addView(updateButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4 * dp).toInt(); bottomMargin = (12 * dp).toInt() })
            // Full screen width (past the page padding), so side logos run off the edges.
            addView(carousel, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, artSize + (24 * dp).toInt()
            ).apply { val edge = if (wide) 2 * pad else pad; leftMargin = -edge; rightMargin = -edge; bottomMargin = (4 * dp).toInt() })
            addView(dots)
            addView(title); addView(artist); addView(status); addView(next)
            addView(text(12f, dim).apply {
                text = "Wrong show? Tell us what's on"
                paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
                setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (2 * dp).toInt())
                isClickable = true
                setOnClickListener { showReportDialog() }
            })
            addView(playButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (56 * dp).toInt()
            ).apply { topMargin = (16 * dp).toInt(); bottomMargin = (12 * dp).toInt() })
            addView(recordButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (48 * dp).toInt()
            ))
            addView(recordInfo, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
            addView(recordBar, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, (4 * dp).toInt()
            ).apply { leftMargin = (8 * dp).toInt(); rightMargin = (8 * dp).toInt(); topMargin = (4 * dp).toInt() })
            addView(View(this@MainActivity), LinearLayout.LayoutParams(1, (20 * dp).toInt()))
            if (!wide) addView(grid, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        if (wide) {
            tiles.clear()                            // the list replaces the logo grid
            // Centre the player in its pane when there's room to spare.
            root.gravity = Gravity.CENTER
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = bgDrawable
            addView(root)
        }
        val list = if (wide) StationList(this) { i -> pickStation(i) } else null
        stationList = list
        val listScroll = list?.let {
            ScrollView(this).apply {
                isFillViewport = true
                setBackgroundColor(Color.rgb(0x14, 0x11, 0x11))
                addView(it)
            }
        }
        val content: View = if (listScroll == null) scroll else LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(listScroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            addView(scroll, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        // Android 15 draws apps edge to edge: keep content clear of the system bars
        // (and of a side navigation bar or camera cut-out in landscape).
        content.setOnApplyWindowInsetsListener { _, insets ->
            val bars = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    .let { intArrayOf(it.left, it.top, it.right, it.bottom) }
            } else {
                @Suppress("DEPRECATION")
                intArrayOf(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            val (left, top, right, bottom) = bars.toList()
            if (list == null) {
                root.setPadding(pad + left, top + pad, pad + right, bottom + pad)
            } else {
                list.setPadding(pad + left, top + pad, pad, bottom + pad)
                root.setPadding(pad * 2, top + pad, pad * 2 + right, bottom + pad)
            }
            insets
        }
        setContentView(content)

        showStation(Stations.all[selected])
        status.text = "Connecting…"
        playButton.isEnabled = false
        updateButtons(playing = false)
        updateRecording()
        checkForUpdate(version)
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
                updateButton.setOnClickListener {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.pageUrl)))
                    } catch (e: ActivityNotFoundException) {
                        status.text = release.pageUrl
                    }
                }
                updateButton.visibility = View.VISIBLE
            }
        }.start()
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
                val body = Reports.payload(st.id, listed?.label(), show.text.toString(), rj.text.toString(), note.text.toString())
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

    /** A logo tile (gradient, shadow, white border when selected). */
    private fun stationTile(s: Station, index: Int): LogoTile {
        val bmp = Stations.logo(s).let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        return LogoTile(this, bmp).apply {
            contentDescription = s.title
            isEnabled = false
            setOnClickListener { pickStation(index) }
            tiles += this
        }
    }

    private fun rounded(v: View, radius: Float) {
        v.clipToOutline = true
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, o: Outline) = o.setRoundRect(0, 0, view.width, view.height, radius)
        }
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
                    }
                })
                playButton.isEnabled = true
                tiles.forEach { it.isEnabled = true }
                ui.post(tick)
            }, MoreExecutors.directExecutor())
        }
    }

    override fun onResume() {
        super.onResume()
        Speakers.addListener(onSpeakers)
        Recorder.addListener(onRecorder)
        refresh()
        updateRecording()
    }

    override fun onPause() {
        Speakers.removeListener(onSpeakers)
        Recorder.removeListener(onRecorder)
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
            if (Speakers.isActive) Speakers.stop() else Speakers.play(speaker, selected)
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
        if (requestCode != REQUEST_STORAGE) return
        if (grantResults.firstOrNull() == android.content.pm.PackageManager.PERMISSION_GRANTED) onRecordTapped()
        else toast("To record, allow Tamil Radio to save files to your Music folder.")
    }

    private fun toast(msg: String) = android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show()

    /** The Record button and the line under it: live time and size, or what was saved. */
    private fun updateRecording() {
        val dot = { color: Int, rest: String ->
            android.text.SpannableString("●  $rest").apply {
                setSpan(android.text.style.ForegroundColorSpan(color), 0, 1, 0)
            }
        }
        val time = Recording.duration(Recorder.elapsedMs)
        val size = Recording.size(Recorder.bytes)
        when (Recorder.state) {
            Recorder.State.RECORDING -> {
                recordButton.text = "■   Stop recording"
                recordButton.contentDescription = "Stop recording"
                recordButton.isEnabled = true
                recordBlink = !recordBlink
                recordInfo.text = dot(if (recordBlink) REC_RED else Color.TRANSPARENT,
                    "Recording ${Stations.all[Recorder.stationIndex].title}\n$time · $size   (max ${Recording.duration(Recording.LIMIT_MS)})")
                recordInfo.contentDescription = "Recording, $time, $size"
                recordInfo.isClickable = false
                recordInfo.visibility = View.VISIBLE
                recordBar.progress = (Recorder.elapsedMs / 1000).toInt()
                recordBar.visibility = View.VISIBLE
            }
            Recorder.State.SAVING -> {
                recordButton.text = "Saving…"
                recordButton.isEnabled = false
                recordInfo.text = "$time · $size"
                recordBar.visibility = View.VISIBLE
            }
            Recorder.State.IDLE -> {
                recordButton.text = dot(REC_RED, "Record")
                recordButton.contentDescription = "Record"
                recordButton.isEnabled = true
                recordBar.visibility = View.GONE
                val saved = Recorder.lastSaved
                val lines = listOfNotNull(
                    Recorder.message,
                    saved?.let { "Saved $time · $size to Music/${Recorder.FOLDER}" + if (it.uri != null) " · Open" else "" },
                )
                recordInfo.text = lines.joinToString("\n")
                recordInfo.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
                recordInfo.isClickable = saved?.uri != null
                recordInfo.setOnClickListener { saved?.let(::openRecording) }
            }
        }
    }

    private fun openRecording(saved: Recorder.Saved) {
        val uri = saved.uri ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, saved.mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: ActivityNotFoundException) {
            toast("No app found to play ${saved.name}. It's in Music/${Recorder.FOLDER}.")
        }
    }

    /** The carousel moved to the next (+1) or previous (-1) station. */
    private fun onCarouselSwipe(@Suppress("UNUSED_PARAMETER") direction: Int) {
        val target = carousel.index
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

    /** Fades the background (and the Play/Stop text) to new gradient colours. */
    private fun setBackground(to: IntArray, animate: Boolean) {
        bgAnimator?.cancel()
        val from = bgColors.copyOf()
        val argb = android.animation.ArgbEvaluator()
        fun apply(f: Float) {
            bgColors = IntArray(to.size) { argb.evaluate(f, from[it], to[it]) as Int }
            bgDrawable.colors = bgColors
            playButton.setTextColor(bgColors[0])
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
            setBackground(StationColors.gradientFor(rgb), animate = !first)
        }
    }

    /** Station name, current show, next show and logo, for a station not (yet) playing. */
    private fun showStation(st: Station) {
        title.text = st.title
        artist.text = Stations.subtitleNow(st)
        next.text = Schedule.nextLabel(st.id).orEmpty()
        showArt(Stations.logo(st))
    }

    private fun updateButtons(playing: Boolean) {
        playButton.text = if (playing) "■   Stop" else "▶   Play"
        playButton.contentDescription = if (playing) "Stop" else "Play"
        tiles.forEachIndexed { i, tile ->
            tile.selectedStation = i == selected
            tile.alpha = if (i == selected) 1f else 0.8f
        }
        dots.text = Stations.all.indices.joinToString(" ") { if (it == selected) "●" else "○" }
        stationList?.update(selected, if (playing) selected else null)
    }

    private fun refresh() {
        castButton.setImageResource(if (Speakers.target != null) R.drawable.ic_cast_connected else R.drawable.ic_cast)
        Speakers.target?.let { speaker ->
            updateButtons(playing = Speakers.isActive)
            val station = Stations.all[selected]
            title.text = station.title
            artist.text = Stations.subtitleNow(station)
            next.text = Schedule.nextLabel(station.id).orEmpty()
            showArt(Stations.logo(station))
            status.text = when (Speakers.state) {
                Speakers.State.CONNECTING -> "Connecting to ${speaker.name}…"
                Speakers.State.PLAYING -> "● Live on ${speaker.name}"
                Speakers.State.ERROR -> Speakers.message ?: "Couldn't play on ${speaker.name}."
                Speakers.State.IDLE -> "Ready to play on ${speaker.name}"
            }
            playButton.isEnabled = true
            tiles.forEach { it.isEnabled = true }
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
        next.text = Schedule.nextLabel(station.id).orEmpty()
        showArt(md?.artworkData ?: Stations.logo(station))

        if (c.playerError != null && !playing) return
        status.text = when {
            !playing -> "Stopped"
            c.playbackState == Player.STATE_BUFFERING -> "Buffering…"
            c.isPlaying -> "● Live"
            else -> "Starting…"
        }
    }

    private companion object {
        const val REQUEST_STORAGE = 7
        val REC_RED = Color.rgb(0xFF, 0x4D, 0x4D)
    }
}
