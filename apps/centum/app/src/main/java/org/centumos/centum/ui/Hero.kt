package org.centumos.centum.ui

import android.app.Activity
import android.graphics.Color
import android.view.View
import android.widget.LinearLayout
import org.centumos.centum.R
import org.centumos.centum.core.Battery
import org.centumos.centum.core.Phone
import org.centumos.kit.ButtonRole
import org.centumos.kit.Gauge
import org.centumos.kit.Scale
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.Duration

/** The state of the phone on top of the first page. Every part leads to its own page. */
class Hero(private val activity: Activity) {
    private val gauge = Gauge(activity).apply { accessibilityDelegate = ButtonRole; setOnClickListener { activity.startActivity(SectionActivity.intent(activity, "power")) } }
    private val lasts = activity.text("", 17f, bold = true)
    private val more = activity.text("", 13f, R.color.muted)
    private val memory = Scale(activity)
    private val storage = Scale(activity)
    private val memoryText = activity.text("", 13f, R.color.muted)
    private val storageText = activity.text("", 13f, R.color.muted)

    val view: View = activity.line().apply {
        background = activity.shape(activity.getColor(R.color.card), 24)
        setPadding(activity.dp(16), activity.dp(16), activity.dp(16), activity.dp(16))
        addView(activity.column().apply {
            addView(part(lasts, more) { activity.startActivity(SectionActivity.intent(activity, "power")) })
            addView(part(storageText, storage) { activity.open(Places.all.first { it.id == "storage" }) }, wide(top = activity.dp(8)))
            addView(part(memoryText, memory) { activity.open(Places.all.first { it.id == "load" }) }, wide(top = activity.dp(8)))
        }, share())
        addView(gauge, LinearLayout.LayoutParams(activity.dp(132), activity.dp(132)).apply { marginStart = activity.dp(16) })
    }

    private fun part(first: View, second: View, act: () -> Unit) = activity.column().apply {
        background = activity.pressable(Color.TRANSPARENT, 12)
        accessibilityDelegate = ButtonRole
        addView(first, wide())
        addView(second, wide(top = activity.dp(3)))
        setOnClickListener { act() }
    }

    fun show(phone: Phone) {
        memory.value = phone.memoryUsed.toFloat() / phone.memory
        storage.value = phone.storageUsed.toFloat() / phone.storage
        memoryText.text = activity.getString(R.string.hero_memory, gigabytes(phone.memoryUsed, 1_073_741_824), gigabytes(phone.memory, 1_073_741_824))
        storageText.text = activity.getString(R.string.hero_storage, gigabytes(phone.storageUsed, 1_000_000_000), gigabytes(phone.storage, 1_000_000_000))
    }

    fun show(battery: Battery) {
        gauge.value = battery.percent / 100f
        gauge.number = battery.percent.toString()
        gauge.note = activity.getString(if (battery.charging) R.string.charging_short else R.string.percent_word)
        gauge.ink = activity.getColor(if (battery.percent <= 15 && !battery.charging) R.color.red else R.color.text)
        gauge.contentDescription = activity.getString(R.string.hero_battery, battery.percent)
        lasts.text = remaining(activity, battery)
        more.text = flow(activity, battery)
    }

    companion object {
        private fun gigabytes(bytes: Long, unit: Long) = (bytes.toDouble() / unit).let { if (it < 10) "%.1f".format(it) else "%.0f".format(it) }

        fun remaining(activity: Activity, battery: Battery): String {
            val time = battery.left?.takeIf { it > Duration.ofMinutes(1) }?.let { if (it.toHours() > 0) activity.getString(R.string.hours_minutes, it.toHours().toInt(), it.toMinutesPart()) else activity.getString(R.string.only_minutes, it.toMinutes().toInt()) }
            return when {
                battery.charging && time != null -> activity.getString(R.string.until_full, time)
                battery.charging -> activity.getString(R.string.charges)
                battery.plugged -> activity.getString(R.string.plugged)
                time != null -> activity.getString(R.string.lasts, time)
                else -> activity.getString(R.string.on_battery)
            }
        }

        fun flow(activity: Activity, battery: Battery): String = listOfNotNull(
            battery.current?.let { activity.getString(R.string.milliamperes, it) }, activity.getString(R.string.degrees, "%.1f".format(battery.heat)),
        ).joinToString("  ·  ")
    }
}
