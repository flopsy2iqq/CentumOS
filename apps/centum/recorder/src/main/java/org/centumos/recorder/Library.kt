package org.centumos.recorder

import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

data class Recording(val uri: Uri, val name: String, val type: String, val seconds: Int, val size: Long, val date: Long) {
    val format get() = Format.entries.find { name.endsWith("." + it.extension, ignoreCase = true) }
    val title get() = name.substringBeforeLast('.')
}

/** What the file itself cannot hold: the shape of the sound and the marks. Times are in milliseconds. */
data class Notes(val levels: ByteArray = ByteArray(0), val marks: List<Long> = emptyList())

/** Recordings lie in Recordings/Centum, where every app and a computer can find them. */
class Library(private val context: Context) {
    private val resolver = context.contentResolver
    private val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    private val folder = File(context.filesDir, "notes").apply { mkdirs() }

    fun create(format: Format): Uri {
        val name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss"))
        return create(format, name)
    }

    fun create(format: Format, name: String): Uri = resolver.insert(base, ContentValues().apply {
        put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.${format.extension}")
        put(MediaStore.MediaColumns.MIME_TYPE, format.type)
        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_RECORDINGS + "/Centum")
        put(MediaStore.MediaColumns.IS_PENDING, 1)
    }) ?: error("no place for the recording")

    fun open(uri: Uri, mode: String = "rw"): ParcelFileDescriptor = resolver.openFileDescriptor(uri, mode) ?: error("no access to $uri")

    fun publish(uri: Uri) {
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }

    fun rename(recording: Recording, title: String) {
        val clean = title.trim().replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_").take(80).trimStart('.')
        if (clean.isEmpty()) return
        val end = recording.name.substringAfterLast('.', "")
        resolver.update(recording.uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "$clean.$end") }, null, null)
    }

    /** Android keeps it for thirty days. */
    fun trash(uri: Uri, on: Boolean = true) {
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_TRASHED, if (on) 1 else 0) }, query(pending = false, trashed = true))
    }

    fun drop(uri: Uri) {
        resolver.delete(uri, null)
        file(uri).delete()
    }

    private fun query(pending: Boolean, trashed: Boolean) = Bundle().apply {
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.IS_PENDING} = ${if (pending) 1 else 0}")
        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(Environment.DIRECTORY_RECORDINGS + "/Centum/"))
        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${MediaStore.MediaColumns.DATE_ADDED} DESC")
        if (pending) putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        if (trashed) putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
    }

    fun all(): List<Recording> = list(pending = false)

    private fun list(pending: Boolean): List<Recording> = resolver.query(base, COLUMNS, query(pending, trashed = false), null)?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(
                Recording(
                    ContentUris.withAppendedId(base, cursor.getLong(0)), cursor.getString(1).orEmpty(), cursor.getString(2).orEmpty(),
                    (cursor.getLong(3) / 1000).toInt(), cursor.getLong(4), cursor.getLong(5) * 1000,
                ),
            )
        }
    }.orEmpty()

    fun find(uri: Uri): Recording? = all().find { it.uri == uri }

    /** A dead battery leaves a file without an end. WAV and FLAC can be heard anyway, AAC cannot. */
    fun rescue(now: Uri?): Int {
        var saved = 0
        for (lost in list(pending = true)) {
            if (lost.uri == now) continue
            val whole = runCatching {
                open(lost.uri).use { file ->
                    when (lost.format) {
                        Format.WAV -> Wav.repair(file.fileDescriptor)
                        Format.FLAC -> file.statSize > 1000
                        else -> false
                    }
                }
            }.getOrDefault(false)
            if (whole) {
                publish(lost.uri)
                saved++
            } else drop(lost.uri)
        }
        return saved
    }

    private fun file(uri: Uri) = File(folder, ContentUris.parseId(uri).toString() + ".json")

    fun save(uri: Uri, notes: Notes) {
        val json = JSONObject().put("marks", JSONArray(notes.marks)).put("levels", android.util.Base64.encodeToString(notes.levels, android.util.Base64.NO_WRAP))
        file(uri).writeText(json.toString())
    }

    fun notes(uri: Uri): Notes? = try {
        val json = JSONObject(file(uri).readText())
        val marks = json.getJSONArray("marks")
        Notes(android.util.Base64.decode(json.getString("levels"), 0), List(marks.length()) { marks.getLong(it) })
    } catch (_: java.io.IOException) {
        null
    } catch (_: JSONException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private companion object {
        val COLUMNS = arrayOf(
            MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.DURATION, MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.DATE_ADDED,
        )
    }
}
