package com.example.mirchiradio

import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Song(val artist: String?, val title: String)

/** Song info from the stream, and cover art from Apple's public iTunes Search API. */
object NowPlaying {

    /**
     * Turns a stream title like "Anirudh - Hukum" into a Song. Returns null when the
     * stream sends nothing useful (empty, or just the station name / an ad marker).
     */
    fun parse(streamTitle: String?, stationTitle: String): Song? {
        val t = streamTitle?.trim { it.isWhitespace() || it in "-'\"" }.orEmpty()
        if (t.length < 2) return null
        if (t.equals(stationTitle, ignoreCase = true)) return null
        if (t.lowercase() in setOf("unknown", "advert", "advertisement", "ad", "live", "-")) return null
        val dash = t.indexOf(" - ")
        if (dash < 0) return Song(null, t)
        val artist = t.substring(0, dash).trim()
        val title = t.substring(dash + 3).trim()
        return when {
            title.isEmpty() -> Song(null, artist)
            artist.isEmpty() -> Song(null, title)
            else -> Song(artist, title)
        }
    }

    fun searchUrl(song: Song): String {
        val term = listOfNotNull(song.artist, song.title).joinToString(" ")
        return "https://itunes.apple.com/search?entity=song&limit=1&country=IN&term=" +
            URLEncoder.encode(term, "UTF-8")
    }

    /** Pulls the first result's artwork URL out of the JSON, at 600x600. */
    fun artworkUrlFrom(json: String): String? {
        val m = Regex("\"artworkUrl100\"\\s*:\\s*\"([^\"]+)\"").find(json) ?: return null
        return m.groupValues[1].replace("\\/", "/").replace("100x100bb", "600x600bb")
    }

    /** Blocking: call off the main thread. Returns cover image bytes, or null. */
    fun fetchCover(song: Song): ByteArray? = try {
        val json = get(searchUrl(song))?.toString(Charsets.UTF_8)
        val art = json?.let(::artworkUrlFrom)
        art?.let(::get)
    } catch (e: Exception) {
        null
    }

    private fun get(url: String): ByteArray? {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null
        } finally {
            c.disconnect()
        }
    }
}
