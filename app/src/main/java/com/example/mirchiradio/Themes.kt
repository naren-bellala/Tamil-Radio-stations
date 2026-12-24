package com.example.mirchiradio

import android.content.Context

/** A way the app can look. [id] is what's saved; [label] is what Settings shows. */
data class Theme(val id: String, val label: String)

/**
 * Every theme the app offers, in the order Settings lists them. To add a theme, add an
 * entry here and teach MainActivity.setTheme how to show it.
 */
object Themes {
    private const val PREFS = "radio"
    private const val KEY = "look"

    val MODERN = Theme("modern", "Modern")
    val RADIO = Theme("radio", "Radio")
    val all = listOf(MODERN, RADIO)

    /** What a new install opens in. */
    val DEFAULT = RADIO

    /**
     * The theme to open with: the one saved as [id], or else the default. Phones that had the app before it
     * saved a theme ([updated]) keep the Modern look they know.
     */
    fun toOpen(id: String?, updated: Boolean): Theme =
        all.firstOrNull { it.id == id } ?: if (id == null && updated) MODERN else DEFAULT

    fun saved(ctx: Context): Theme {
        val app = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return toOpen(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null), app.lastUpdateTime > app.firstInstallTime)
    }

    fun save(ctx: Context, theme: Theme) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.id).apply()
    }
}
