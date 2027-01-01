package org.centumos.calendar

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import android.provider.CalendarContract.Reminders
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import java.util.UUID

data class Book(val id: Long, val name: String, val account: String, val color: Int, val visible: Boolean, val writable: Boolean, val local: Boolean)

/** Everything that the page of an event shows and changes. */
data class Draft(
    val id: Long = 0, val calendar: Long = 0, val title: String = "", val place: String = "", val note: String = "", val begin: Long, val end: Long, val allDay: Boolean = false,
    val rule: String = "", /** Minutes before the start. */ val reminders: List<Int> = listOf(10), val busy: Boolean = true,
    /** The appearance that was opened, for an event that repeats. */
    val at: Long = 0, val color: Int = 0,
)

/** The calendars of this phone: those of Google and of other accounts, and an own one that stays here. */
class Store(private val context: Context) {
    private val resolver = context.contentResolver
    val settings = context.getSharedPreferences("calendar", Context.MODE_PRIVATE)!!

    fun allowed() = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR).all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun books(): List<Book> = resolver.query(
        Calendars.CONTENT_URI, arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.CALENDAR_COLOR, Calendars.VISIBLE, Calendars.CALENDAR_ACCESS_LEVEL, Calendars.ACCOUNT_TYPE, Calendars.IS_PRIMARY),
        null, null, "${Calendars.ACCOUNT_NAME}, ${Calendars.IS_PRIMARY} DESC, ${Calendars.CALENDAR_DISPLAY_NAME}",
    )?.use { c ->
        buildList {
            while (c.moveToNext()) add(Book(c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getInt(3) or -0x1000000, c.getInt(4) != 0, c.getInt(5) >= Calendars.CAL_ACCESS_CONTRIBUTOR, c.getString(6) == CalendarContract.ACCOUNT_TYPE_LOCAL))
        }
    }.orEmpty()

    /** Where a new event goes: the last choice, or the first calendar that can be written. */
    fun usual(): Book {
        val books = books().filter { it.writable }
        return books.find { it.id == settings.getLong("usual", 0) } ?: books.firstOrNull { !it.local } ?: books.firstOrNull() ?: own()
    }

    private fun Uri.asSync(account: String = LOCAL) = buildUpon().appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true").appendQueryParameter(Calendars.ACCOUNT_NAME, account).appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build()

    /** A calendar without an account. Its events never leave the phone. */
    fun own(): Book {
        books().find { it.local && it.writable }?.let { return it }
        resolver.insert(Calendars.CONTENT_URI.asSync(), ContentValues().apply {
            put(Calendars.ACCOUNT_NAME, LOCAL)
            put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
            put(Calendars.NAME, LOCAL)
            put(Calendars.CALENDAR_DISPLAY_NAME, context.getString(R.string.own_calendar))
            put(Calendars.CALENDAR_COLOR, 0xFF7C8796.toInt())
            put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER)
            put(Calendars.OWNER_ACCOUNT, LOCAL)
            put(Calendars.VISIBLE, 1)
            put(Calendars.SYNC_EVENTS, 1)
            put(Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
        })
        return books().first { it.local && it.writable }
    }

    fun show(book: Book, on: Boolean) = resolver.update(ContentUris.withAppendedId(Calendars.CONTENT_URI, book.id), ContentValues().apply { put(Calendars.VISIBLE, if (on) 1 else 0) }, null, null)

    /** All appearances between two days, the last one included. */
    fun events(from: LocalDate, to: LocalDate, words: String = ""): List<Event> {
        val zone = ZoneId.systemDefault()
        // Whole days are counted in UTC, so a day more on both sides, and then a careful look.
        val uri = Instances.CONTENT_URI.buildUpon().let {
            ContentUris.appendId(it, from.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            ContentUris.appendId(it, to.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli())
            it.build()
        }
        val columns = arrayOf(
            Instances.EVENT_ID, Instances.BEGIN, Instances.END, Instances.TITLE, Instances.EVENT_LOCATION, Instances.DISPLAY_COLOR, Instances.ALL_DAY, Instances.CALENDAR_ID, Instances.RRULE, Instances.SELF_ATTENDEE_STATUS,
            Instances.CALENDAR_ACCESS_LEVEL, Instances.ORIGINAL_ID, Instances.DESCRIPTION,
        )
        val parts = words.split(' ').filter { it.isNotBlank() }
        return resolver.query(uri, columns, "${Calendars.VISIBLE} = 1 AND (${Instances.STATUS} IS NULL OR ${Instances.STATUS} != ${Events.STATUS_CANCELED})", null, "${Instances.BEGIN}, ${Instances.TITLE}")?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val title = c.getString(3).orEmpty()
                    if (parts.any { part -> listOf(title, c.getString(4), c.getString(12)).none { it?.contains(part, true) == true } }) continue
                    add(
                        Event(
                            c.getLong(0), c.getLong(1), c.getLong(2), title.ifEmpty { context.getString(R.string.no_title) }, c.getString(4).orEmpty(), c.getInt(5) or -0x1000000, c.getInt(6) != 0, c.getLong(7),
                            !c.getString(8).isNullOrEmpty(), c.getInt(9) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED, c.getInt(10) >= Calendars.CAL_ACCESS_CONTRIBUTOR,
                        ),
                    )
                }
            }.filter { it.last(zone) >= from && it.first(zone) <= to }
        }.orEmpty()
    }

    fun draft(event: Event): Draft? {
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, event.id)
        val reminders = resolver.query(Reminders.CONTENT_URI, arrayOf(Reminders.MINUTES, Reminders.METHOD), "${Reminders.EVENT_ID} = ?", arrayOf(event.id.toString()), Reminders.MINUTES)?.use { c ->
            buildList { while (c.moveToNext()) if (c.getInt(1) != Reminders.METHOD_EMAIL) add(c.getInt(0)) }
        }.orEmpty().distinct()
        return resolver.query(uri, arrayOf(Events.CALENDAR_ID, Events.TITLE, Events.EVENT_LOCATION, Events.DESCRIPTION, Events.ALL_DAY, Events.RRULE, Events.AVAILABILITY, Events.DISPLAY_COLOR), null, null, null)?.use { c ->
            if (!c.moveToFirst()) null else Draft(
                event.id, c.getLong(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty(), event.begin, event.end, c.getInt(4) != 0, c.getString(5).orEmpty(), reminders,
                c.getInt(6) != Events.AVAILABILITY_FREE, event.begin, c.getInt(7) or -0x1000000,
            )
        }
    }

    private fun values(draft: Draft, begin: Long, end: Long) = ContentValues().apply {
        put(Events.TITLE, draft.title)
        put(Events.EVENT_LOCATION, draft.place)
        put(Events.DESCRIPTION, draft.note)
        put(Events.DTSTART, begin)
        put(Events.ALL_DAY, if (draft.allDay) 1 else 0)
        put(Events.EVENT_TIMEZONE, if (draft.allDay) "UTC" else TimeZone.getDefault().id)
        put(Events.AVAILABILITY, if (draft.busy) Events.AVAILABILITY_BUSY else Events.AVAILABILITY_FREE)
        put(Events.HAS_ALARM, if (draft.reminders.isEmpty()) 0 else 1)
        // Android wants a length for events that repeat, and an end for all others.
        if (draft.rule.isEmpty()) {
            put(Events.DTEND, end)
            putNull(Events.DURATION)
            putNull(Events.RRULE)
        } else {
            put(Events.DURATION, length(draft))
            put(Events.RRULE, draft.rule)
            putNull(Events.DTEND)
        }
    }

    private fun length(draft: Draft) = ((draft.end - draft.begin) / 1000).let { if (draft.allDay) "P${(it / 86400).coerceAtLeast(1)}D" else "PT${it}S" }

    private fun remind(event: Long, minutes: List<Int>) {
        val work = arrayListOf(ContentProviderOperation.newDelete(Reminders.CONTENT_URI).withSelection("${Reminders.EVENT_ID} = ?", arrayOf(event.toString())).build())
        for (one in minutes.distinct()) work += ContentProviderOperation.newInsert(Reminders.CONTENT_URI).withValue(Reminders.EVENT_ID, event).withValue(Reminders.MINUTES, one).withValue(Reminders.METHOD, Reminders.METHOD_ALERT).build()
        resolver.applyBatch(CalendarContract.AUTHORITY, work)
    }

    /** Writes a new event or changes an old one. [only] changes a single appearance of an event that repeats. */
    fun save(draft: Draft, only: Boolean = false): Long {
        require(draft.end >= draft.begin) { "The end lies before the start" }
        settings.edit().putLong("usual", draft.calendar).apply()
        if (draft.id == 0L) {
            val id = ContentUris.parseId(resolver.insert(Events.CONTENT_URI, values(draft, draft.begin, draft.end).apply { put(Events.CALENDAR_ID, draft.calendar) }) ?: throw IllegalStateException("The calendar does not take it"))
            remind(id, draft.reminders)
            return id
        }
        if (only) {
            nameFor(draft)
            val one = values(draft.copy(rule = ""), draft.begin, draft.end).apply { put(Events.ORIGINAL_INSTANCE_TIME, draft.at); remove(Events.RRULE); remove(Events.DTEND); put(Events.DURATION, length(draft)) }
            val id = ContentUris.parseId(resolver.insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, draft.id), one) ?: throw IllegalStateException("The calendar does not take it"))
            remind(id, draft.reminders)
            return id
        }
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, draft.id)
        // The first appearance moves as far as the opened one was moved.
        val first = resolver.query(uri, arrayOf(Events.DTSTART), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null } ?: throw IllegalStateException("The event is gone")
        val begin = if (draft.rule.isEmpty() || draft.at == 0L) draft.begin else first + (draft.begin - draft.at)
        check(resolver.update(uri, values(draft, begin, begin + draft.end - draft.begin), null, null) > 0) { "The calendar does not take it" }
        remind(draft.id, draft.reminders)
        return draft.id
    }

    private fun localAccount(draft: Draft) = books().find { it.id == draft.calendar && it.local }?.account

    /**
     * Android finds the other appearances of an event by the name it has in the sync. A calendar that stays on the phone gives
     * none, and then a change of one appearance hides all others. So the event gets a name here.
     */
    private fun nameFor(draft: Draft) {
        val account = localAccount(draft) ?: return
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, draft.id)
        val named = resolver.query(uri, arrayOf(Events._SYNC_ID), null, null, null)?.use { it.moveToFirst() && !it.getString(0).isNullOrEmpty() } ?: return
        if (!named) resolver.update(uri.asSync(account), ContentValues().apply { put(Events._SYNC_ID, UUID.randomUUID().toString()) }, null, null)
    }

    enum class Which { ONE, FOLLOWING, ALL }

    fun delete(draft: Draft, which: Which) {
        val uri = ContentUris.withAppendedId(Events.CONTENT_URI, draft.id)
        val zone = ZoneId.systemDefault()
        when (which) {
            Which.ALL -> {
                val account = localAccount(draft)
                if (account == null) resolver.delete(uri, null, null) else {
                    // Nobody would come to fetch a deleted event that has a name, so nothing may wait for that.
                    resolver.delete(Events.CONTENT_URI.asSync(account), "${Events.ORIGINAL_ID} = ?", arrayOf(draft.id.toString()))
                    resolver.delete(uri.asSync(account), null, null)
                }
            }
            Which.ONE -> {
                nameFor(draft)
                resolver.insert(ContentUris.withAppendedId(Events.CONTENT_EXCEPTION_URI, draft.id), ContentValues().apply { put(Events.ORIGINAL_INSTANCE_TIME, draft.at); put(Events.STATUS, Events.STATUS_CANCELED) })
            }
            Which.FOLLOWING -> {
                val first = resolver.query(uri, arrayOf(Events.DTSTART, Events.DURATION), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) to it.getString(1) else null } ?: return
                if (first.first >= draft.at) return delete(draft, Which.ALL)
                val last = Instant.ofEpochMilli(draft.at).atZone(if (draft.allDay) ZoneOffset.UTC else zone).toLocalDate().minusDays(1)
                // Android counts the appearances anew only when it gets the whole rule with the start.
                resolver.update(uri, ContentValues().apply {
                    put(Events.RRULE, Often.ending(draft.rule, last, draft.allDay, zone))
                    put(Events.DTSTART, first.first)
                    put(Events.DURATION, first.second)
                    putNull(Events.DTEND)
                    put(Events.EVENT_TIMEZONE, if (draft.allDay) "UTC" else TimeZone.getDefault().id)
                }, null, null)
            }
        }
    }

    // Invitations

    data class Guest(val id: Long, val name: String, val status: Int, val me: Boolean)

    fun guests(event: Long): List<Guest> {
        val mine = resolver.query(ContentUris.withAppendedId(Events.CONTENT_URI, event), arrayOf(Events.OWNER_ACCOUNT), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
        val columns = arrayOf(CalendarContract.Attendees._ID, CalendarContract.Attendees.ATTENDEE_NAME, CalendarContract.Attendees.ATTENDEE_EMAIL, CalendarContract.Attendees.ATTENDEE_STATUS)
        return resolver.query(CalendarContract.Attendees.CONTENT_URI, columns, "${CalendarContract.Attendees.EVENT_ID} = ?", arrayOf(event.toString()), null)?.use { c ->
            buildList { while (c.moveToNext()) add(Guest(c.getLong(0), c.getString(1)?.ifEmpty { null } ?: c.getString(2).orEmpty(), c.getInt(3), c.getString(2).equals(mine, true))) }
        }.orEmpty()
    }

    fun answer(guest: Guest, status: Int) = resolver.update(ContentUris.withAppendedId(CalendarContract.Attendees.CONTENT_URI, guest.id), ContentValues().apply { put(CalendarContract.Attendees.ATTENDEE_STATUS, status) }, null, null)

    companion object { private const val LOCAL = "CentumOS" }
}
