package org.centumos.notes

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.io.File
import java.util.UUID

enum class Repeat(val title: Int) { NEVER(R.string.once), DAY(R.string.every_day), WEEK(R.string.every_week), MONTH(R.string.every_month) }

data class Note(
    val id: String = UUID.randomUUID().toString(),
    val text: String = "",
    val pinned: Boolean = false,
    val locked: Boolean = false,
    val created: Long = System.currentTimeMillis(),
    val changed: Long = created,
    /** When it went into the trash, or 0. */
    val trashed: Long = 0,
    /** When to remind, or 0. */
    val remind: Long = 0,
    val repeat: Repeat = Repeat.NEVER,
    /** Names of pictures, drawings and voices in the folder of the note, in their order. */
    val files: List<String> = emptyList(),
) {
    val empty get() = text.isBlank() && files.isEmpty()
}

/** All notes in one database, and their files in one folder for every note. */
class Store private constructor(private val context: Context) : SQLiteOpenHelper(context, "notes", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE notes (id TEXT PRIMARY KEY, text TEXT NOT NULL, pinned INTEGER NOT NULL, locked INTEGER NOT NULL, created INTEGER NOT NULL,
            changed INTEGER NOT NULL, trashed INTEGER NOT NULL, remind INTEGER NOT NULL, repeat INTEGER NOT NULL, files TEXT NOT NULL)""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) = Unit

    fun folder(id: String) = File(context.filesDir, "notes/${UUID.fromString(id)}").apply { mkdirs() }

    fun file(note: Note, name: String) = File(folder(note.id), File(name).name)

    private fun read(cursor: Cursor) = Note(
        cursor.getString(0), cursor.getString(1), cursor.getInt(2) != 0, cursor.getInt(3) != 0, cursor.getLong(4), cursor.getLong(5), cursor.getLong(6),
        cursor.getLong(7), Repeat.entries.getOrElse(cursor.getInt(8)) { Repeat.NEVER }, cursor.getString(9).split('\n').filter { it.isNotEmpty() },
    )

    private fun list(where: String, vararg arguments: String): List<Note> =
        readableDatabase.rawQuery("SELECT id, text, pinned, locked, created, changed, trashed, remind, repeat, files FROM notes WHERE $where", arguments).use { cursor ->
            buildList { while (cursor.moveToNext()) add(read(cursor)) }
        }

    fun all() = list("trashed = 0 ORDER BY pinned DESC, changed DESC")
    fun trash() = list("trashed > 0 ORDER BY trashed DESC")
    fun reminders() = list("trashed = 0 AND remind > 0")
    fun get(id: String) = list("id = ?", id).firstOrNull()

    fun put(note: Note) {
        writableDatabase.insertWithOnConflict("notes", null, ContentValues().apply {
            put("id", note.id)
            put("text", note.text)
            put("pinned", note.pinned)
            put("locked", note.locked)
            put("created", note.created)
            put("changed", note.changed)
            put("trashed", note.trashed)
            put("remind", note.remind)
            put("repeat", note.repeat.ordinal)
            put("files", note.files.joinToString("\n"))
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    /** For good. */
    fun drop(note: Note) {
        writableDatabase.delete("notes", "id = ?", arrayOf(note.id))
        folder(note.id).deleteRecursively()
    }

    /** What lies in the trash for more than thirty days goes away. */
    fun sweep(now: Long = System.currentTimeMillis()) = list("trashed > 0 AND trashed < ?", (now - 30L * 24 * 3600 * 1000).toString()).forEach(::drop)

    companion object {
        private var one: Store? = null
        fun of(context: Context): Store = synchronized(this) { one ?: Store(context.applicationContext).also { one = it } }
    }
}
