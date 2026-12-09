package com.example.mirchiradio

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

data class Station(
    val id: String,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val logo: Int, // drawable resource
)

/** The stations the app offers. Add a line here to add a station. */
object Stations {
    val all = listOf(
        Station("radio-mirchi", "Radio Mirchi 98.3", "Chennai · Live",
            "http://radios.crabdance.com:8002/1", R.drawable.logo_mirchi),
        Station("suryan-fm", "Suryan 93.5 FM", "Chennai · Live",
            "http://radios.crabdance.com:8002/2", R.drawable.logo_suryan),
        Station("radio-city", "Radio City 91.1", "Chennai · Live",
            "http://radios.crabdance.com:8002/5", R.drawable.logo_radiocity),
        Station("big-fm", "Big FM 92.7", "Chennai · Live",
            "http://radios.crabdance.com:8002/4", R.drawable.logo_bigfm),
        Station("hello-fm", "Hello FM 106.4", "Chennai · Live",
            "http://radios.crabdance.com:8002/3", R.drawable.logo_hellofm),
    )

    private lateinit var appContext: Context
    private val logoBytes = mutableMapOf<Int, ByteArray>()

    fun init(ctx: Context) {
        appContext = ctx.applicationContext
    }

    fun byId(id: String?): Station? = all.firstOrNull { it.id == id }

    private val GENERIC = setOf("radio", "fm", "live", "chennai", "tamil", "play", "station")
    private fun words(text: String) = text.lowercase()
        .split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in GENERIC && !it.all(Char::isDigit) }

    /** Matches a spoken request like "Suryan FM" or "play radio city" to a station. */
    fun indexForQuery(query: String?): Int? {
        val q = words(query.orEmpty()).toSet()
        if (q.isEmpty()) return null
        val scores = all.map { s -> words(s.title).count { it in q } }
        val best = scores.max()
        return if (best == 0) null else scores.indexOf(best)
    }

    fun indexOf(id: String?): Int = all.indexOfFirst { it.id == id }.coerceAtLeast(0)

    /** The station logo as image bytes (shown in Android Auto, notification, lock screen). */
    fun logo(s: Station): ByteArray = logoBytes.getOrPut(s.logo) {
        appContext.resources.openRawResource(s.logo).use { it.readBytes() }
    }

    /** What to show under the station name: the show on air, else "Chennai · Live". */
    fun subtitleNow(s: Station): String = Schedule.current(s.id)?.label() ?: s.subtitle

    /** The station on its own: name, current show (or "Chennai · Live"), logo. */
    fun metadata(s: Station): MediaMetadata = MediaMetadata.Builder()
        .setTitle(s.title)
        .setArtist(subtitleNow(s))
        .setStation(s.title)
        .setArtworkData(logo(s), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        .setIsPlayable(true)
        .setIsBrowsable(false)
        .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
        .build()

    /** A song playing on the station; artwork is the cover if found, else the logo. */
    fun songMetadata(s: Station, song: Song, cover: ByteArray? = null): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist ?: s.title)
            .setAlbumTitle(Schedule.current(s.id)?.name ?: s.title)
            .setStation(s.title)
            .setArtworkData(cover ?: logo(s), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .build()

    fun mediaItem(s: Station, metadata: MediaMetadata = metadata(s)): MediaItem =
        MediaItem.Builder()
            .setMediaId(s.id)
            .setUri(s.streamUrl)
            .setMediaMetadata(metadata)
            .build()

    fun mediaItems(): List<MediaItem> = all.map { mediaItem(it) }

    // Remembers the last station so "resume" in the car picks the same one.
    private const val PREFS = "radio"
    private const val KEY_LAST = "last_station"

    fun lastIndex(ctx: Context): Int =
        indexOf(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LAST, null))

    fun saveLast(ctx: Context, id: String) =
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_LAST, id).apply()
}
