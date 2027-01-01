package org.centumos.notes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class MarksTest {
    private fun String.with(change: Marks.Change?) = replaceRange(change!!.from, change.to, change.with)

    @Test fun theButtonMakesTasksAndTakesThemAway() {
        val text = "Shop\nmilk\nbread"
        val tasks = text.with(Marks.press(text, 5, text.length, Marks.OPEN))
        assertEquals("Shop\n☐ milk\n☐ bread", tasks)
        assertEquals(text, tasks.with(Marks.press(tasks, 5, tasks.length, Marks.OPEN)))
        assertEquals("Shop\n• milk\n• bread", tasks.with(Marks.press(tasks, 5, tasks.length, Marks.DOT)))
        assertEquals("☐ ", "".with(Marks.press("", 0, 0, Marks.OPEN)))
    }

    @Test fun aListGoesOnAndEnds() {
        val text = "☑ milk\n"
        assertEquals("☑ milk\n☐ ", text.with(Marks.next(text, text.length)))
        val empty = "• milk\n• \n"
        assertEquals("• milk\n", empty.with(Marks.next(empty, empty.length)))
        assertNull(Marks.next("milk\n", 5))
    }

    @Test fun ticksAndTypedSigns() {
        assertEquals("☑ milk", "☐ milk".with(Marks.tick("☐ milk", 0)))
        assertEquals("☐ milk", "☑ milk".with(Marks.tick("☑ milk", 0)))
        assertNull(Marks.tick("milk", 0))
        assertEquals("a\n• ", "a\n- ".with(Marks.typed("a\n- ", 4)))
        assertEquals("☐ ", "[] ".with(Marks.typed("[] ", 3)))
        assertNull(Marks.typed("a - ", 4))
    }

    @Test fun whatTheListShows() {
        val text = "\n☐ Shop\n☑ milk\n☐ bread\n\nsoon"
        assertEquals("Shop", Marks.title(text))
        assertEquals("bread  soon", Marks.preview(text))
        assertEquals(1 to 3, Marks.tasks(text))
        assertEquals("", Marks.title("  \n"))
    }

    @Test fun tagsAreWordsAndNotAddresses() {
        assertEquals(listOf("дом", "work_2"), Marks.tags("купить #Дом, #work_2 и #дом"))
        assertEquals(emptyList<String>(), Marks.tags("https://a.b/c#part a#b # no #1"))
    }

    @Test fun sortingKeepsListsApart() {
        assertEquals("Shop\n☐ b\n☑ a\ntext\n☐ d\n☑ c", Marks.sorted("Shop\n☑ a\n☐ b\ntext\n☑ c\n☐ d"))
        assertEquals("Shop\n☐ b", Marks.cleared("Shop\n☑ a\n☐ b"))
    }

    @Test fun markdownThereAndBack() {
        val text = "Shop\n☐ milk\n☑ bread\n• point\n\nplain # text"
        val markdown = Marks.toMarkdown(text)
        assertEquals("# Shop\n- [ ] milk\n- [x] bread\n- point\n\nplain # text", markdown)
        assertEquals(text, Marks.fromMarkdown(markdown))
        assertEquals("a\n☐ b", Marks.fromMarkdown("a\r\n* [ ] b"))
    }

    @Test fun archivesKeepWhatMarkdownCannotSay() {
        val note = Note(text = "Shop\n☐ milk", pinned = true, locked = true, created = 1000, changed = 2000, files = listOf("photo-1.jpg"))
        val text = Archive.head(note) + Marks.toMarkdown(note.text) + "\n![photo-1.jpg](<Shop/photo-1.jpg>)"
        assertEquals(note, Archive.note(text, 5000))
        val foreign = Archive.note("# Hello\n\nworld", 5000)
        assertEquals("Hello\n\nworld", foreign.text)
        assertEquals(5000, foreign.changed)
        // An id from outside becomes the name of a folder, so it must be one.
        assertFalse(Archive.note("---\nid: ../../databases\n---\nx", 0).id.contains('.'))
    }

    @Test fun searchNeedsEveryWord() {
        assertTrue(Marks.matches("Купить молоко домой", "МОЛОКО куп"))
        assertFalse(Marks.matches("Купить молоко домой", "молоко хлеб"))
        assertTrue(Marks.matches("x", " "))
    }

    @Test fun repeatingRemindersKeepTheirHour() {
        val zone = ZoneId.of("Europe/Berlin")
        fun time(text: String) = ZonedDateTime.parse(text + "[Europe/Berlin]").toInstant().toEpochMilli()
        // The clocks change in this night, and nine o'clock stays nine o'clock.
        assertEquals(time("2027-03-28T09:00:00+02:00"), Reminders.next(time("2027-03-27T09:00:00+01:00"), Repeat.DAY, time("2027-03-27T09:00:01+01:00"), zone))
        // The 31st comes back after a short month.
        assertEquals(time("2027-02-28T09:00:00+01:00"), Reminders.next(time("2027-01-31T09:00:00+01:00"), Repeat.MONTH, time("2027-02-01T00:00:00+01:00"), zone))
        assertEquals(0, Reminders.next(1, Repeat.NEVER, 2, zone))
    }
}
