package com.example.mirchiradio

import java.net.HttpURLConnection
import java.net.URL

/**
 * Sharing and update checks against the app's GitHub releases.
 * The update check only works while the repository is public: GitHub doesn't
 * answer anonymous requests for a private repo's releases, and the app carries
 * no login. When it can't tell, it says nothing.
 */
object Updates {
    const val REPO = "naren-bellala/Tamil-Radio-stations"
    const val LATEST_PAGE = "https://github.com/$REPO/releases/latest"
    private const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"

    /** Short link to [LATEST_PAGE] (is.gd; permanent, always the newest release). */
    const val SHORT_LINK = "https://is.gd/TamilRadio"

    /** The Google Play app; its updates and share link are Play's. */
    const val FROM_PLAY = BuildConfig.FLAVOR == "play"
    const val PLAY_PAGE = "https://play.google.com/store/apps/details?id=com.chennaivanoli.radio"
    const val PRIVACY_PAGE = "https://naren-bellala.github.io/Tamil-Radio-stations/privacy.html"

    fun shareText(play: Boolean = FROM_PLAY): String =
        if (play) "Vaanoli: Chennai's Tamil FM stations on your phone and in Android Auto. Get it on Google Play: $PLAY_PAGE"
        else "Tamil Radio: Chennai FM stations (Mirchi, Suryan, Radio City, Big FM, Hello FM) " +
            "on your phone and in Android Auto. Download the latest version: $SHORT_LINK"

    data class Release(val version: String, val pageUrl: String)

    /** "v1.10" / "1.10" -> [1, 10]; null if it isn't a version number. */
    fun parseVersion(v: String?): List<Int>? {
        val parts = v?.trim()?.removePrefix("v")?.removePrefix("V")?.split('.') ?: return null
        if (parts.isEmpty()) return null
        return parts.map { it.toIntOrNull() ?: return null }
    }

    /** True if [latest] is a higher version than [installed] (1.10 > 1.9, 2.0 > 1.9). */
    fun isNewer(latest: String?, installed: String?): Boolean {
        val a = parseVersion(latest) ?: return false
        val b = parseVersion(installed) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The release in GitHub's "latest release" JSON, or null. */
    fun parseRelease(json: String): Release? {
        fun field(name: String) =
            Regex("\"$name\"\\s*:\\s*\"([^\"]+)\"").find(json)?.groupValues?.get(1)
        val tag = field("tag_name") ?: return null
        val page = field("html_url")?.takeIf { it.startsWith("https://github.com/") } ?: LATEST_PAGE
        return Release(tag.removePrefix("v").removePrefix("V"), page)
    }

    /** Blocking (call off the main thread): the latest release if newer than [installed]. */
    fun checkForUpdate(installed: String): Release? = try {
        val c = URL(LATEST_API).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            if (c.responseCode != 200) null
            else parseRelease(c.inputStream.bufferedReader().use { it.readText() })
                ?.takeIf { isNewer(it.version, installed) }
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        null
    }
}
