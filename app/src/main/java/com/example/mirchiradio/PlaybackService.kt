package com.example.mirchiradio

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.Executors

/**
 * Plays the radio streams and exposes them to Android Auto, the phone
 * notification and lock screen through a Media3 MediaLibrarySession.
 * All stations form one playlist, so next/previous switches station.
 *
 * What's shown: if the stream sends a song title, the song (with cover art from
 * iTunes when found); otherwise the station name and logo.
 */
@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
class PlaybackService : MediaLibraryService() {

    companion object {
        private const val ROOT_ID = "root"

        private fun rootItem(): MediaItem = MediaItem.Builder()
            .setMediaId(ROOT_ID)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Stations")
                    .setIsPlayable(false)
                    .setIsBrowsable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                    .build()
            )
            .build()
    }

    private var session: MediaLibrarySession? = null
    private lateinit var exo: ExoPlayer
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    /** The song currently shown, per playlist index; null = showing the station. */
    private val shownSong = mutableMapOf<Int, Song>()

    override fun onCreate() {
        super.onCreate()
        Stations.init(this)
        ScheduleChanges.load(this)
        ScheduleChanges.refresh(this)
        exo = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        exo.repeatMode = Player.REPEAT_MODE_ALL // next on the last station wraps around
        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                Crash.note("player: station ${item?.mediaId}")
                item?.mediaId?.let { Stations.saveLast(this@PlaybackService, it) }
                // Song info belongs to the station that was playing; clear it elsewhere.
                shownSong.keys.filter { it != exo.currentMediaItemIndex }.forEach(::showStation)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                Crash.note("player: ${if (playWhenReady) "play" else "stop"} ($reason)")
                if (!playWhenReady) {
                    // Stopped by hand: the sleep timer has nothing left to do (unless a speaker plays).
                    if (Speakers.target == null) SleepTimer.cancel()
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                Crash.note("player: error ${error.errorCodeName}")
            }

            override fun onMetadata(metadata: Metadata) {
                for (i in 0 until metadata.length()) {
                    val icy = metadata.get(i) as? IcyInfo ?: continue
                    onStreamTitle(icy.title)
                }
            }
        })

        val player = object : ForwardingPlayer(exo) {
            // A live stream can't really "resume": after a pause, jump back to live
            // (this reopens the connection), and recover from a dropped connection.
            override fun play() {
                if (mediaItemCount == 0) {
                    setMediaItems(Stations.mediaItems(), Stations.lastIndex(this@PlaybackService), C.TIME_UNSET)
                }
                if (!isPlaying) {
                    if (playbackState == Player.STATE_IDLE) prepare()
                    seekToDefaultPosition()
                }
                super.play()
            }

            // Show exactly what this service decided (station or song), not the raw
            // stream info, which would put an empty title on screen when the stream
            // sends a blank one.
            override fun getMediaMetadata(): MediaMetadata =
                currentMediaItem?.mediaMetadata ?: MediaMetadata.EMPTY
        }

        // Tapping the player in the notifications, on the lock screen or in Samsung's Now Bar opens the app.
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback()).setSessionActivity(openApp).build()
        SleepTimer.onExpire = { exo.pause(); exo.stop() }
        main.post(scheduleTick)
    }

    /** Every 30 s: if a show changed, update what's shown (car, notification, list). */
    private val lastSubtitle = mutableMapOf<String, String>()
    private val scheduleTick = object : Runnable {
        override fun run() {
            var listChanged = false
            Stations.all.forEach { s ->
                val sub = Stations.subtitleNow(s)
                if (lastSubtitle.put(s.id, sub) != sub) listChanged = true
            }
            for (i in 0 until exo.mediaItemCount) {
                val station = Stations.byId(exo.getMediaItemAt(i).mediaId) ?: continue
                val song = shownSong[i]
                val want = if (song != null) Stations.songMetadata(station, song, exo.getMediaItemAt(i).mediaMetadata.artworkData)
                           else Stations.metadata(station)
                val have = exo.getMediaItemAt(i).mediaMetadata
                if (have.artist?.toString() != want.artist?.toString() ||
                    have.albumTitle?.toString() != want.albumTitle?.toString()) {
                    replaceMetadata(i, want)
                }
            }
            if (listChanged) session?.notifyChildrenChanged(ROOT_ID, Stations.all.size, null)
            main.postDelayed(this, 30_000)
        }
    }

    private fun onStreamTitle(raw: String?) {
        val index = exo.currentMediaItemIndex
        val station = Stations.byId(exo.currentMediaItem?.mediaId) ?: return
        val song = NowPlaying.parse(raw, station.title)
        if (song == shownSong[index]) return
        if (song == null) {
            showStation(index)
            return
        }
        shownSong[index] = song
        replaceMetadata(index, Stations.songMetadata(station, song))
        io.execute {
            val cover = NowPlaying.fetchCover(song) ?: return@execute
            main.post {
                // Only if that song is still the one on screen.
                if (shownSong[index] == song) {
                    replaceMetadata(index, Stations.songMetadata(station, song, cover))
                }
            }
        }
    }

    private fun showStation(index: Int) {
        shownSong.remove(index)
        val station = Stations.all.getOrNull(index) ?: return
        replaceMetadata(index, Stations.metadata(station))
    }

    /** Updates what's shown without interrupting playback (same stream URL). */
    private fun replaceMetadata(index: Int, md: MediaMetadata) {
        if (index !in 0 until exo.mediaItemCount) return
        val item = exo.getMediaItemAt(index)
        exo.replaceMediaItem(index, item.buildUpon().setMediaMetadata(md).build())
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? =
        session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        SleepTimer.onExpire = null
        main.removeCallbacks(scheduleTick)
        io.shutdownNow()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(rootItem(), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val children = if (parentId == ROOT_ID) ImmutableList.copyOf(Stations.mediaItems())
                           else ImmutableList.of()
            return Futures.immediateFuture(LibraryResult.ofItemList(children, params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val station = Stations.byId(mediaId)
            return Futures.immediateFuture(
                when {
                    station != null -> LibraryResult.ofItem(Stations.mediaItem(station), null)
                    mediaId == ROOT_ID -> LibraryResult.ofItem(rootItem(), null)
                    else -> LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
                }
            )
        }

        // Controllers such as Android Auto send only a media ID. Load every station
        // as one playlist, starting at the one picked, so next/previous switch station.
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            shownSong.clear()
            val picked = mediaItems.getOrNull(if (startIndex == C.INDEX_UNSET) 0 else startIndex)
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    Stations.mediaItems(), indexFor(picked), C.TIME_UNSET
                )
            )
        }

        // A tapped station has a media ID; a voice request ("play Suryan FM") has
        // only a search query. No match: the last station played.
        private fun indexFor(item: MediaItem?): Int {
            Stations.byId(item?.mediaId)?.let { return Stations.all.indexOf(it) }
            return Stations.indexForQuery(item?.requestMetadata?.searchQuery)
                ?: Stations.lastIndex(this@PlaybackService)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(
                mediaItems.map { Stations.mediaItem(Stations.all[indexFor(it)]) }.toMutableList()
            )

        // "Resume" from the Android 13+ media controls / car after a restart.
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    Stations.mediaItems(), Stations.lastIndex(this@PlaybackService), C.TIME_UNSET
                )
            )
    }
}
