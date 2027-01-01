package org.centumos.notes

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class StoreTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = Store.of(context)
    private val mine = ArrayList<Note>()

    private fun put(note: Note) = note.also { store.put(it); mine += it }

    @After fun clean() = mine.forEach(store::drop)

    @Test fun anArchiveBringsEverythingBack() {
        val note = put(Note(text = "Дача\n☐ рассада\n☑ забор", pinned = true, files = listOf("photo-1.png")))
        store.file(note, "photo-1.png").writeBytes(byteArrayOf(1, 2, 3))
        // Two notes with one title must not overwrite each other.
        val second = put(Note(text = "Дача\nвторая"))
        val bytes = ByteArrayOutputStream().also { Archive(store).write(it) }.toByteArray()
        store.drop(note)
        store.drop(second)
        assertNull(store.get(note.id))
        assertEquals(2, Archive(store).read(ByteArrayInputStream(bytes)))
        assertEquals(note, store.get(note.id))
        assertEquals(second, store.get(second.id))
        assertEquals(listOf<Byte>(1, 2, 3), store.file(note, "photo-1.png").readBytes().toList())
        // What is here already stays.
        assertEquals(0, Archive(store).read(ByteArrayInputStream(bytes)))
    }

    @Test fun theTrashEmptiesItselfAfterThirtyDays() {
        val now = System.currentTimeMillis()
        val old = put(Note(text = "old", trashed = now - 31L * 24 * 3600_000))
        val young = put(Note(text = "young", trashed = now - 29L * 24 * 3600_000))
        val live = put(Note(text = "live", created = 5, changed = 5))
        store.sweep(now)
        assertNull(store.get(old.id))
        assertEquals(young, store.get(young.id))
        assertEquals(live, store.get(live.id))
        assertFalse(store.all().any { it.id == young.id })
    }

    @Test fun aRepeatingReminderMovesOn() {
        val now = System.currentTimeMillis()
        val note = put(Note(text = "pills", remind = now - 1000, repeat = Repeat.DAY))
        ReminderReceiver().onReceive(context, android.content.Intent(Reminders.RING).setData(android.net.Uri.fromParts("note", note.id, null)))
        assertTrue(store.get(note.id)!!.remind in now + 22 * 3600_000..now + 26 * 3600_000)
        context.getSystemService(android.app.NotificationManager::class.java).cancelAll()
    }
}
