package org.centumos.gallery

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class Item(
    val id: Long, val film: Boolean, val name: String, val album: Long, val albumName: String, val folder: String,
    /** When it was taken, in milliseconds. */
    val date: Long,
    val width: Int, val height: Int, val size: Long, val length: Long, val loved: Boolean, val type: String,
    /** A picture that another app shows here. It is not in the library, so it can only be looked at. */
    val other: Uri? = null,
) {
    val uri: Uri get() = other ?: ContentUris.withAppendedId(if (film) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
}

data class Album(val id: Long, val name: String, val folder: String, val items: List<Item>)

class Library(private val context: Context) {
    val settings = context.getSharedPreferences("gallery", Context.MODE_PRIVATE)!!

    fun items(trash: Boolean = false): List<Item> {
        val columns = arrayOf(
            MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.MEDIA_TYPE, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.BUCKET_ID,
            MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME, MediaStore.Files.FileColumns.RELATIVE_PATH, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.WIDTH, MediaStore.Files.FileColumns.HEIGHT, MediaStore.Files.FileColumns.SIZE, MediaStore.Files.FileColumns.DURATION, MediaStore.MediaColumns.IS_FAVORITE,
            MediaStore.Files.FileColumns.MIME_TYPE,
        )
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Files.FileColumns.MEDIA_TYPE} IN (${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, ${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})")
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, if (trash) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE)
        }
        return context.contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, query, null)?.use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Item(
                        c.getLong(0), c.getInt(1) == MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO, c.getString(2).orEmpty(), c.getLong(3), c.getString(4) ?: "/", c.getString(5).orEmpty(),
                        c.getLong(6).takeIf { it > 0 } ?: (c.getLong(7) * 1000), c.getInt(8), c.getInt(9), c.getLong(10), c.getLong(11), c.getInt(12) != 0, c.getString(13).orEmpty(),
                    ),
                )
            }.sortedByDescending { it.date }
        }.orEmpty()
    }

    fun small(item: Item, size: Int): Bitmap = context.contentResolver.loadThumbnail(item.uri, Size(size, size), null)

    fun hidden(): Set<String> = settings.getStringSet("hidden", emptySet())!!
    fun hide(folder: String, on: Boolean) = settings.edit().putStringSet("hidden", if (on) hidden() + folder else hidden() - folder).apply()

    companion object {
        /** The camera first, then the albums with the newest pictures. */
        fun albums(items: List<Item>): List<Album> = items.groupBy { it.album }.map { (id, all) -> Album(id, all[0].albumName, all[0].folder, all) }
            .sortedWith(compareBy({ it.folder != "DCIM/Camera/" }, { -it.items[0].date }))
    }
}

/** The lines of a list: a day, or a few pictures side by side. */
sealed interface Line {
    data class Day(val date: LocalDate, val count: Int) : Line
    data class Title(val title: String, val note: String, val items: List<Item>) : Line
    data class Row(val items: List<Item>, val date: LocalDate) : Line
}

object Days {
    fun lines(items: List<Item>, columns: Int, zone: ZoneId = ZoneId.systemDefault()): List<Line> = buildList {
        for ((date, all) in items.groupBy { Instant.ofEpochMilli(it.date).atZone(zone).toLocalDate() }) {
            add(Line.Day(date, all.size))
            all.chunked(columns).forEach { add(Line.Row(it, date)) }
        }
    }

    /** Without days, for albums and results. */
    fun plain(items: List<Item>, columns: Int, zone: ZoneId = ZoneId.systemDefault()): List<Line> =
        items.chunked(columns).map { Line.Row(it, Instant.ofEpochMilli(it[0].date).atZone(zone).toLocalDate()) }
}
