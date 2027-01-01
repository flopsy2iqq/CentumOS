package org.centumos.calendar

import android.app.NotificationManager
import android.os.SystemClock
import android.provider.CalendarContract
import android.util.Log
import android.view.View
import android.widget.FrameLayout
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset

/** Works with the real calendar of Android. */
class StoreTest {
    private val tools = InstrumentationRegistry.getInstrumentation()
    private val context = tools.targetContext
    private val store = Store(context)
    private val zone = ZoneId.systemDefault()
    private val day = LocalDate.now().plusDays(40)
    private fun at(date: LocalDate, hour: Int) = date.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Before fun clean() {
        store.own()
        context.contentResolver.delete(CalendarContract.Events.CONTENT_URI, "1", null)
    }

    private fun new(title: String, rule: String = "", reminders: List<Int> = listOf(10)) =
        store.save(Draft(calendar = store.usual().id, title = title, place = "Here", begin = at(day, 10), end = at(day, 11), rule = rule, reminders = reminders))

    private fun titles(from: LocalDate = day, days: Long = 20) = store.events(from, from.plusDays(days)).map { it.first(zone).toEpochDay() - day.toEpochDay() to it.title }

    @Test fun oneEvent() {
        new("One")
        val found = store.events(day, day).single()
        assertEquals("One" to "Here", found.title to found.place)
        val draft = store.draft(found)!!
        assertEquals(listOf(10), draft.reminders)
        store.save(draft.copy(title = "Other", begin = at(day.plusDays(1), 12), end = at(day.plusDays(1), 14), reminders = listOf(0, 60)))
        assertEquals(listOf(1L to "Other"), titles())
        assertEquals(listOf(0, 60), store.draft(store.events(day.plusDays(1), day.plusDays(1)).single())!!.reminders)
        assertEquals(1, store.events(day, day.plusDays(9), "oth HERE").size)
        assertEquals(0, store.events(day, day.plusDays(9), "nobody").size)
        store.delete(draft, Store.Which.ALL)
        assertEquals(0, titles().size)
    }

    @Test fun wholeDays() {
        val begin = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        store.save(Draft(calendar = store.usual().id, title = "Trip", begin = begin, end = begin + 3 * 24 * 3600_000, allDay = true, reminders = emptyList()))
        val found = store.events(day.plusDays(1), day.plusDays(1)).single()
        assertEquals(day to day.plusDays(2), found.first(zone) to found.last(zone))
        assertEquals(0, store.events(day.minusDays(1), day.minusDays(1)).size)
        assertEquals(0, store.events(day.plusDays(3), day.plusDays(3)).size)
    }

    @Test fun oneOfMany() {
        new("Many", Often.DAY.rule)
        assertEquals((0L..5).map { it to "Many" }, titles(days = 5))
        fun nth(n: Long) = store.draft(store.events(day.plusDays(n), day.plusDays(n)).single { it.repeats })!!
        store.save(nth(2).let { it.copy(title = "Moved", begin = it.begin + 3600_000, end = it.end + 3600_000) }, only = true)
        store.delete(nth(3), Store.Which.ONE)
        assertEquals(listOf(0L to "Many", 1L to "Many", 2L to "Moved", 4L to "Many", 5L to "Many"), titles(days = 5))
        assertEquals(at(day.plusDays(2), 11), store.events(day.plusDays(2), day.plusDays(2)).single().begin)
        store.delete(nth(5), Store.Which.FOLLOWING)
        assertEquals(listOf(0L, 1L, 2L, 4L), titles(days = 15).map { it.first })
        store.delete(nth(0), Store.Which.ALL)
        assertEquals(emptyList<Any>(), titles(days = 15))
        assertEquals(0, context.contentResolver.query(CalendarContract.Events.CONTENT_URI, null, null, null, null)!!.use { it.count })
    }

    @Test fun allOfMany() {
        new("Many", Often.WEEK.rule)
        val second = store.draft(store.events(day.plusDays(7), day.plusDays(7)).single())!!
        // An hour later: every one of them, and the first one stays on its day.
        store.save(second.copy(title = "Late", begin = second.begin + 3600_000, end = second.end + 3600_000))
        assertEquals(listOf(0L to "Late", 7L to "Late", 14L to "Late"), titles(days = 15))
        assertTrue(store.events(day, day.plusDays(15)).all { it.begin.let { begin -> java.time.Instant.ofEpochMilli(begin).atZone(zone).toLocalTime() } == LocalTime.of(11, 0) })
    }

    @Test fun aReminderIsHeard() {
        val notes = context.getSystemService(NotificationManager::class.java)
        notes.cancelAll()
        val soon = (System.currentTimeMillis() / 60_000 + 11) * 60_000
        // Due at the next full minute.
        store.save(Draft(calendar = store.usual().id, title = "Soon", begin = soon, end = soon + 3600_000, reminders = listOf(10)))
        val end = SystemClock.elapsedRealtime() + 90_000
        while (notes.activeNotifications.none { it.notification.extras.getString("android.title") == "Soon" }) {
            assertTrue("no reminder", SystemClock.elapsedRealtime() < end)
            SystemClock.sleep(500)
        }
        Log.i("CentumCalendar", "The reminder came ${System.currentTimeMillis() - (soon - 600_000)} ms after its time")
    }

    @Test fun theWidgetIsDrawn() {
        new("On the widget")
        tools.runOnMainSync {
            val view: View = CalendarWidget.view(context).apply(context, FrameLayout(context))
            assertNotNull(view.findViewById(R.id.list))
        }
    }
}
