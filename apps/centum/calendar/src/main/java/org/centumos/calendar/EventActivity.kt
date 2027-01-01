package org.centumos.calendar

import android.app.Activity
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.CalendarContract
import android.text.InputType
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** One event: to look at it and to change it is the same page. */
class EventActivity : Activity() {
    private val store by lazy { Store(this) }
    private val zone = ZoneId.systemDefault()
    private lateinit var draft: Draft
    private lateinit var before: Draft
    private lateinit var books: List<Book>
    private lateinit var title: EditText
    private lateinit var place: EditText
    private lateinit var note: EditText
    private lateinit var times: LinearLayout
    private lateinit var rest: LinearLayout
    private lateinit var save: View
    private val writable get() = books.find { it.id == draft.calendar }?.writable != false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (!store.allowed()) {
            startActivity(Intent(this, CalendarActivity::class.java))
            return finish()
        }
        books = store.books()
        val id = intent.data?.lastPathSegment?.toLongOrNull() ?: 0
        val begin = intent.getLongExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, 0).takeIf { it > 0 } ?: ZonedDateTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0).toInstant().toEpochMilli()
        val end = intent.getLongExtra(CalendarContract.EXTRA_EVENT_END_TIME, 0).takeIf { it >= begin } ?: (begin + 3600_000)
        draft = (if (id > 0) store.draft(Event(id, begin, end, "")) else {
            val whole = intent.getBooleanExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, false)
            Draft(
                calendar = store.usual().id, title = intent.getStringExtra(CalendarContract.Events.TITLE).orEmpty(), place = intent.getStringExtra(CalendarContract.Events.EVENT_LOCATION).orEmpty(),
                note = intent.getStringExtra(CalendarContract.Events.DESCRIPTION).orEmpty(), begin = begin, end = end, rule = intent.getStringExtra(CalendarContract.Events.RRULE).orEmpty(), reminders = listOf(store.settings.getInt("before", 10)),
            ).let { if (whole) whole(it, true) else it }
        }) ?: run {
            Toast.makeText(this, R.string.gone, Toast.LENGTH_LONG).show()
            return finish()
        }
        books = store.books()
        before = draft

        val root = column()
        val page = column().apply { setPadding(dp(16), dp(8), dp(16), dp(20)) }
        title = field(R.string.title, draft.title, 26f).apply { setPadding(dp(8), dp(14), dp(8), dp(14)); background = null; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
        page.addView(title, wide())
        times = column()
        page.addView(times, wide())
        rest = column()
        page.addView(rest, wide())
        place = field(R.string.place, draft.place)
        val where = line()
        where.addView(place, share())
        where.addView(icon(R.drawable.ic_place, R.string.on_map, R.color.muted) { if (place.text.isNotBlank()) open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place.text.toString())))) })
        page.addView(where, wide(top = dp(10)))
        note = field(R.string.note, draft.note).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES; maxLines = 12; autoLinkMask = android.text.util.Linkify.WEB_URLS or android.text.util.Linkify.PHONE_NUMBERS }
        page.addView(note, wide(top = dp(10)))
        if (draft.id > 0) guests(page)
        root.addView(ScrollView(this).apply { addView(page); isVerticalScrollBarEnabled = false }, wide(0).apply { weight = 1f })
        val foot = line().apply { setPadding(dp(16), dp(8), dp(16), dp(12)) }
        if (draft.id > 0) {
            foot.addView(icon(R.drawable.ic_trash, R.string.delete) { delete() }.apply { visibility = if (writable) View.VISIBLE else View.GONE }, LinearLayout.LayoutParams(dp(52), dp(52)))
            foot.addView(icon(R.drawable.ic_send, R.string.send) { send() }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(8) })
        }
        save = button(if (writable) R.string.save else R.string.ready) { if (writable) save() else finish() }.apply { background = pressable(getColor(R.color.text), 18); setTextColor(getColor(R.color.page)); minHeight = dp(52) }
        foot.addView(save, share())
        root.addView(foot, wide())
        show(root)
        if (!writable) for (one in listOf(title, place, note)) { one.isFocusable = false; one.isCursorVisible = false }
        fill()
        if (draft.id == 0L && draft.title.isEmpty()) { title.requestFocus(); window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE) }
    }

    private fun field(name: Int, now: String, size: Float = 16f) = EditText(this).apply {
        hint = getString(name)
        setText(now)
        setHintTextColor(getColor(R.color.muted))
        setTextColor(getColor(R.color.text))
        textSize = size
        background = shape(getColor(R.color.card), 18)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        isSaveEnabled = false
    }

    // The time

    private fun moment(time: Long): ZonedDateTime = Instant.ofEpochMilli(time).atZone(if (draft.allDay) ZoneOffset.UTC else zone)

    private fun whole(old: Draft, on: Boolean): Draft {
        if (old.allDay == on) return old
        return if (on) {
            val first = Instant.ofEpochMilli(old.begin).atZone(zone).toLocalDate()
            val last = Instant.ofEpochMilli(maxOf(old.begin, old.end - 1)).atZone(zone).toLocalDate()
            old.copy(allDay = true, begin = first.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), end = last.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), reminders = emptyList())
        } else {
            val first = Instant.ofEpochMilli(old.begin).atZone(ZoneOffset.UTC).toLocalDate().atTime(LocalTime.now().plusHours(1).withMinute(0).withSecond(0).withNano(0)).atZone(zone)
            old.copy(allDay = false, begin = first.toInstant().toEpochMilli(), end = first.plusHours(1).toInstant().toEpochMilli(), reminders = listOf(store.settings.getInt("before", 10)))
        }
    }

    private fun fill() {
        times.removeAllViews()
        rest.removeAllViews()
        val card = column().apply { background = shape(getColor(R.color.card), 20) }
        val begin = moment(draft.begin)
        // The last day of a whole event is the one before its end.
        val end = moment(if (draft.allDay) draft.end - 1 else draft.end)
        fun row(name: Int, time: ZonedDateTime, set: (ZonedDateTime) -> Unit) {
            val row = line().apply { setPadding(dp(16), dp(4), dp(8), dp(4)) }
            row.addView(text(getString(name), 15f, R.color.muted), LinearLayout.LayoutParams(dp(74), -2))
            row.addView(press(day(this, time.toLocalDate())) { DatePickerDialog(this, { _, y, m, d -> set(time.with(LocalDate.of(y, m + 1, d))) }, time.year, time.monthValue - 1, time.dayOfMonth).show() }, share())
            if (!draft.allDay) row.addView(press(DateFormat.getTimeFormat(this).format(java.util.Date.from(time.toInstant()))) { TimePickerDialog(this, { _, h, m -> set(time.withHour(h).withMinute(m)) }, time.hour, time.minute, DateFormat.is24HourFormat(this)).show() })
            card.addView(row, wide())
        }
        row(R.string.starts, begin) { new ->
            val length = draft.end - draft.begin
            val at = new.toInstant().toEpochMilli()
            draft = draft.copy(begin = at, end = at + length)
            fill()
        }
        row(R.string.ends, end) { new ->
            val at = (if (draft.allDay) new.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC) else new).toInstant().toEpochMilli()
            draft = if (at > draft.begin || !draft.allDay && at == draft.begin) draft.copy(end = at) else {
                // The end before the start: the whole event moves there.
                val length = draft.end - draft.begin
                draft.copy(begin = at - length, end = at)
            }
            fill()
        }
        card.addView(toggle(R.string.all_day, draft.allDay) { draft = whole(draft, it); fill() }, wide())
        times.addView(card, wide(top = dp(4)))

        val more = column().apply { background = shape(getColor(R.color.card), 20) }
        more.addView(line(R.string.again, often(this, draft.rule, begin.toLocalDate())) { chooseOften(begin.toLocalDate()) }, wide())
        more.addView(line(R.string.remind, draft.reminders.sorted().joinToString(", ") { early(it) }.ifEmpty { getString(R.string.no_reminder) }) { chooseReminders() }, wide())
        val book = books.find { it.id == draft.calendar }
        more.addView(line(R.string.calendar, book?.name.orEmpty(), book?.color) { if (draft.id == 0L) chooseBook() else Toast.makeText(this, R.string.book_stays, Toast.LENGTH_LONG).show() }, wide())
        more.addView(toggle(R.string.busy, draft.busy) { draft = draft.copy(busy = it) }, wide())
        rest.addView(more, wide(top = dp(10)))
        if (!writable) for (one in listOf(card, more)) disable(one)
    }

    private fun disable(view: View) {
        view.isClickable = false
        if (view is android.view.ViewGroup) for (i in 0 until view.childCount) disable(view.getChildAt(i))
    }

    private fun press(value: String, act: () -> Unit) = text(value, 16f).apply {
        setPadding(dp(8), 0, dp(8), 0)
        minHeight = dp(48)
        gravity = Gravity.CENTER_VERTICAL
        background = pressable(Color.TRANSPARENT, 12)
        accessibilityDelegate = ButtonRole
        setOnClickListener { act() }
    }

    private fun line(name: Int, value: String, color: Int? = null, act: () -> Unit) = line().apply {
        setPadding(dp(16), dp(6), dp(16), dp(6))
        minimumHeight = dp(52)
        background = pressable(Color.TRANSPARENT, 20)
        accessibilityDelegate = ButtonRole
        addView(text(getString(name), 16f))
        addView(text(value, 15f, R.color.muted).apply { gravity = Gravity.END; maxLines = 2 }, share(dp(16)))
        if (color != null) addView(View(this@EventActivity).apply { background = shape(color, 6) }, LinearLayout.LayoutParams(dp(12), dp(12)).apply { marginStart = dp(10) })
        setOnClickListener { act() }
    }

    private fun toggle(name: Int, on: Boolean, act: (Boolean) -> Unit) = line().apply {
        setPadding(dp(16), dp(6), dp(16), dp(6))
        minimumHeight = dp(52)
        background = pressable(Color.TRANSPARENT, 20)
        addView(text(getString(name), 16f), share())
        val switch = Switch(this@EventActivity).apply { isChecked = on; isClickable = false; isFocusable = false }
        addView(switch, LinearLayout.LayoutParams(-2, dp(32)))
        setOnClickListener { switch.isChecked = !switch.isChecked; act(switch.isChecked) }
    }

    private fun chooseOften(day: LocalDate) {
        val all = Often.entries - Often.OTHER
        val now = Often.of(draft.rule, day)
        AlertDialog.Builder(this).setTitle(R.string.again).setSingleChoiceItems(all.map { name(this, it) }.toTypedArray(), all.indexOf(now)) { dialog, i ->
            dialog.dismiss()
            draft = draft.copy(rule = all[i].rule)
            fill()
            if (all[i] != Often.NEVER) AlertDialog.Builder(this).setTitle(R.string.how_long).setItems(arrayOf(getString(R.string.for_ever), getString(R.string.until_day))) { _, k ->
                if (k == 1) day.plusMonths(3).let { start -> DatePickerDialog(this, { _, y, m, d -> draft = draft.copy(rule = Often.ending(draft.rule, LocalDate.of(y, m + 1, d), draft.allDay, zone)); fill() }, start.year, start.monthValue - 1, start.dayOfMonth).show() }
            }.show()
        }.show()
    }

    private fun chooseReminders() {
        // For a whole day the time counts from midnight: 9 o'clock on the day itself is "minus nine hours", which Android does not know.
        val all = (if (draft.allDay) listOf(0, 15 * 60, 24 * 60, 39 * 60, 7 * 24 * 60) else listOf(0, 5, 10, 15, 30, 60, 120, 24 * 60, 7 * 24 * 60)).let { known -> (known + draft.reminders).distinct().sorted() }
        val on = all.map { it in draft.reminders }.toBooleanArray()
        AlertDialog.Builder(this).setTitle(R.string.remind).setMultiChoiceItems(all.map(::early).toTypedArray(), on) { _, i, checked -> on[i] = checked }.setPositiveButton(R.string.ready) { _, _ ->
            draft = draft.copy(reminders = all.filterIndexed { i, _ -> on[i] })
            // The last single choice is the usual one from now on.
            if (!draft.allDay && draft.reminders.size == 1) store.settings.edit().putInt("before", draft.reminders[0]).apply()
            fill()
        }.show()
    }

    private fun early(minutes: Int): String = when {
        draft.allDay && minutes == 0 -> getString(R.string.at_midnight)
        // "The day before at 9 o'clock"
        draft.allDay && minutes % 1440 != 0 -> getString(R.string.day_before_at, minutes / 1440 + 1, DateFormat.getTimeFormat(this).format(java.util.Date.from(LocalDate.now().atTime(24 - minutes % 1440 / 60, 0).atZone(zone).toInstant())))
        minutes == 0 -> getString(R.string.at_start)
        minutes % 10080 == 0 -> resources.getQuantityString(R.plurals.weeks, minutes / 10080, minutes / 10080)
        minutes % 1440 == 0 -> resources.getQuantityString(R.plurals.days, minutes / 1440, minutes / 1440)
        minutes % 60 == 0 -> resources.getQuantityString(R.plurals.hours, minutes / 60, minutes / 60)
        else -> resources.getQuantityString(R.plurals.minutes, minutes, minutes)
    }

    private fun chooseBook() {
        val all = books.filter { it.writable }
        AlertDialog.Builder(this).setTitle(R.string.calendar).setItems(all.map { if (it.local || it.name == it.account) it.name else "${it.name}\n${it.account}" }.toTypedArray()) { _, i -> draft = draft.copy(calendar = all[i].id); fill() }.show()
    }

    // Guests

    private fun guests(page: LinearLayout) {
        val all = store.guests(draft.id)
        if (all.isEmpty()) return
        val card = column().apply { background = shape(getColor(R.color.card), 20); setPadding(dp(16), dp(12), dp(16), dp(12)) }
        val states = mapOf(CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED to R.string.yes, CalendarContract.Attendees.ATTENDEE_STATUS_TENTATIVE to R.string.maybe, CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED to R.string.no)
        for (one in all.take(40)) card.addView(text(listOf(one.name, states[one.status]?.let(::getString)).filterNotNull().joinToString("  ·  "), 15f), wide(top = dp(4)))
        all.find { it.me }?.let { me ->
            val row = line()
            for ((state, name) in states) row.addView(button(name) { store.answer(me, state); Toast.makeText(this, R.string.answered, Toast.LENGTH_SHORT).show(); finish() }.apply { background = pressable(getColor(if (me.status == state) R.color.text else R.color.track), 14); if (me.status == state) setTextColor(getColor(R.color.page)) }, share(if (row.childCount > 0) dp(8) else 0))
            card.addView(row, wide(top = dp(12)))
        }
        page.addView(card, wide(top = dp(10)))
    }

    // The end

    private fun words() = draft.copy(title = title.text.toString().trim(), place = place.text.toString().trim(), note = note.text.toString().trim())

    private fun save() {
        draft = words()
        if (draft == before && draft.id > 0) return finish()
        // A changed rule cannot be true for one single day.
        if (draft.id > 0 && before.rule.isNotEmpty() && draft.rule == before.rule) AlertDialog.Builder(this).setTitle(R.string.change).setItems(arrayOf(getString(R.string.only_this), getString(R.string.all_of_them))) { _, i -> write(i == 0) }.show()
        else write(false)
    }

    private fun write(only: Boolean) {
        try {
            store.save(draft, only)
            finish()
        } catch (e: RuntimeException) {
            Log.w("CentumCalendar", "The event was not saved", e)
            Toast.makeText(this, R.string.not_saved, Toast.LENGTH_LONG).show()
        }
    }

    private fun delete() {
        val builder = AlertDialog.Builder(this).setTitle(R.string.delete_event)
        if (before.rule.isEmpty()) builder.setPositiveButton(R.string.delete) { _, _ -> store.delete(before, Store.Which.ALL); finish() }.setNegativeButton(R.string.cancel, null)
        else builder.setItems(arrayOf(getString(R.string.only_this), getString(R.string.this_and_following), getString(R.string.all_of_them))) { _, i -> store.delete(before, Store.Which.entries[i]); finish() }
        builder.show()
    }

    private fun send() {
        val one = words()
        val range = if (one.allDay) day(this, moment(one.begin).toLocalDate()) else DateUtils.formatDateRange(this, one.begin, one.end, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY)
        open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, listOf(one.title, range, one.place, one.note).filter { it.isNotBlank() }.joinToString("\n")), null))
    }

    private fun open(intent: Intent) = try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.no_app, Toast.LENGTH_SHORT).show()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        if (!writable || words() == before || draft.id == 0L && words().title.isEmpty()) {
            @Suppress("DEPRECATION")
            return super.onBackPressed()
        }
        AlertDialog.Builder(this).setMessage(R.string.save_question).setPositiveButton(R.string.save) { _, _ -> save() }.setNegativeButton(R.string.leave) { _, _ -> finish() }.show()
    }

    companion object {
        private val near = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())
        private val far = DateTimeFormatter.ofPattern("EE, d MMMM yyyy", Locale.getDefault())

        fun day(context: Context, date: LocalDate): String = when (date) {
            LocalDate.now() -> context.getString(R.string.today)
            LocalDate.now().plusDays(1) -> context.getString(R.string.tomorrow)
            else -> date.format(if (date.year == LocalDate.now().year) near else far).replaceFirstChar(Char::uppercaseChar)
        }

        fun time(context: Context, one: Event): String = if (one.allDay) context.getString(R.string.all_day) else DateUtils.formatDateRange(context, one.begin, one.end, DateUtils.FORMAT_SHOW_TIME or if (one.end - one.begin > 24 * 3600_000) DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_ALL else 0)

        fun name(context: Context, often: Often): String = context.getString(
            when (often) { Often.NEVER -> R.string.never; Often.DAY -> R.string.every_day; Often.WORK -> R.string.every_workday; Often.WEEK -> R.string.every_week; Often.TWO_WEEKS -> R.string.every_two_weeks; Often.MONTH -> R.string.every_month; Often.YEAR -> R.string.every_year; Often.OTHER -> R.string.other_rule },
        )

        fun often(context: Context, rule: String, start: LocalDate): String {
            val name = name(context, Often.of(rule, start))
            return Often.until(rule)?.let { context.getString(R.string.often_until, name, it.format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.getDefault()))) } ?: name
        }

        fun of(context: Context, id: Long, begin: Long, end: Long): Intent = Intent(context, EventActivity::class.java).setAction(Intent.ACTION_VIEW).setData(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
    }
}
