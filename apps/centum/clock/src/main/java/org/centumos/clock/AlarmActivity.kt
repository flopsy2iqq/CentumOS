package org.centumos.clock

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.os.Bundle
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.Dial
import org.centumos.kit.Rows
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.TextStyle

/** Sets one alarm. The time is turned in with two scales or typed after a tap on the digits. */
class AlarmActivity : Activity() {
    private val store by lazy { Store(this) }
    private lateinit var alarm: Alarm
    private lateinit var digits: TextView
    private lateinit var soon: TextView
    private lateinit var hours: Dial
    private lateinit var minutes: Dial
    private lateinit var name: EditText
    private lateinit var days: List<TextView>
    private lateinit var melody: TextView
    private var known = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val old = store.alarm(intent.getIntExtra("id", 0))
        known = old != null
        val start = LocalTime.now().plusHours(1)
        alarm = state?.getString("alarm")?.let { Alarm.of(org.json.JSONObject(it)) } ?: old ?: last().copy(id = 0, hour = start.hour, minute = 0, days = 0, on = true, name = "", skip = 0, later = 0)

        val root = column()
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(12)) }
        digits = text("", 76f).apply {
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.create("sans-serif-thin", android.graphics.Typeface.NORMAL)
            fontFeatureSettings = "tnum"
            setPadding(0, dp(20), 0, 0)
            background = pressable(0, 24)
            accessibilityDelegate = ButtonRole
            setOnClickListener {
                TimePickerDialog(this@AlarmActivity, { _, hour, minute -> change(alarm.copy(hour = hour, minute = minute)); turn() }, alarm.hour, alarm.minute, DateFormat.is24HourFormat(context)).show()
            }
        }
        page.addView(digits, wide())
        soon = text("", 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(12)) }
        page.addView(soon, wide())
        val scales = column().apply { background = shape(getColor(R.color.card), 22); setPadding(dp(8), dp(10), dp(8), dp(10)) }
        hours = Dial(this, getColor(R.color.text)).apply { contentDescription = getString(R.string.hours); onPick = { change(alarm.copy(hour = it)) } }
        minutes = Dial(this, getColor(R.color.text)).apply { contentDescription = getString(R.string.minutes); onPick = { change(alarm.copy(minute = it)) } }
        scales.addView(hours, wide(dp(68)))
        scales.addView(minutes, wide(dp(68)))
        page.addView(scales, wide())

        val week = line()
        val locale = resources.configuration.locales[0]
        days = DayOfWeek.entries.map { day ->
            text(day.getDisplayName(TextStyle.SHORT_STANDALONE, locale).replaceFirstChar { it.titlecase(locale) }, 14f, bold = true).apply {
                gravity = Gravity.CENTER
                minHeight = dp(48)
                contentDescription = day.getDisplayName(TextStyle.FULL_STANDALONE, locale)
                accessibilityDelegate = ButtonRole
                setOnClickListener { change(alarm.copy(days = alarm.days xor (1 shl day.ordinal))) }
                week.addView(this, share(if (day.ordinal == 0) 0 else dp(6)))
            }
        }
        page.addView(week, wide(top = dp(12)))
        name = EditText(this).apply {
            hint = getString(R.string.name)
            setText(alarm.name)
            isSingleLine = true
            textSize = 16f
            background = shape(getColor(R.color.card), 20)
            setPadding(dp(16), 0, dp(16), 0)
            setTextColor(getColor(R.color.text))
            setHintTextColor(getColor(R.color.muted))
        }
        page.addView(name, wide(dp(56), dp(12)))

        // The rows write into a store of their own, and only "Save" makes it count.
        val draft = getSharedPreferences("draft", MODE_PRIVATE)
        draft.edit().putInt("rise", alarm.rise).putInt("pause", alarm.pause).putBoolean("vibrate", alarm.vibrate).putBoolean("sum", alarm.sum).commit()
        Rows(this, draft) {
            change(alarm.copy(rise = draft.getInt("rise", 30), pause = draft.getInt("pause", 10), vibrate = draft.getBoolean("vibrate", true), sum = draft.getBoolean("sum", false)))
        }.apply {
            card {
                action(getString(R.string.melody), " ") { choose() }
                melody = ((view.getChildAt(0) as LinearLayout).getChildAt(0) as LinearLayout).let { (it.getChildAt(0) as LinearLayout).getChildAt(1) as TextView }
                choice("rise", 30, R.string.rise, listOf(0 to getString(R.string.at_once), 30 to getString(R.string.seconds, 30), 60 to getString(R.string.minutes_short, 1), 180 to getString(R.string.minutes_short, 3)), R.string.rise_note)
                choice("pause", 10, R.string.pause_length, listOf(5, 10, 15, 20).map { it to getString(R.string.minutes_short, it) })
                toggle("vibrate", true, R.string.vibrate)
                toggle("sum", false, R.string.sum, R.string.sum_note)
            }
            into(page)
        }
        root.addView(ScrollView(this).apply { addView(page); isVerticalScrollBarEnabled = false }, wide(0).apply { weight = 1f })
        val buttons = line().apply { setPadding(dp(16), dp(8), dp(16), dp(12)) }
        if (known) buttons.addView(button(R.string.delete) {
            Plan.drop(this, alarm)
            store.alarms = store.alarms.filter { it.id != alarm.id }
            finish()
        }, share())
        buttons.addView(button(R.string.save) { save() }.apply {
            background = pressable(getColor(R.color.text), 16)
            setTextColor(getColor(R.color.page))
        }, share(if (known) dp(12) else 0))
        root.addView(buttons, wide())
        show(root)
        root.isFocusableInTouchMode = true
        root.requestFocus()
        turn()
        change(alarm)
    }

    /** A new alarm sounds like the last one. */
    private fun last() = store.alarms.maxByOrNull { it.id } ?: Alarm(0)

    private fun turn() {
        hours.show(24, alarm.hour, 6) { getString(R.string.hour_is, it) }
        minutes.show(60, alarm.minute, 5) { getString(R.string.minute_is, it) }
    }

    private fun change(new: Alarm) {
        alarm = new
        digits.text = ClockActivity.time(this, new.hour, new.minute)
        val now = ZonedDateTime.now()
        soon.text = AlarmPage.until(this, now, new.copy(skip = 0).planned(now))
        days.forEachIndexed { i, cell ->
            cell.isSelected = new.on(i)
            cell.background = pressable(getColor(if (new.on(i)) R.color.text else R.color.card), 16)
            cell.setTextColor(getColor(if (new.on(i)) R.color.page else R.color.text))
        }
        melody.text = when (new.sound) {
            "" -> getString(R.string.own_melody)
            RingService.NO_SOUND -> getString(R.string.no_melody)
            else -> RingtoneManager.getRingtone(this, Uri.parse(new.sound))?.getTitle(this) ?: getString(R.string.own_melody)
        }
    }

    private fun save() {
        val id = if (known) alarm.id else store.newId()
        val done = alarm.copy(id = id, on = true, name = name.text.trim().take(60).toString(), skip = 0, later = 0, alone = 0)
        store.put(done)
        Plan.set(this, done)
        val now = ZonedDateTime.now()
        Toast.makeText(this, getString(R.string.will_ring, AlarmPage.until(this, now, done.planned(now))), Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun choose() {
        val now = alarm.sound
        android.app.AlertDialog.Builder(this).setTitle(R.string.melody).setItems(arrayOf(getString(R.string.own_melody), getString(R.string.from_phone), getString(R.string.from_file), getString(R.string.no_melody))) { _, i ->
            when (i) {
                0 -> change(alarm.copy(sound = ""))
                1 -> startActivityForResult(
                    Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                        .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, now.takeIf { it.startsWith("content") }?.let(Uri::parse)), PHONE,
                )
                2 -> startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), FILE)
                else -> change(alarm.copy(sound = RingService.NO_SOUND))
            }
        }.show()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (result != RESULT_OK) return
        val uri = if (request == PHONE) data?.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java) else data?.data
        if (uri == null) return
        // Without this the file is closed again after a restart.
        if (request == FILE) contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        change(alarm.copy(sound = uri.toString()))
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putString("alarm", alarm.copy(name = name.text.toString()).json().toString())
    }

    private companion object {
        const val PHONE = 1
        const val FILE = 2
    }
}

/** What other apps and assistants ask for: "wake me at seven", "ten minutes". */
class AskActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val store = Store(this)
        val words = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty().take(60)
        val quiet = intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false)
        when (intent.action) {
            AlarmClock.ACTION_SET_ALARM -> {
                val hour = intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1)
                if (hour !in 0..23) startActivity(Intent(this, AlarmActivity::class.java))
                else {
                    // Android counts the days from Sunday, which is 1.
                    val days = intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty().filter { it in 1..7 }.fold(0) { sum, day -> sum or (1 shl (day + 5) % 7) }
                    val alarm = Alarm(store.newId(), hour, intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).coerceIn(0, 59), days, name = words)
                    store.put(alarm)
                    Plan.set(this, alarm)
                    if (!quiet) startActivity(Intent(this, AlarmActivity::class.java).putExtra("id", alarm.id))
                    else Toast.makeText(this, getString(R.string.will_ring, AlarmPage.until(this, ZonedDateTime.now(), alarm.planned(ZonedDateTime.now()))), Toast.LENGTH_SHORT).show()
                }
            }
            AlarmClock.ACTION_SET_TIMER -> {
                val seconds = intent.getIntExtra(AlarmClock.EXTRA_LENGTH, 0)
                if (seconds in 1..86400) {
                    val timer = Timer(store.newId(), seconds * 1000L, words, System.currentTimeMillis() + seconds * 1000L)
                    store.put(timer)
                    Plan.set(this, timer)
                }
                if (!quiet || seconds !in 1..86400) startActivity(Intent(this, ClockActivity::class.java).putExtra(ClockActivity.TAB, 2))
            }
        }
        finish()
    }
}
