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
    private lateinit var updateButton: TextView
    private val tiles = mutableListOf<LogoTile>()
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
        if (Build.VERSION.SDK_INT >= 33) {
            // So the playback notification (with its stop button) is shown.
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
        dp = resources.displayMetrics.density
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val pad = (20 * dp).toInt()

        selected = Stations.lastIndex(this)

        // Artwork: a carousel of station logos; swipe or tap a side logo to change station.
        val artSize = minOf((screenW * 0.62f).toInt(), (screenH * 0.30f).toInt())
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
            ).apply { leftMargin = -pad; rightMargin = -pad; bottomMargin = (4 * dp).toInt() })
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
            ).apply { topMargin = (16 * dp).toInt(); bottomMargin = (20 * dp).toInt() })
            addView(grid, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            background = bgDrawable
            addView(root)
        }
        // Android 15 draws apps edge to edge: keep content clear of the system bars.
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val (top, bottom) = if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                bars.top to bars.bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetTop to insets.systemWindowInsetBottom
            }
            root.setPadding(pad, top + pad, pad, bottom + pad)
            insets
        }
        setContentView(scroll)

        showStation(Stations.all[selected])
        status.text = "Connecting…"
        playButton.isEnabled = false
        updateButtons(playing = false)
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
        val c = controller ?: return
        if (isActive(c) && currentIndex(c) == index) return
        play(c, index)
    }

    /** The Play/Stop button: stops, or plays the selected station. */
    private fun togglePlay() {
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

    /** The carousel moved to the next (+1) or previous (-1) station. */
    private fun onCarouselSwipe(@Suppress("UNUSED_PARAMETER") direction: Int) {
        val target = carousel.index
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
    }

    private fun refresh() {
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
}
