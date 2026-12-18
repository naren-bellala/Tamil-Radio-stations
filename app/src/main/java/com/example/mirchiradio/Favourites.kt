package com.example.mirchiradio

import android.content.Context

/** Stations the listener starred (the ☆ on a row, or the ♡ in the player). Kept on the phone. */
object Favourites {
    private const val PREFS = "radio"
    private const val KEY = "favourites"

    private var ids = setOf<String>()
    private lateinit var appContext: Context
    private val listeners = mutableSetOf<() -> Unit>()

    fun init(ctx: Context) {
        if (::appContext.isInitialized) return
        appContext = ctx.applicationContext
        ids = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY, emptySet())!!.toSet()
    }

    operator fun contains(id: String) = id in ids
    val isEmpty get() = ids.isEmpty()

    /** Adds or removes [id]; returns true if it's now a favourite. */
    fun toggle(id: String): Boolean {
        ids = if (id in ids) ids - id else ids + id
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY, ids).apply()
        listeners.toList().forEach { it() }
        return id in ids
    }

    fun addListener(l: () -> Unit) { listeners += l }
    fun removeListener(l: () -> Unit) { listeners -= l }
}
