package com.example.mirchiradio

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import java.time.Instant
import java.time.LocalDateTime

/** The recordings in Music/Tamil Radio, as the phone's media library lists them. */
object Recordings {
    class Item(
        val uri: Uri, val name: String, val mime: String, val bytes: Long, val durationMs: Long,
        val parts: Recording.NameParts,
    )

    private const val PREFS = "recordings"

    /** Keeps a recording's length: the media library doesn't always know it for AAC files. */
    fun remember(ctx: Context, uri: Uri, durationMs: Long) {
        val id = runCatching { android.content.ContentUris.parseId(uri) }.getOrNull()?.takeIf { it >= 0 } ?: return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(id.toString(), durationMs).apply()
    }

    /**
     * Newest first. Null if the app may not read the folder (Android 8-9 before storage
     * access is allowed). On Android 10 and later the app sees the recordings it made itself.
     */
    fun list(ctx: Context): List<Item>? {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val folder = "${Environment.DIRECTORY_MUSIC}/${Recorder.FOLDER}/"
        @Suppress("DEPRECATION")
        val data = MediaStore.Audio.Media.DATA
        val (where, args) = if (Build.VERSION.SDK_INT >= 29) "${MediaStore.Audio.Media.RELATIVE_PATH} = ?" to arrayOf(folder)
            else "$data LIKE ?" to arrayOf("%/$folder%")
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.SIZE, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_ADDED,
        )
        val titles = Stations.all.map { it.title }
        return try {
            ctx.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, where, args,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val uri = android.content.ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val name = c.getString(1) ?: continue
                        val parsed = Recording.parseName(name, titles)
                        val parts = if (parsed.time != null) parsed else Recording.NameParts(parsed.station, parsed.show,
                            LocalDateTime.ofInstant(Instant.ofEpochSecond(c.getLong(5)), Schedule.IST))
                        val duration = prefs.getLong(id.toString(), 0L).takeIf { it > 0 } ?: c.getLong(4)
                        add(Item(uri, name, c.getString(2) ?: "audio/*", c.getLong(3), duration, parts))
                    }
                }
            } ?: emptyList()
        } catch (e: SecurityException) {
            null
        }
    }

    /**
     * Deletes a recording. True if it's gone now; false if Android has to ask the
     * listener first (a recording made before the app was reinstalled), in which
     * case the answer comes to the activity's onActivityResult with [requestCode].
     */
    fun delete(activity: Activity, item: Item, requestCode: Int): Boolean {
        val resolver = activity.contentResolver
        return try {
            resolver.delete(item.uri, null, null)
            activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(android.content.ContentUris.parseId(item.uri).toString()).apply()
            true
        } catch (e: SecurityException) {
            val sender = when {
                Build.VERSION.SDK_INT >= 30 -> MediaStore.createDeleteRequest(resolver, listOf(item.uri)).intentSender
                Build.VERSION.SDK_INT == 29 && e is android.app.RecoverableSecurityException -> e.userAction.actionIntent.intentSender
                else -> throw e
            }
            activity.startIntentSenderForResult(sender, requestCode, null, 0, 0, 0)
            false
        }
    }
}

/**
 * The Recordings tab: past recordings, newest first, with the station's logo, the show,
 * when it was recorded, its length and size. Tap to play it in a music app; share or
 * delete it with the buttons on the right.
 */
class RecordingsView(
    context: Context,
    private val onOpen: (Recordings.Item) -> Unit,
    private val onShare: (Recordings.Item) -> Unit,
    private val onDelete: (Recordings.Item) -> Unit,
    private val onAllow: () -> Unit,
) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private val summary = Ui.text(context, 13f, Ui.FAINT, lines = 2)
    private val rows = LinearLayout(context).apply { orientation = VERTICAL }
    private val empty = Ui.text(context, 14f, Ui.DIM, lines = 4).apply {
        gravity = Gravity.CENTER
        setPadding((12 * dp).toInt(), (24 * dp).toInt(), (12 * dp).toInt(), (24 * dp).toInt())
    }

    init {
        orientation = VERTICAL
        addView(summary, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (10 * dp).toInt(); marginStart = (4 * dp).toInt()
        })
        addView(rows)
        addView(empty)
    }

    /** Shows [items]; null means the app isn't allowed to read the folder yet. */
    fun update(items: List<Recordings.Item>?) {
        rows.removeAllViews()
        empty.setOnClickListener(null)
        empty.isClickable = false
        when {
            items == null -> {
                summary.visibility = GONE
                empty.visibility = VISIBLE
                empty.text = "Recordings are saved in Music/${Recorder.FOLDER}.\nTap here to allow Tamil Radio to list them."
                empty.isClickable = true
                empty.setOnClickListener { onAllow() }
            }
            items.isEmpty() -> {
                summary.visibility = GONE
                empty.visibility = VISIBLE
                empty.text = "No recordings yet.\nTap the red record button next to Play to record the station you're on, up to 1 hour."
            }
            else -> {
                empty.visibility = GONE
                summary.visibility = VISIBLE
                val n = items.size
                summary.text = "$n recording${if (n == 1) "" else "s"} · ${Recording.size(items.sumOf { it.bytes })} · Music/${Recorder.FOLDER}"
                items.forEach { rows.addView(row(it), LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = (10 * dp).toInt() }) }
            }
        }
    }

    private fun row(item: Recordings.Item): View {
        val i = item.parts.station
        val station = Stations.all.getOrNull(i)
        val logo: View = if (station != null) ImageView(context).apply {
            setImageBitmap(Ui.logo(i))
            scaleType = ImageView.ScaleType.CENTER_CROP
            Ui.round(this, 12 * dp)
        } else Ui.icon(context, R.drawable.ic_recordings, Ui.DIM).apply {
            val p = (12 * dp).toInt()
            setPadding(p, p, p, p)
            background = Ui.card(dp, radius = 12f, strokeDp = 1f)
        }
        val title = Ui.text(context, 16f, Color.WHITE, bold = true).apply {
            text = item.parts.show ?: station?.title ?: item.name
        }
        val whenText = item.parts.time?.let { Recording.whenLabel(it, Schedule.now().toLocalDate()) }
        val sub = Ui.text(context, 13f, Ui.DIM, lines = 2).apply {
            // Each part stays on one line; a long line wraps at the " · " between them.
            text = listOfNotNull(station?.title.takeIf { item.parts.show != null }, whenText)
                .joinToString(" · ") { it.replace(' ', '\u00A0') }
        }
        val length = Ui.text(context, 13f, Ui.FAINT).apply {
            text = listOfNotNull(item.durationMs.takeIf { it > 0 }?.let(Recording::duration), Recording.size(item.bytes)).joinToString(" · ")
        }
        val texts = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(title); addView(sub); addView(length)
        }
        fun action(res: Int, label: String, onClick: () -> Unit) = Ui.icon(context, res, Ui.DIM).apply {
            val p = (10 * dp).toInt()
            setPadding(p, p, p, p)
            contentDescription = "$label ${title.text}"
            isClickable = true
            isFocusable = true
            background = with(android.util.TypedValue()) {
                context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, this, true)
                context.getDrawable(resourceId)
            }
            setOnClickListener { onClick() }
        }
        return LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), (12 * dp).toInt(), (4 * dp).toInt(), (12 * dp).toInt())
            background = Ui.card(dp)
            addView(logo, LayoutParams((52 * dp).toInt(), (52 * dp).toInt()))
            addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (14 * dp).toInt() })
            addView(action(R.drawable.ic_share, "Share") { onShare(item) }, LayoutParams((44 * dp).toInt(), (44 * dp).toInt()))
            addView(action(R.drawable.ic_delete, "Delete") { onDelete(item) }, LayoutParams((44 * dp).toInt(), (44 * dp).toInt()))
            contentDescription = "Play ${title.text}, ${sub.text}, ${length.text}"
            isClickable = true
            isFocusable = true
            setOnClickListener { onOpen(item) }
        }
    }
}
