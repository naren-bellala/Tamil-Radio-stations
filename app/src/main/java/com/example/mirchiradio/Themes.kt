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

    /** The theme with [id], or Modern when there's none (missing or from a newer version). */
    fun byId(id: String?): Theme = all.firstOrNull { it.id == id } ?: MODERN

    fun saved(ctx: Context): Theme =
        byId(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(ctx: Context, theme: Theme) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, theme.id).apply()
    }
}
