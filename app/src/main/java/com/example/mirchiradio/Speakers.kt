package com.example.mirchiradio

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.images.WebImage
import android.net.Uri

/**
 * Playing on Wi-Fi speakers: Google Cast (Nest, "Chromecast built-in") and DLNA/UPnP
 * (Sonos, Denon/HEOS, Yamaha, Bose, smart TVs). The speaker streams the station
 * itself; the phone only tells it what to play, so playback carries on if the phone
 * leaves or locks. Kept in one place so the screen can come and go.
 */
object Speakers {

    sealed class Speaker {
        abstract val id: String
        abstract val name: String
        abstract val kind: String

        data class Upnp(val renderer: Dlna.Renderer) : Speaker() {
            override val id get() = renderer.location
            override val name get() = renderer.name
            override val kind get() = if (renderer.isSonos) "Sonos" else "DLNA speaker"
        }

        class Cast(val route: MediaRouter.RouteInfo) : Speaker() {
            override val id: String get() = route.id
            override val name: String get() = route.name
            override val kind get() = "Google Cast"
        }
    }

    enum class State { IDLE, CONNECTING, PLAYING, ERROR }

    /** Where playback goes: a speaker, or null for this phone. */
    var target: Speaker? = null
        private set
    var state = State.IDLE
        private set
    /** Error text when [state] is ERROR. */
    var message: String? = null
        private set
    /** The station index last sent to the speaker. */
    var stationIndex = -1
        private set

    val isActive get() = target != null && (state == State.PLAYING || state == State.CONNECTING)

    /** The stream relay (https), used for Cast: Cast devices want https. */
    private const val RELAY = "https://tamil-radio-relay.evershine-naren.workers.dev"
    private const val LOGO_BASE = "https://naren-bellala.github.io/Tamil-Radio-stations/logos/"

    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    private fun changed() { main.post { listeners.toList().forEach { it() } } }
    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }

    private lateinit var app: Context
    private var cast: CastContext? = null
    private var router: MediaRouter? = null
    private val castSelector = MediaRouteSelector.Builder()
        .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
        .build()

    /** Call once from the main thread. Cast needs Google Play services; without it only DLNA works. */
    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        router = MediaRouter.getInstance(app)
        cast = try {
            @Suppress("DEPRECATION")
            CastContext.getSharedInstance(app)
        } catch (e: Exception) {
            null
        }
        cast?.sessionManager?.addSessionManagerListener(castSessions, CastSession::class.java)
    }

    // ---- Finding speakers --------------------------------------------------------------

    private val upnpFound = linkedMapOf<String, Speaker.Upnp>()
    private var searching = false

    /** Speakers found so far: Cast ones (kept up to date by the system) and DLNA ones. */
    fun found(): List<Speaker> {
        val castRoutes = router?.routes.orEmpty()
            .filter { !it.isDefault && it.isEnabled && it.matchesSelector(castSelector) }
            .map { Speaker.Cast(it) }
        return (castRoutes + synchronized(upnpFound) { upnpFound.values.toList() }).sortedBy { it.name.lowercase() }
    }

    val isSearching get() = searching

    private val routeCallback = object : MediaRouter.Callback() {
        override fun onRouteAdded(r: MediaRouter, route: MediaRouter.RouteInfo) { changed() }
        override fun onRouteChanged(r: MediaRouter, route: MediaRouter.RouteInfo) { changed() }
        override fun onRouteRemoved(r: MediaRouter, route: MediaRouter.RouteInfo) { changed() }
    }

    /** Looks for speakers for about 8 seconds (Cast keeps scanning until [stopSearch]). */
    fun startSearch() {
        router?.addCallback(castSelector, routeCallback, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        startSonosSearch()
        if (searching) return
        searching = true
        changed()
        Thread {
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val lock = wifi.createMulticastLock("tamilradio-speakers").apply { setReferenceCounted(false); acquire() }
            try {
                Dlna.discover(8000) { r ->
                    synchronized(upnpFound) {
                        if (upnpFound.values.any { it.renderer.avTransportUrl == r.avTransportUrl }) return@discover
                        upnpFound[r.location] = Speaker.Upnp(r)
                    }
                    changed()
                }
            } catch (e: Exception) {
                // No Wi-Fi, or multicast blocked: just nothing found.
            } finally {
                lock.release()
                searching = false
                changed()
            }
        }.start()
    }

    fun stopSearch() {
        router?.removeCallback(routeCallback)
        stopSonosSearch()
    }

    // Sonos also announces itself over mDNS ("_sonos._tcp"), the way Cast speakers do.
    // A second way to find it, for networks where the DLNA search (SSDP) doesn't get through.
    private var nsd: android.net.nsd.NsdManager? = null
    private var sonosListener: android.net.nsd.NsdManager.DiscoveryListener? = null
    private val toResolve = ArrayDeque<android.net.nsd.NsdServiceInfo>()
    private var resolving = false

    private fun startSonosSearch() {
        if (sonosListener != null) return
        val manager = app.getSystemService(Context.NSD_SERVICE) as? android.net.nsd.NsdManager ?: return
        nsd = manager
        val listener = object : android.net.nsd.NsdManager.DiscoveryListener {
            override fun onServiceFound(info: android.net.nsd.NsdServiceInfo) {
                main.post { toResolve.addLast(info); resolveNext() }
            }
            override fun onServiceLost(info: android.net.nsd.NsdServiceInfo) {}
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) { main.post { sonosListener = null } }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
        }
        sonosListener = listener
        try {
            manager.discoverServices("_sonos._tcp", android.net.nsd.NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            sonosListener = null
        }
    }

    private fun stopSonosSearch() {
        val l = sonosListener ?: return
        sonosListener = null
        try { nsd?.stopServiceDiscovery(l) } catch (e: Exception) { /* already stopped */ }
        toResolve.clear()
    }

    // Older Android resolves one service at a time: queue them.
    private fun resolveNext() {
        if (resolving) return
        val info = toResolve.removeFirstOrNull() ?: return
        resolving = true
        @Suppress("DEPRECATION")
        nsd?.resolveService(info, object : android.net.nsd.NsdManager.ResolveListener {
            override fun onServiceResolved(resolved: android.net.nsd.NsdServiceInfo) {
                @Suppress("DEPRECATION")
                val host = resolved.host?.hostAddress
                if (host != null && !host.contains(':')) addByLocation(Dlna.sonosLocation(host))
                main.post { resolving = false; resolveNext() }
            }
            override fun onResolveFailed(failed: android.net.nsd.NsdServiceInfo, code: Int) {
                main.post { resolving = false; resolveNext() }
            }
        }) ?: run { resolving = false }
    }

    private fun addByLocation(location: String) {
        if (synchronized(upnpFound) { location in upnpFound }) return
        Thread {
            val r = runCatching { Dlna.describe(location) }.getOrNull() ?: return@Thread
            // The same speaker may already be listed from the other search, under another URL.
            synchronized(upnpFound) {
                if (upnpFound.values.any { it.renderer.avTransportUrl == r.avTransportUrl }) return@Thread
                upnpFound[r.location] = Speaker.Upnp(r)
            }
            changed()
        }.start()
    }

    // ---- Playing -------------------------------------------------------------------------

    private fun set(newState: State, msg: String? = null) {
        state = newState
        message = msg
        changed()
    }

    /** Plays station [index] on [speaker] (and makes it the target). */
    fun play(speaker: Speaker, index: Int) {
        Crash.note("speaker: play station ${index + 1} on ${speaker.javaClass.simpleName}")
        val previous = target
        if (previous is Speaker.Cast && speaker !is Speaker.Cast) endCastSession()
        target = speaker
        stationIndex = index
        set(State.CONNECTING)
        when (speaker) {
            is Speaker.Upnp -> Thread {
                try {
                    if (previous is Speaker.Upnp && previous.id != speaker.id) runCatching { Dlna.stop(previous.renderer) }
                    Dlna.play(speaker.renderer, Stations.all[index], logoUrl(index))
                    if (target === speaker && stationIndex == index) { set(State.PLAYING); watch(speaker) }
                } catch (e: Exception) {
                    if (target === speaker) set(State.ERROR, (e as? Dlna.Failure)?.message ?: "Couldn't play on ${speaker.name}.")
                }
            }.start()
            is Speaker.Cast -> {
                if (previous is Speaker.Upnp) Thread { runCatching { Dlna.stop(previous.renderer) } }.start()
                val session = cast?.sessionManager?.currentCastSession
                if (session != null && session.isConnected && session.castDevice?.deviceId == castDeviceId(speaker)) {
                    loadOnCast(session)
                } else {
                    if (cast == null) { set(State.ERROR, "Google Cast needs Google Play services."); return }
                    router?.selectRoute(speaker.route)   // the session listener loads the station
                }
            }
        }
    }

    /** Stops the speaker but keeps it as the target. */
    fun stop() {
        when (val t = target) {
            is Speaker.Upnp -> Thread { runCatching { Dlna.stop(t.renderer) } }.start()
            is Speaker.Cast -> cast?.sessionManager?.currentCastSession?.remoteMediaClient?.stop()
            null -> {}
        }
        set(State.IDLE)
    }

    /** Back to playing on this phone: stops the speaker and forgets it. */
    fun disconnect() {
        val t = target
        target = null
        stationIndex = -1
        when (t) {
            is Speaker.Upnp -> Thread { runCatching { Dlna.stop(t.renderer) } }.start()
            is Speaker.Cast -> endCastSession()
            null -> {}
        }
        set(State.IDLE)
    }

    /** Volume 0–100 on the target speaker (no-op if it can't). */
    fun setVolume(volume: Int) {
        when (val t = target) {
            is Speaker.Upnp -> Thread { runCatching { Dlna.setVolume(t.renderer, volume) } }.start()
            is Speaker.Cast -> runCatching { cast?.sessionManager?.currentCastSession?.volume = volume / 100.0 }
            null -> {}
        }
    }

    /** Reads the target speaker's volume (0–100) off the main thread; null if unknown. */
    fun readVolume(result: (Int?) -> Unit) {
        when (val t = target) {
            is Speaker.Upnp -> Thread {
                val v = runCatching { Dlna.volume(t.renderer) }.getOrNull()
                main.post { result(v) }
            }.start()
            is Speaker.Cast -> result(cast?.sessionManager?.currentCastSession?.let { (it.volume * 100).toInt() })
            null -> result(null)
        }
    }

    private fun logoUrl(index: Int): String =
        LOGO_BASE + app.resources.getResourceEntryName(Stations.all[index].logo) + ".jpg"

    // DLNA speakers don't say when they stop (e.g. from their own app): ask now and then.
    private fun watch(speaker: Speaker.Upnp) {
        main.postDelayed(object : Runnable {
            var misses = 0
            override fun run() {
                if (target !== speaker || state != State.PLAYING) return
                Thread {
                    val s = runCatching { Dlna.state(speaker.renderer) }.getOrNull()
                    main.post {
                        if (target !== speaker || state != State.PLAYING) return@post
                        misses = if (s == "STOPPED" || s == "PAUSED_PLAYBACK" || s == "NO_MEDIA_PRESENT") misses + 1 else 0
                        if (misses >= 2) set(State.IDLE) else main.postDelayed(this, 10_000)
                    }
                }.start()
            }
        }, 10_000)
    }

    // ---- Google Cast ---------------------------------------------------------------------

    private fun castDeviceId(s: Speaker.Cast): String? =
        com.google.android.gms.cast.CastDevice.getFromBundle(s.route.extras)?.deviceId

    private fun endCastSession() {
        cast?.sessionManager?.endCurrentSession(true)
    }

    /** True while the speaker plays (or tries) the MP4 version of an AAC station (see [castStream]). */
    private var castUsingMp4 = false
    private var fellBackAt = 0L
    /** When the speaker last started playing, and recent reconnects after the stream dropped. */
    private var castPlayingSince = 0L
    private val reconnects = ArrayDeque<Long>()

    private fun loadOnCast(session: CastSession, mp4: Boolean = true) {
        val client = session.remoteMediaClient ?: run { set(State.ERROR, "The speaker isn't ready. Try again."); return }
        val st = Stations.all.getOrNull(stationIndex) ?: return
        val (url, type) = castStream(RELAY, st, mp4)
        castUsingMp4 = type == "audio/mp4"
        Crash.note("cast: load $url")
        val md = MediaMetadata(MediaMetadata.MEDIA_TYPE_MUSIC_TRACK).apply {
            putString(MediaMetadata.KEY_TITLE, st.title)
            putString(MediaMetadata.KEY_ARTIST, Stations.subtitleNow(st))
            addImage(WebImage(Uri.parse(logoUrl(stationIndex))))
        }
        val info = MediaInfo.Builder(url)
            .setStreamType(MediaInfo.STREAM_TYPE_LIVE)
            .setContentType(type)
            .setMetadata(md)
            .build()
        client.unregisterCallback(castStatus)
        client.registerCallback(castStatus)
        client.load(MediaLoadRequestData.Builder().setMediaInfo(info).setAutoplay(true).build())
            .setResultCallback { r ->
                if (!r.status.isSuccess && target is Speaker.Cast) {
                    Crash.note("cast: load failed, status ${r.status.statusCode}")
                    castFailed(session)
                }
            }
    }

    /**
     * A speaker that won't take the MP4 gets the plain stream; otherwise it's an error.
     * Runs later, never inside the speaker's callbacks: loading changes their list.
     */
    private fun castFailed(session: CastSession? = cast?.sessionManager?.currentCastSession) = main.post {
        if (target !is Speaker.Cast) return@post
        if (castUsingMp4 && session != null && session.isConnected) {
            Crash.note("cast: falling back to the plain stream")
            castUsingMp4 = false; fellBackAt = android.os.SystemClock.elapsedRealtime()
            loadOnCast(session, mp4 = false)
        } else if (android.os.SystemClock.elapsedRealtime() - fellBackAt > 5_000) {
            // (Not the same failure reported twice, which would hide the fallback.)
            set(State.ERROR, "The speaker couldn't play this station.")
        }
    }

    /**
     * The speaker's stream ended after playing a while: a live station never ends, so the
     * connection dropped. Load it again, up to 3 times in 10 minutes. False if not.
     */
    private fun reconnectCast(): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (castPlayingSince == 0L || now - castPlayingSince < 20_000) return false
        while (reconnects.isNotEmpty() && now - reconnects.first() > 10 * 60_000) reconnects.removeFirst()
        if (reconnects.size >= 3) return false
        reconnects.addLast(now)
        castPlayingSince = 0L
        val mp4 = castUsingMp4
        Crash.note("cast: stream dropped, reconnecting")
        main.post {
            val session = cast?.sessionManager?.currentCastSession
            if (target is Speaker.Cast && session != null && session.isConnected) { set(State.CONNECTING); loadOnCast(session, mp4) }
        }
        return true
    }

    private val castStatus = object : RemoteMediaClient.Callback() {
        private var last = ""
        override fun onStatusUpdated() {
            if (target !is Speaker.Cast) return
            val client = cast?.sessionManager?.currentCastSession?.remoteMediaClient ?: return
            val now = "state ${client.playerState} idle ${client.idleReason}"
            if (now != last) { last = now; Crash.note("cast: $now") }
            when (client.playerState) {
                MediaStatus.PLAYER_STATE_PLAYING -> {
                    if (state != State.PLAYING) castPlayingSince = android.os.SystemClock.elapsedRealtime()
                    set(State.PLAYING)
                }
                MediaStatus.PLAYER_STATE_BUFFERING, MediaStatus.PLAYER_STATE_LOADING -> if (state != State.PLAYING) set(State.CONNECTING)
                MediaStatus.PLAYER_STATE_IDLE -> when (client.idleReason) {
                    MediaStatus.IDLE_REASON_ERROR -> if (!reconnectCast()) castFailed()
                    MediaStatus.IDLE_REASON_FINISHED -> if (!reconnectCast() && state == State.PLAYING) set(State.IDLE)
                    else -> if (state == State.PLAYING) set(State.IDLE)
                }
                else -> {}
            }
        }
    }

    private val castSessions = object : SessionManagerListener<CastSession> {
        override fun onSessionStarted(session: CastSession, sessionId: String) {
            if (target is Speaker.Cast && state == State.CONNECTING) loadOnCast(session)
        }
        override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) {
            if (target is Speaker.Cast && state == State.CONNECTING) loadOnCast(session)
        }
        override fun onSessionStartFailed(session: CastSession, error: Int) {
            Crash.note("cast: session start failed $error")
            if (target is Speaker.Cast) set(State.ERROR, "Couldn't connect to the speaker.")
        }
        override fun onSessionEnded(session: CastSession, error: Int) {
            Crash.note("cast: session ended $error")
            if (target is Speaker.Cast) { target = null; stationIndex = -1; set(State.IDLE) }
        }
        override fun onSessionStarting(session: CastSession) {}
        override fun onSessionEnding(session: CastSession) {}
        override fun onSessionResuming(session: CastSession, sessionId: String) {}
        override fun onSessionResumeFailed(session: CastSession, error: Int) {}
        override fun onSessionSuspended(session: CastSession, reason: Int) {}
    }
}

/**
 * Where a Cast speaker gets [st]: the address on the relay and its type. AAC stations
 * as MP4 when [mp4]: their HE-AAC stream only reveals itself while decoding, and some
 * speakers (a Samsung soundbar) stop a few seconds in. The relay's .mp4 says what it is
 * up front. The plain stream is the fallback.
 */
fun castStream(relay: String, st: Station, mp4: Boolean): Pair<String, String> {
    val channel = st.streamUrl.substringAfterLast('/')
    val format = StationFormat.of(st)
    return if (mp4 && format == StationFormat.AAC) "$relay/$channel.mp4" to "audio/mp4" else "$relay/$channel" to format.mime
}
