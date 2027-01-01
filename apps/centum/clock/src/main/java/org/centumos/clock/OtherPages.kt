package org.centumos.clock

import android.app.AlertDialog
import android.content.Intent
import android.icu.text.TimeZoneNames
import android.icu.util.ULocale
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import org.centumos.kit.Dial
import org.centumos.kit.Ring
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.heading
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs

/** The time in other cities, now and at any other moment of the day. */
class WorldPage(private val home: ClockActivity) : ClockActivity.Page {
    private lateinit var here: TextView
    private lateinit var date: TextView
    private lateinit var list: LinearLayout
    private lateinit var dial: Dial
    private var shift = 0
    private val rows = ArrayList<Triple<ZoneId, TextView, TextView>>()
    private val names by lazy { TimeZoneNames.getInstance(ULocale.forLocale(home.resources.configuration.locales[0])) }

    private fun name(id: String): String = names.getExemplarLocationName(id) ?: id.substringAfterLast('/').replace('_', ' ')

    override fun build(): View = home.run {
        val page = column().apply { setPadding(dp(16), 0, dp(16), 0) }
        here = text("", 64f).apply { gravity = Gravity.CENTER; typeface = android.graphics.Typeface.create("sans-serif-thin", android.graphics.Typeface.NORMAL); fontFeatureSettings = "tnum"; setPadding(0, dp(20), 0, 0) }
        page.addView(here, wide())
        date = text("", 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(12)) }
        page.addView(date, wide())
        dial = Dial(home, getColor(R.color.text)).apply {
            background = shape(getColor(R.color.card), 22)
            contentDescription = getString(R.string.shift)
            show(193, 96, 4) { i -> val q = i - 96; if (q == 0) getString(R.string.now) else "%s%d:%02d".format(if (q < 0) "−" else "+", abs(q) / 4, abs(q) % 4 * 15) }
            onPick = { shift = (it - 96) * 15; tick() }
        }
        page.addView(dial, wide(dp(76)))
        list = column()
        page.addView(list, wide(top = dp(10)))
        frame(page, R.string.new_city) { choose() }
    }

    override fun load() {
        list.removeAllViews()
        rows.clear()
        for (id in home.store.cities) home.run {
            val row = line().apply { background = shape(getColor(R.color.card), 22); setPadding(dp(20), dp(12), dp(20), dp(12)) }
            val words = column()
            words.addView(text(name(id), 17f, bold = true))
            val note = text("", 14f, R.color.muted)
            words.addView(note)
            row.addView(words, share())
            val time = text("", 32f).apply { typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL); fontFeatureSettings = "tnum" }
            row.addView(time, ClockActivity.small())
            row.setOnLongClickListener {
                AlertDialog.Builder(home).setTitle(name(id)).setItems(arrayOf(getString(R.string.up), getString(R.string.delete))) { _, i ->
                    val cities = store.cities.toMutableList()
                    cities.remove(id)
                    if (i == 0) cities.add(0, id)
                    store.cities = cities
                    load()
                    tick()
                }.show()
                true
            }
            rows += Triple(ZoneId.of(id), time, note)
            list.addView(row, wide().apply { bottomMargin = dp(10) })
        }
    }

    override fun tick(): Long {
        val now = ZonedDateTime.now().plusMinutes(shift.toLong())
        here.text = ClockActivity.time(home, now.hour, now.minute)
        here.setTextColor(home.getColor(if (shift == 0) R.color.text else R.color.accent))
        date.text = now.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(home.resources.configuration.locales[0]))
        for ((zone, time, note) in rows) {
            val there = now.withZoneSameInstant(zone)
            time.text = ClockActivity.time(home, there.hour, there.minute)
            val minutes = (there.offset.totalSeconds - now.offset.totalSeconds) / 60
            val day = (there.toLocalDate().toEpochDay() - now.toLocalDate().toEpochDay()).toInt()
            note.text = listOfNotNull(
                if (minutes == 0) home.getString(R.string.same_time) else "%s%d:%02d".format(if (minutes < 0) "−" else "+", abs(minutes) / 60, abs(minutes) % 60),
                if (day == 0) null else home.getString(if (day > 0) R.string.tomorrow else R.string.yesterday),
            ).joinToString("  ·  ")
        }
        return 1000L * (60 - ZonedDateTime.now().second)
    }

    private fun choose() = home.run {
        val all = ZoneId.getAvailableZoneIds().filter { '/' in it && it.substringBefore('/') in AREAS }.map { it to name(it) }.distinctBy { it.second }.sortedBy { it.second }
        var found = all
        val adapter = ArrayAdapter(home, android.R.layout.simple_list_item_1, found.map { it.second }.toMutableList())
        val view = column().apply { setPadding(dp(20), dp(8), dp(20), 0) }
        val field = EditText(home).apply {
            hint = getString(R.string.city)
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(text: Editable) {
                    // The Latin name works too, whatever the language of the phone is.
                    found = all.filter { it.second.contains(text.trim(), true) || it.first.replace('_', ' ').contains(text.trim(), true) }
                    adapter.clear()
                    adapter.addAll(found.map { it.second })
                }
            })
        }
        view.addView(field, wide())
        val cities = ListView(home).apply { this.adapter = adapter; divider = null }
        view.addView(cities, wide(dp(320)))
        val dialog = AlertDialog.Builder(home).setTitle(R.string.new_city).setView(view).show()
        cities.setOnItemClickListener { _, _, i, _ ->
            store.cities = (store.cities + found[i].first).distinct()
            dialog.dismiss()
            load()
            tick()
        }
    }

    private companion object {
        val AREAS = setOf("Africa", "America", "Antarctica", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific")
    }
}

/** Any number of timers at once. */
class TimerPage(private val home: ClockActivity) : ClockActivity.Page {
    private lateinit var digits: TextView
    private lateinit var minutes: Dial
    private lateinit var seconds: Dial
    private lateinit var list: LinearLayout
    private var m = 5
    private var s = 0
    private val rows = HashMap<Int, Pair<TextView, Ring>>()

    override fun build(): View = home.run {
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(12)) }
        digits = text("", 64f).apply { gravity = Gravity.CENTER; typeface = android.graphics.Typeface.create("sans-serif-thin", android.graphics.Typeface.NORMAL); fontFeatureSettings = "tnum"; setPadding(0, dp(20), 0, dp(6)) }
        page.addView(digits, wide())
        val scales = column().apply { background = shape(getColor(R.color.card), 22); setPadding(dp(8), dp(8), dp(8), dp(8)) }
        minutes = Dial(home, getColor(R.color.text)).apply { contentDescription = getString(R.string.minutes); onPick = { m = it; write() } }
        seconds = Dial(home, getColor(R.color.text)).apply { contentDescription = getString(R.string.seconds_word); onPick = { s = it * 5; write() } }
        scales.addView(minutes, wide(dp(64)))
        scales.addView(seconds, wide(dp(64)))
        page.addView(scales, wide())
        val quick = line()
        for (many in listOf(1, 3, 5, 10, 15, 30)) quick.addView(button(R.string.timer) { m = many; s = 0; turn() }.apply {
            text = many.toString()
            contentDescription = getString(R.string.minutes_short, many)
            setPadding(0, 0, 0, 0)
        }, share(if (many == 1) 0 else dp(6)))
        page.addView(quick, wide(top = dp(10)))
        page.addView(button(R.string.start) { start() }.apply { background = pressable(getColor(R.color.text), 16); setTextColor(getColor(R.color.page)) }, wide(top = dp(10)))
        list = column()
        page.addView(list, wide(top = dp(16)))
        m = store.settings.getInt("timer.m", 5)
        s = store.settings.getInt("timer.s", 0)
        turn()
        ScrollView(home).apply { addView(page); isVerticalScrollBarEnabled = false }
    }

    private fun turn() {
        minutes.show(241, m, 5) { home.getString(R.string.minute_is, it) }
        seconds.show(12, s / 5, 3) { home.getString(R.string.second_is, it * 5) }
        write()
    }

    private fun write() { digits.text = ClockActivity.length((m * 60L + s) * 1000) }

    private fun start() {
        val length = (m * 60L + s) * 1000
        if (length == 0L) return
        home.store.settings.edit().putInt("timer.m", m).putInt("timer.s", s).apply()
        change(Timer(home.store.newId(), length, end = System.currentTimeMillis() + length))
    }

    private fun change(timer: Timer) {
        home.store.put(timer)
        Plan.set(home, timer)
        load()
        tick()
    }

    override fun load() {
        list.removeAllViews()
        rows.clear()
        for (timer in home.store.timers.asReversed()) home.run {
            val row = line().apply { background = shape(getColor(R.color.card), 22); setPadding(dp(20), dp(8), dp(8), dp(8)) }
            val words = column()
            val rest = text("", 34f).apply { typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL); fontFeatureSettings = "tnum" }
            words.addView(rest)
            words.addView(text(listOf(timer.name, ClockActivity.length(timer.length)).filter { it.isNotEmpty() }.joinToString("  ·  "), 14f, R.color.muted))
            words.setOnClickListener { rename(timer) }
            row.addView(words, share())
            row.addView(icon(R.drawable.ic_plus, R.string.one_more) { now(timer.id) { if (it.end > 0) it.copy(end = it.end + 60_000) else it.copy(left = it.left + 60_000) } })
            row.addView(icon(R.drawable.ic_close, R.string.delete) {
                store.timers.find { it.id == timer.id }?.let { Plan.set(home, it.copy(end = 0)) }
                store.timers = store.timers.filter { it.id != timer.id }
                load()
            })
            val ring = Ring(home, getColor(R.color.text)).apply {
                look = if (timer.end > 0) Ring.Look.STOP else Ring.Look.TAKE
                contentDescription = getString(if (timer.end > 0) R.string.pause else R.string.start)
                setOnClickListener {
                    now(timer.id) { one ->
                        val time = System.currentTimeMillis()
                        if (one.end > 0) one.copy(end = 0, left = (one.end - time).coerceAtLeast(0)) else one.copy(end = time + if (one.left > 0) one.left else one.length)
                    }
                }
            }
            row.addView(ring, LinearLayout.LayoutParams(dp(64), dp(64)))
            rows[timer.id] = rest to ring
            list.addView(row, wide().apply { bottomMargin = dp(10) })
        }
    }

    private fun now(id: Int, how: (Timer) -> Timer) { home.store.timers.find { it.id == id }?.let { change(how(it)) } }

    private fun rename(timer: Timer) = home.run {
        val field = EditText(home).apply { setText(timer.name); hint = getString(R.string.name); isSingleLine = true }
        val frame = column().apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field, wide()) }
        AlertDialog.Builder(home).setTitle(R.string.name).setView(frame).setPositiveButton(R.string.save) { _, _ -> now(timer.id) { it.copy(name = field.text.trim().take(40).toString()) } }.show()
        Unit
    }

    override fun tick(): Long {
        val now = System.currentTimeMillis()
        var runs = false
        for (timer in home.store.timers) {
            val (rest, ring) = rows[timer.id] ?: continue
            val left = timer.rest(now).coerceAtLeast(0)
            // The last second shows 0:01 and not 0:00.
            rest.text = ClockActivity.length(left + 999)
            ring.progress = (left.toFloat() / timer.length).coerceIn(0f, 1f)
            runs = runs || timer.end > 0
        }
        return if (runs) 250 else 60_000
    }
}

class WatchPage(private val home: ClockActivity) : ClockActivity.Page {
    private lateinit var digits: TextView
    private lateinit var ring: Ring
    private lateinit var lap: TextView
    private lateinit var list: LinearLayout
    private var watch = Watch()

    override fun build(): View = home.run {
        val page = column().apply { setPadding(dp(16), 0, dp(16), 0); gravity = Gravity.CENTER_HORIZONTAL }
        page.addView(heading(getString(R.string.watch)), wide())
        digits = text("", 60f).apply { gravity = Gravity.CENTER; typeface = android.graphics.Typeface.create("sans-serif-thin", android.graphics.Typeface.NORMAL); fontFeatureSettings = "tnum"; setPadding(0, dp(8), 0, dp(20)) }
        page.addView(digits, wide())
        ring = Ring(home, getColor(R.color.text)).apply {
            setOnClickListener {
                val now = System.currentTimeMillis()
                change(if (watch.start > 0) watch.copy(start = 0, sum = now - watch.start) else watch.copy(start = now - watch.sum, sum = 0))
            }
        }
        page.addView(ring, LinearLayout.LayoutParams(dp(132), dp(132)))
        val buttons = line()
        lap = button(R.string.lap) {
            if (watch.start > 0) {
                ring.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                change(watch.copy(laps = watch.laps + watch.time(System.currentTimeMillis())))
            } else change(Watch())
        }
        buttons.addView(lap, share())
        buttons.addView(button(R.string.send) {
            val all = Laps.split(watch.laps).mapIndexed { i, one -> "${i + 1}\t${fine(one)}\t${fine(watch.laps[i])}" }.joinToString("\n")
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, fine(watch.time(System.currentTimeMillis())) + "\n" + all), null))
        }, share(dp(12)))
        page.addView(buttons, wide(top = dp(24)))
        list = column()
        page.addView(ScrollView(home).apply { addView(list); isVerticalScrollBarEnabled = false }, wide(0, dp(12)).apply { weight = 1f })
        page
    }

    private fun change(new: Watch) {
        home.store.watch = new
        load()
        tick()
    }

    override fun load() {
        watch = home.store.watch
        val runs = watch.start > 0
        ring.look = if (runs) Ring.Look.STOP else Ring.Look.TAKE
        ring.contentDescription = home.getString(if (runs) R.string.pause else R.string.start)
        lap.text = home.getString(if (runs) R.string.lap else R.string.reset)
        list.removeAllViews()
        val parts = Laps.split(watch.laps)
        val (best, worst) = parts.minOrNull() to parts.maxOrNull()
        for (i in parts.indices.reversed()) home.run {
            val row = line().apply { minimumHeight = dp(44); setPadding(dp(8), 0, dp(8), 0) }
            row.addView(text("${i + 1}", 15f, R.color.muted), share())
            val mark = if (parts.size > 2 && parts[i] == best) R.string.fastest else if (parts.size > 2 && parts[i] == worst) R.string.slowest else null
            if (mark != null) row.addView(text(getString(mark), 13f, R.color.muted), ClockActivity.small().apply { marginEnd = dp(12) })
            row.addView(text(fine(parts[i]), 17f).apply { fontFeatureSettings = "tnum" }, ClockActivity.small())
            row.addView(text(fine(watch.laps[i]), 15f, R.color.muted).apply { fontFeatureSettings = "tnum"; gravity = Gravity.END }, share())
            list.addView(row, wide())
        }
    }

    override fun tick(): Long {
        val time = watch.time(System.currentTimeMillis())
        digits.text = fine(time)
        ring.progress = if (time == 0L) null else time % 60_000 / 60_000f
        // Every second picture of a screen with 60 pictures. More nobody reads, and it costs the battery.
        return if (watch.start > 0) 33 else 60_000
    }

    private fun fine(time: Long) = ClockActivity.length(time) + ",%02d".format(time / 10 % 100)
}

object Laps {
    /** From the whole times to the single laps. */
    fun split(laps: List<Long>): List<Long> = laps.mapIndexed { i, whole -> whole - if (i == 0) 0 else laps[i - 1] }
}
