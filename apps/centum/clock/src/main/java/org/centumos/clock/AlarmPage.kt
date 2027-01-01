package org.centumos.clock

import android.content.Intent
import android.media.AudioManager
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.DayOfWeek
import java.time.ZonedDateTime
import java.time.format.TextStyle

class AlarmPage(private val home: ClockActivity) : ClockActivity.Page {
    private lateinit var next: TextView
    private lateinit var note: TextView
    private lateinit var quiet: TextView
    private lateinit var list: LinearLayout

    override fun build(): View = home.run {
        val page = column().apply { setPadding(dp(16), 0, dp(16), 0) }
        next = text("", 34f).apply { gravity = Gravity.CENTER; setPadding(0, dp(28), 0, 0); typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL); isAccessibilityHeading = true }
        page.addView(next, wide())
        note = text("", 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(2), 0, dp(20)) }
        page.addView(note, wide())
        quiet = button(R.string.no_volume) {
            getSystemService(AudioManager::class.java).run { setStreamVolume(AudioManager.STREAM_ALARM, getStreamMaxVolume(AudioManager.STREAM_ALARM) * 3 / 4, AudioManager.FLAG_SHOW_UI) }
            tick()
        }.apply { setTextColor(getColor(R.color.warning)) }
        page.addView(quiet, wide().apply { bottomMargin = dp(10) })
        list = column()
        page.addView(list, wide())
        frame(page, R.string.new_alarm) { startActivity(Intent(home, AlarmActivity::class.java)) }
    }

    override fun tick(): Long {
        val now = ZonedDateTime.now()
        val soon = home.store.alarms.mapNotNull { alarm -> alarm.next(now)?.let { alarm to it } }.minByOrNull { it.second }
        if (soon == null) {
            next.text = home.getString(R.string.no_alarm)
            note.text = home.getString(R.string.no_alarm_note)
        } else {
            next.text = until(home, now, soon.second)
            note.text = home.getString(if (soon.first.later > 0) R.string.after_pause else R.string.rings_at, day(soon.second, now), ClockActivity.time(home, soon.second.hour, soon.second.minute))
        }
        quiet.visibility = if (home.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_ALARM) == 0) View.VISIBLE else View.GONE
        return 1000L * (60 - now.second)
    }

    override fun load() {
        list.removeAllViews()
        val now = ZonedDateTime.now()
        for (alarm in home.store.alarms.sortedBy { it.hour * 60 + it.minute }) list.addView(row(alarm, now), wide().apply { bottomMargin = home.dp(10) })
    }

    private fun row(alarm: Alarm, now: ZonedDateTime): View = home.run {
        val live = alarm.on || alarm.later > now.toInstant().toEpochMilli()
        val row = line().apply {
            background = pressable(getColor(R.color.card), 22)
            setPadding(dp(20), dp(12), dp(16), dp(14))
            accessibilityDelegate = ButtonRole
            setOnClickListener { startActivity(Intent(home, AlarmActivity::class.java).putExtra("id", alarm.id)) }
        }
        val words = column()
        words.addView(text(ClockActivity.time(home, alarm.hour, alarm.minute), 40f, if (live) R.color.text else R.color.muted).apply {
            typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL)
            fontFeatureSettings = "tnum"
        })
        val about = listOfNotNull(alarm.name.ifEmpty { null }, days(home, alarm)).joinToString("  ·  ")
        words.addView(text(about, 14f, R.color.muted))
        val skipped = alarm.on && alarm.days != 0 && alarm.skip > now.toInstant().toEpochMilli()
        if (live && (alarm.days != 0 || alarm.later > 0)) words.addView(text(getString(if (alarm.later > 0) R.string.end_pause else if (skipped) R.string.not_skip else R.string.skip), 14f, R.color.accent, bold = true).apply {
            gravity = Gravity.CENTER_VERTICAL
            minHeight = dp(40)
            accessibilityDelegate = ButtonRole
            setOnClickListener {
                change(
                    if (alarm.later > 0) alarm.copy(later = 0, on = alarm.on && alarm.days != 0)
                    else alarm.copy(skip = if (skipped) 0 else alarm.planned(ZonedDateTime.now()).toInstant().toEpochMilli()),
                )
            }
        })
        row.addView(words, share())
        row.addView(Switch(home).apply {
            isChecked = live
            contentDescription = ClockActivity.time(home, alarm.hour, alarm.minute)
            setOnCheckedChangeListener { _, on -> change(alarm.copy(on = on, later = 0, skip = 0)) }
        }, LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, dp(48)))
        row
    }

    private fun change(alarm: Alarm) {
        home.store.put(alarm)
        Plan.set(home, alarm)
        // The switch still moves while this runs.
        list.post { load(); tick() }
    }

    private fun day(then: ZonedDateTime, now: ZonedDateTime): String = when (then.toLocalDate().toEpochDay() - now.toLocalDate().toEpochDay()) {
        0L -> home.getString(R.string.today)
        1L -> home.getString(R.string.tomorrow)
        else -> then.dayOfWeek.getDisplayName(TextStyle.FULL, home.resources.configuration.locales[0])
    }

    companion object {
        fun until(context: android.content.Context, now: ZonedDateTime, then: ZonedDateTime): String {
            val (days, hours, minutes) = Alarm.until(now, then)
            return when {
                days > 0 -> context.getString(R.string.in_days, days, hours)
                hours > 0 -> context.getString(R.string.in_hours, hours, minutes)
                else -> context.getString(R.string.in_minutes, minutes)
            }
        }

        fun days(context: android.content.Context, alarm: Alarm): String = when (alarm.days) {
            0 -> context.getString(R.string.once)
            127 -> context.getString(R.string.every_day)
            31 -> context.getString(R.string.work_days)
            96 -> context.getString(R.string.weekend)
            else -> DayOfWeek.entries.filter { alarm.on(it.ordinal) }.joinToString(" ") { it.getDisplayName(TextStyle.SHORT, context.resources.configuration.locales[0]) }
        }
    }
}
