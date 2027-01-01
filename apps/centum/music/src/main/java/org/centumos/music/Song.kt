package org.centumos.music

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import org.json.JSONArray
import org.json.JSONException

data class Song(
    val id: Long, val title: String, val artist: String, val album: String, val albumId: Long, val folder: String, val track: Int, val year: Int,
    /** In milliseconds. */
    val length: Long, val added: Long, val name: String,
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
}

/** A list of songs with a name: an album, an artist, a folder, a playlist. */
data class Group(val key: String, val title: String, val note: String, val songs: List<Song>)

class Library(private val context: Context) {
    val settings = context.getSharedPreferences("music", Context.MODE_PRIVATE)!!

    fun songs(): List<Song> {
        val short = settings.getInt("short", 30) * 1000L
        val hidden = hidden()
        val columns = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.YEAR, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
        )
        val where = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= $short"
        return context.contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, columns, where, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val folder = c.getString(5).orEmpty().trim('/')
                    if (hidden.any { folder == it || folder.startsWith("$it/") }) continue
                    val artist = c.getString(2).orEmpty().takeUnless { it == MediaStore.UNKNOWN_STRING } ?: context.getString(R.string.unknown)
                    val name = c.getString(10).orEmpty()
                    add(Song(c.getLong(0), c.getString(1) ?: name, artist, c.getString(3).orEmpty(), c.getLong(4), folder, c.getInt(6) % 1000 + c.getInt(6) / 1000 * 1000, c.getInt(7), c.getLong(8), c.getLong(9), name))
                }
            }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        }.orEmpty()
    }

    fun cover(song: Song, size: Int): Bitmap? = context.contentResolver.loadThumbnail(song.uri, Size(size, size), null)

    fun hidden(): Set<String> = settings.getStringSet("hidden", emptySet())!!

    fun hide(folder: String, on: Boolean) = settings.edit().putStringSet("hidden", if (on) hidden() + folder else hidden() - folder).apply()

    // Playlists

    fun lists(): List<Pair<String, List<Long>>> = settings.all.keys.filter { it.startsWith("list.") }.sortedWith(String.CASE_INSENSITIVE_ORDER).map { it.removePrefix("list.") to ids(it) }

    private fun ids(key: String): List<Long> = try {
        val array = JSONArray(settings.getString(key, "[]"))
        List(array.length()) { array.getLong(it) }
    } catch (_: JSONException) {
        emptyList()
    }

    fun list(name: String) = ids("list.$name")
    fun saveList(name: String, songs: List<Long>) = settings.edit().putString("list.$name", JSONArray(songs).toString()).apply()
    fun dropList(name: String) = settings.edit().remove("list.$name").apply()

    val loved get() = ids("loved").toSet()
    fun love(song: Song, on: Boolean) = settings.edit().putString("loved", JSONArray((loved - song.id) + if (on) listOf(song.id) else emptyList()).toString()).apply()

    companion object {
        fun albums(songs: List<Song>) = songs.groupBy { it.albumId }.map { (id, all) ->
            Group("album:$id", all[0].album, all.map { it.artist }.distinct().let { if (it.size > 2) "${it[0]}…" else it.joinToString(", ") }, all.sortedWith(compareBy({ it.track }, { it.name })))
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

        fun artists(songs: List<Song>) = songs.groupBy { it.artist }.map { (name, all) ->
            Group("artist:$name", name, all.size.toString(), all.sortedWith(compareBy({ it.year }, { it.album }, { it.track })))
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })

        fun folders(songs: List<Song>) = songs.groupBy { it.folder }.map { (path, all) ->
            Group("folder:$path", path.substringAfterLast('/').ifEmpty { "/" }, path, all.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }))
        }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.note })
    }
}
