package org.centumos.calendar

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.ContentUris
import android.content.Intent
import android.database.ContentObserver
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.Tabs
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.onText
import org.centumos.kit.pressable
import org.centumos.kit.searchField
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.concurrent.Executors

class CalendarActivity : Activity() {
    private val store by lazy { Store(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val zone = ZoneId.systemDefault()
    private val start: DayOfWeek = WeekFields.of(Locale.getDefault()).firstDayOfWeek
    private lateinit var tabs: Tabs
    private lateinit var title: TextView
    private lateinit var month: MonthView
    private lateinit var week: WeekView
    private var built = BooleanArray(3)
    private lateinit var said: TextView
    private lateinit var quick: EditText
    private val day = Agenda(big = false)
    private val list = Agenda(big = true)
    private var question = ""
    private var turn = 0

    private val watcher = object : ContentObserver(main) {
        override fun onChange(self: Boolean) { main.removeCallbacks(again); main.postDelayed(again, 300) }
    }
    private val again = Runnable { load() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        tabs = Tabs(this, listOf(
            Tabs.Page(R.string.month, R.drawable.ic_month) { monthPage() }, Tabs.Page(R.string.week, R.drawable.ic_week) { weekPage() }, Tabs.Page(R.string.list, R.drawable.ic_list) { listPage() },
        )) { heads(); load() }
        tabs.root.addView(head(), 0, wide())
        tabs.root.addView(quickBar(), 2, wide().apply { setMargins(dp(12), dp(4), dp(12), 0) })
        show(tabs.root)
        // Other apps name a moment, or an event, to be shown.
        val asked = intent.data?.takeIf { intent.action == Intent.ACTION_VIEW && it.pathSegments.firstOrNull() == "time" }?.lastPathSegment?.toLongOrNull()
        tabs.go(state?.getInt("tab") ?: if (asked != null) 0 else store.settings.getInt("tab", 0))
        val wanted = state?.getLong("day")?.let(LocalDate::ofEpochDay) ?: asked?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        if (wanted != null && built[0]) month.go(wanted)
        if (!store.allowed()) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR, Manifest.permission.POST_NOTIFICATIONS), 1)
        else contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, watcher)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) {
        if (!store.allowed()) return
        contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, watcher)
        load()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tabs.now)
        if (built[0]) out.putLong("day", month.chosen.toEpochDay())
    }

    // The pages

    private fun head(): View {
        val frame = FrameLayout(this)
        title = text("", 24f, bold = true).apply { gravity = Gravity.CENTER; isAccessibilityHeading = true; setPadding(dp(104), 0, dp(104), 0); maxLines = 1; setAutoSizeTextTypeUniformWithConfiguration(14, 24, 1, android.util.TypedValue.COMPLEX_UNIT_SP) }
        frame.addView(title, FrameLayout.LayoutParams(-1, dp(60)))
        val right = line()
        right.addView(icon(R.drawable.ic_today, R.string.today, R.color.muted) { today() })
        right.addView(icon(R.drawable.ic_books, R.string.calendars, R.color.muted) { books() })
        frame.addView(right, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(4) })
        return frame
    }

    private fun monthPage(): View {
        built[0] = true
        val page = column()
        month = MonthView(this, start)
        page.addView(month, wide(0).apply { weight = 1.25f; setMargins(dp(8), 0, dp(8), 0) })
        page.addView(ListView(this).apply { divider = null; selector = getDrawable(android.R.color.transparent); setPadding(dp(12), dp(4), dp(12), 0); clipToPadding = false; adapter = day }, wide(0).apply { weight = 1f })
        month.onMonth = { heads(); load() }
        month.onDay = { fillDay() }
        month.onHold = { create(it, null) }
        return page
    }

    private fun weekPage(): View {
        built[1] = true
        val page = column()
        week = WeekView(this, start).apply { days = store.settings.getInt("days", 3) }
        val row = line().apply { background = shape(getColor(R.color.card), 20) }
        val cells = listOf(1 to R.string.one_day, 3 to R.string.three_days, 7 to R.string.seven_days).map { (n, name) -> n to text(getString(name), 14f).apply { gravity = Gravity.CENTER; minHeight = dp(40); accessibilityDelegate = ButtonRole } }
        fun paint() = cells.forEach { (n, cell) -> cell.isSelected = n == week.days; cell.background = pressable(if (n == week.days) getColor(R.color.track) else Color.TRANSPARENT, 18) }
        for ((n, cell) in cells) { cell.setOnClickListener { store.settings.edit().putInt("days", n).apply(); week.days = n; paint() }; row.addView(cell, share()) }
        paint()
        page.addView(row, wide().apply { setMargins(dp(16), 0, dp(16), dp(8)) })
        page.addView(week, wide(0).apply { weight = 1f })
        week.onMove = { heads(); load() }
        week.onEvent = ::open
        week.onEmpty = { day, time -> create(day, time) }
        return page
    }

    private fun listPage(): View {
        built[2] = true
        val page = column()
        val frame = FrameLayout(this)
        frame.addView(ListView(this).apply { divider = null; selector = getDrawable(android.R.color.transparent); setPadding(dp(12), 0, dp(12), 0); clipToPadding = false; adapter = list })
        page.addView(frame, wide(0).apply { weight = 1f })
        page.addView(searchField(R.string.search) { question = it; main.removeCallbacks(again); main.postDelayed(again, 250) }, wide().apply { setMargins(dp(12), dp(4), dp(12), dp(2)) })
        return page
    }

    private val monthName = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault())

    private fun heads() {
        title.text = when (tabs.now) {
            0 -> month.month.format(monthName)
            1 -> YearMonth.from(week.first).format(monthName)
            else -> getString(R.string.coming)
        }.replaceFirstChar(Char::uppercaseChar)
    }

    private fun today() { if (tabs.now == 0) month.go(LocalDate.now()) else if (tabs.now == 1) week.from(LocalDate.now()) else list.list?.setSelection(0) }

    private fun load() {
        if (!store.allowed() || isDestroyed || tabs.now < 0) return
        val mine = ++turn
        val now = tabs.now
        val words = question
        val (from, to) = when (now) {
            // The months beside this one too, so that a finger finds them full.
            0 -> Grid.month(month.month.minusMonths(1), start).first() to Grid.month(month.month.plusMonths(1), start).last()
            1 -> week.first.minusDays(week.days.toLong()) to week.first.plusDays(week.days * 2L)
            else -> if (words.isBlank()) LocalDate.now() to LocalDate.now().plusMonths(6) else LocalDate.now().minusYears(2) to LocalDate.now().plusYears(2)
        }
        worker.execute {
            val events = runCatching { store.events(from, to, if (now == 2) words else "") }.getOrDefault(emptyList())
            main.post {
                if (mine != turn || isDestroyed) return@post
                when (now) {
                    0 -> { shown = events; month.show(events); fillDay() }
                    1 -> week.show(events)
                    else -> list.fill(events, from, to)
                }
            }
        }
    }

    private var shown: List<Event> = emptyList()
    private fun fillDay() = day.fill(shown.filter { it.on(month.chosen, zone) }, month.chosen, month.chosen)

    /** Days with their events. */
    private inner class Agenda(private val big: Boolean) : BaseAdapter() {
        private var rows: List<Any> = emptyList()
        var list: ListView? = null

        fun fill(events: List<Event>, from: LocalDate, to: LocalDate) {
            rows = if (!big) listOf(from) + events.sortedWith(compareBy({ !it.allDay }, { it.begin })) else buildList {
                val days = java.util.TreeMap<LocalDate, MutableList<Event>>()
                for (one in events) {
                    // A long event stands on its first day only, or today when it is under way.
                    val at = maxOf(one.first(zone), if (one.last(zone) >= LocalDate.now() && one.first(zone) < LocalDate.now()) LocalDate.now() else from).coerceAtMost(to)
                    days.getOrPut(at) { ArrayList() } += one
                }
                for ((date, all) in days) { add(date); addAll(all.sortedWith(compareBy({ !it.allDay }, { it.begin }))) }
            }
            notifyDataSetChanged()
        }

        override fun getCount() = rows.size + if (rows.size == 1 || rows.isEmpty()) 1 else 0
        override fun getItem(i: Int) = rows.getOrNull(i)
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 3
        override fun getItemViewType(i: Int) = when (getItem(i)) { is LocalDate -> 0; is Event -> 1; else -> 2 }

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            list = parent as? ListView
            return when (val one = getItem(i)) {
                is LocalDate -> (old as? TextView ?: text("", 14f, R.color.muted, bold = true).apply { setPadding(dp(8), dp(12), dp(8), dp(6)); isAccessibilityHeading = true }).apply { text = EventActivity.day(this@CalendarActivity, one) }
                is Event -> row(old, one)
                else -> old ?: text(getString(if (store.allowed()) R.string.free else R.string.no_permission), 15f, R.color.muted).apply { setPadding(dp(8), dp(4), dp(8), dp(8)) }
            }
        }

        private fun row(old: View?, one: Event): View {
            val frame = old as? LinearLayout ?: column().apply {
                val row = line().apply {
                    setPadding(dp(14), dp(10), dp(14), dp(10))
                    accessibilityDelegate = ButtonRole
                    addView(View(this@CalendarActivity), LinearLayout.LayoutParams(dp(3), dp(34)))
                    addView(column().apply {
                        addView(text("", 16f).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.END })
                        addView(text("", 13f, R.color.muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    }, share(dp(12)))
                    addView(ImageView(this@CalendarActivity).apply { setImageResource(R.drawable.ic_again); imageTintList = getColorStateList(R.color.muted) }, LinearLayout.LayoutParams(dp(18), dp(18)))
                }
                row.background = pressable(getColor(R.color.card), 16)
                addView(row, wide())
                setPadding(0, 0, 0, dp(6))
            }
            val row = frame.getChildAt(0) as LinearLayout
            row.getChildAt(0).background = shape(one.color, 2)
            val words = row.getChildAt(1) as LinearLayout
            (words.getChildAt(0) as TextView).run { text = one.title; paintFlags = if (one.declined) paintFlags or android.graphics.Paint.STRIKE_THRU_TEXT_FLAG else paintFlags and android.graphics.Paint.STRIKE_THRU_TEXT_FLAG.inv() }
            (words.getChildAt(1) as TextView).text = listOf(EventActivity.time(this@CalendarActivity, one), one.place).filter { it.isNotEmpty() }.joinToString("  ·  ")
            row.getChildAt(2).visibility = if (one.repeats) View.VISIBLE else View.GONE
            row.alpha = if (one.end < System.currentTimeMillis() && !one.allDay) 0.55f else 1f
            row.setOnClickListener { open(one) }
            return frame
        }
    }

    // New events

    private fun quickBar(): View {
        val page = column()
        said = text("", 14f, R.color.muted).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(dp(12), dp(4), dp(12), dp(6)) }
        page.addView(said, wide())
        val row = line().apply { background = shape(getColor(R.color.card), 26) }
        quick = EditText(this).apply {
            hint = getString(R.string.quick_hint)
            setHintTextColor(getColor(R.color.muted))
            setTextColor(getColor(R.color.text))
            textSize = 16f
            isSingleLine = true
            background = null
            setPadding(dp(20), 0, dp(8), 0)
            minHeight = dp(52)
            imeOptions = EditorInfo.IME_ACTION_DONE
            onText { understand() }
            setOnEditorActionListener { _, _, _ -> quickly(); true }
        }
        row.addView(quick, share())
        row.addView(icon(R.drawable.ic_plus, R.string.new_event) { if (quick.text.isBlank()) create(if (tabs.now == 0) month.chosen else LocalDate.now(), null) else quickly() }, LinearLayout.LayoutParams(dp(52), dp(52)))
        page.addView(row, wide())
        return page
    }

    /** With a day chosen in the month, words without a day mean that one. */
    private fun read(): Words.Said {
        val found = Words.read(quick.text.toString(), ZonedDateTime.now())
        return if (tabs.now == 0 && !found.named && month.chosen != LocalDate.now()) found.copy(day = month.chosen) else found
    }

    private fun understand() {
        said.visibility = if (quick.text.isBlank()) View.GONE else View.VISIBLE
        if (quick.text.isBlank()) return
        val one = read()
        val time = if (one.from == null) getString(R.string.all_day) else DateUtils.formatDateRange(this, one.begin(zone).toInstant().toEpochMilli(), one.end(zone).toInstant().toEpochMilli(), DateUtils.FORMAT_SHOW_TIME)
        said.text = listOf(one.title.ifEmpty { getString(R.string.no_title) }, EventActivity.day(this, one.day), time, if (one.rule.isEmpty()) "" else EventActivity.often(this, one.rule, one.day)).filter { it.isNotEmpty() }.joinToString("  ·  ")
    }

    private fun quickly() {
        if (quick.text.isBlank() || !store.allowed()) return
        val one = read()
        quick.setText("")
        quick.clearFocus()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(quick.windowToken, 0)
        worker.execute {
            val saved = runCatching {
                val whole = one.from == null
                val (begin, end) = if (whole) one.day.atStartOfDay(ZoneOffset.UTC) to one.day.plusDays(1).atStartOfDay(ZoneOffset.UTC) else one.begin(zone) to one.end(zone)
                store.save(Draft(calendar = store.usual().id, title = one.title, begin = begin.toInstant().toEpochMilli(), end = end.toInstant().toEpochMilli(), allDay = whole, rule = one.rule, reminders = if (whole) emptyList() else listOf(store.settings.getInt("before", 10))))
            }.isSuccess
            main.post {
                Toast.makeText(this, if (saved) R.string.saved else R.string.not_saved, Toast.LENGTH_SHORT).show()
                if (saved && tabs.now == 0) month.go(one.day)
                load()
            }
        }
    }

    private fun create(day: LocalDate, time: LocalTime?) {
        val at = day.atTime(time ?: LocalTime.now().plusHours(1).truncatedTo(ChronoUnit.HOURS)).atZone(zone).toInstant().toEpochMilli()
        startActivity(Intent(this, EventActivity::class.java).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, at))
    }

    private fun open(one: Event) = startActivity(
        Intent(this, EventActivity::class.java).setAction(Intent.ACTION_VIEW).setData(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, one.id))
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, one.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, one.end),
    )

    private fun books() {
        if (!store.allowed()) return
        val all = store.books()
        AlertDialog.Builder(this).setTitle(R.string.calendars).setMultiChoiceItems(all.map { if (it.account == it.name || it.local) it.name else "${it.name}\n${it.account}" }.toTypedArray(), all.map { it.visible }.toBooleanArray()) { _, i, on -> worker.execute { store.show(all[i], on) } }
            .apply { if (all.isEmpty()) setMessage(R.string.no_calendars) }
            .setPositiveButton(R.string.ready, null).apply { if (all.none { it.local }) setNeutralButton(R.string.make_own) { _, _ -> worker.execute { store.own() } } }.show()
    }

    override fun onStart() {
        super.onStart()
        load()
    }

    override fun onStop() {
        store.settings.edit().putInt("tab", tabs.now).apply()
        super.onStop()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        if (tabs.now == 0 && month.month != YearMonth.now()) return month.go(LocalDate.now())
        @Suppress("DEPRECATION")
        if (tabs.now != 0) tabs.go(0) else super.onBackPressed()
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(watcher)
        worker.shutdown()
        super.onDestroy()
    }
}
