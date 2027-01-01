package org.centumos.centum.ui

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.SeekBar
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Battery
import org.centumos.centum.core.Drain
import org.centumos.centum.core.Phone
import org.centumos.kit.ButtonRole
import org.centumos.kit.Gauge
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt

/** A slider with its name and its value, which acts while the finger moves. */
fun Activity.slider(title: Int, most: Int, now: Int, word: (Int) -> String, act: (Int, Boolean) -> Unit): View {
    val page = column().apply { setPadding(dp(16), dp(10), dp(16), dp(4)) }
    val head = line()
    val value = text(word(now), 14f, R.color.muted)
    head.addView(text(getString(title), 16f), share())
    head.addView(value)
    page.addView(head, wide())
    page.addView(SeekBar(this).apply {
        max = most
        progress = now
        contentDescription = getString(title)
        setPadding(dp(12), 0, dp(12), 0)
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, at: Int, byUser: Boolean) {
                value.text = word(at)
                if (byUser) act(at, !bar.isPressed)
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = act(bar.progress, true)
        })
    }, wide(dp(40)))
    return page
}

/** A bar with a few words, one of them chosen. */
fun Activity.segments(words: List<String>, chosen: Int, act: (Int) -> Unit): View {
    val bar = line().apply { background = shape(getColor(R.color.track), 12) }
    val cells = words.map { word -> text(word, 14f).apply { gravity = Gravity.CENTER; minHeight = dp(44); setPadding(dp(4), 0, dp(4), 0); accessibilityDelegate = ButtonRole } }
    fun paint(now: Int) = cells.forEachIndexed { i, cell ->
        cell.isSelected = i == now
        cell.background = pressable(if (i == now) getColor(R.color.accent) else Color.TRANSPARENT, 12)
        cell.setTextColor(getColor(if (i == now) R.color.on_accent else R.color.text))
    }
    cells.forEachIndexed { i, cell -> cell.setOnClickListener { paint(i); act(i) }; bar.addView(cell, share()) }
    paint(chosen)
    return bar
}

/** How loud everything is, and with what the phone rings. */
class Volumes(private val activity: Activity) {
    private val sounds = activity.getSystemService(AudioManager::class.java)
    private val streams = listOf(
        AudioManager.STREAM_MUSIC to R.string.v_music, AudioManager.STREAM_RING to R.string.v_ring, AudioManager.STREAM_NOTIFICATION to R.string.v_note,
        AudioManager.STREAM_ALARM to R.string.v_alarm, AudioManager.STREAM_VOICE_CALL to R.string.v_call,
    )
    private val tones = listOf(RingtoneManager.TYPE_RINGTONE to R.string.tone_ring, RingtoneManager.TYPE_NOTIFICATION to R.string.tone_note, RingtoneManager.TYPE_ALARM to R.string.tone_alarm)
    private val names = HashMap<Int, Link>()
    private val slot = activity.column()
    val view: View = slot

    init { fill() }

    private fun fill() {
        slot.removeAllViews()
        val modes = listOf(AudioManager.RINGER_MODE_NORMAL, AudioManager.RINGER_MODE_VIBRATE, AudioManager.RINGER_MODE_SILENT)
        val card = activity.card(activity.column().apply {
            setPadding(activity.dp(12), activity.dp(12), activity.dp(12), activity.dp(4))
            addView(activity.segments(modes.map { activity.getString(mode(it)) }, modes.indexOf(sounds.ringerMode)) { i -> allow { sounds.ringerMode = modes[i] } }, wide())
        })
        for ((stream, name) in streams) {
            val (least, most) = sounds.getStreamMinVolume(stream) to sounds.getStreamMaxVolume(stream)
            card.addView(activity.slider(name, most - least, sounds.getStreamVolume(stream) - least, { "${(it + least) * 100 / most}%" }) { at, end ->
                // The sample sounds once, when the finger lets go.
                allow { sounds.setStreamVolume(stream, at + least, if (end && stream != AudioManager.STREAM_MUSIC && stream != AudioManager.STREAM_VOICE_CALL) AudioManager.FLAG_PLAY_SOUND else 0) }
            }, wide())
        }
        slot.addView(card, wide())
        slot.addView(activity.card(*tones.map { (type, name) ->
            activity.link(0, activity.getString(name)) { pick(type) }.also { names[type] = it }.view
        }.toTypedArray()), wide(top = activity.dp(12)))
        tellNames()
    }

    private fun tellNames() = names.forEach { (type, link) ->
        activity.centum.background({
            val uri = RingtoneManager.getActualDefaultRingtoneUri(activity, type)
            if (uri == null) activity.getString(R.string.tone_none) else runCatching { RingtoneManager.getRingtone(activity, uri).getTitle(activity) }.getOrDefault("")
        }) { link.tell(it) }
    }

    /** "Do not disturb" belongs to the sound mode, and Android asks for a right to change it. */
    private fun allow(act: () -> Unit) {
        try {
            act()
        } catch (e: SecurityException) {
            Log.i("Centum", "No right to change the sound mode", e)
            if (!activity.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) activity.open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
    }

    private fun pick(type: Int) = activity.startActivityForResult(
        Intent(RingtoneManager.ACTION_RINGTONE_PICKER).putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, type).putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false).putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, RingtoneManager.getActualDefaultRingtoneUri(activity, type)), type,
    )

    fun picked(type: Int, data: Intent) {
        val uri = data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        try {
            RingtoneManager.setActualDefaultRingtoneUri(activity, type, uri)
        } catch (e: SecurityException) {
            Toast.makeText(activity, activity.getString(R.string.failed, e.message), Toast.LENGTH_LONG).show()
        }
        tellNames()
    }

    companion object {
        fun mode(mode: Int) = when (mode) { AudioManager.RINGER_MODE_SILENT -> R.string.m_silent; AudioManager.RINGER_MODE_VIBRATE -> R.string.m_vibrate; else -> R.string.m_sound }
    }
}

/** The brightness. Eyes count in steps of the same ratio, so the slider does the same. */
object Brightness {
    fun toLight(slider: Int): Int = (exp(slider / 100.0 * ln(255.0))).roundToInt().coerceIn(1, 255)
    fun toSlider(light: Int): Int = (ln(light.coerceIn(1, 255).toDouble()) / ln(255.0) * 100).roundToInt()

    fun view(activity: Activity): View {
        val now = Settings.System.getInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        return activity.card(activity.slider(R.string.brightness, 100, toSlider(now), { "$it%" }) { at, _ ->
            if (Settings.System.canWrite(activity)) Settings.System.putInt(activity.contentResolver, Settings.System.SCREEN_BRIGHTNESS, toLight(at))
        })
    }
}

/** The battery now: a ring, the current as a line over the last two minutes, and who took the most since the last charge. */
class BatteryNow(private val activity: Activity) {
    private val gauge = Gauge(activity)
    private val lasts = activity.text("", 18f, bold = true).apply { gravity = Gravity.CENTER }
    private val numbers = activity.text("", 14f, R.color.muted).apply { gravity = Gravity.CENTER }
    private val flow = Flow(activity)
    private val eaters = activity.column()
    private var running = false

    val view: View = activity.column().apply {
        val card = activity.column().apply {
            background = activity.shape(activity.getColor(R.color.card), 24)
            setPadding(activity.dp(16), activity.dp(20), activity.dp(16), activity.dp(16))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        card.addView(gauge, android.widget.LinearLayout.LayoutParams(activity.dp(176), activity.dp(176)))
        card.addView(lasts, wide(top = activity.dp(12)))
        card.addView(numbers, wide(top = activity.dp(2)))
        card.addView(flow, wide(activity.dp(72), activity.dp(12)))
        addView(card, wide())
        addView(eaters, wide())
        eaters.addView(activity.button(R.string.who_eats, ::measure), wide(top = activity.dp(12)))
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            activity.centum.background({ Phone.battery(activity) }) { show(it) }
            view.postDelayed(this, 1500)
        }
    }

    fun start() { running = true; tick.run() }
    fun stop() { running = false; view.removeCallbacks(tick) }

    private fun show(battery: Battery) {
        gauge.value = battery.percent / 100f
        gauge.number = battery.percent.toString()
        gauge.note = activity.getString(if (battery.charging) R.string.charging_short else R.string.percent_word)
        gauge.ink = activity.getColor(if (battery.percent <= 15 && !battery.charging) R.color.red else R.color.text)
        lasts.text = Hero.remaining(activity, battery)
        val watts = battery.current?.let { activity.getString(R.string.watts, "%.1f".format(it / 1000f * battery.volts)) }
        numbers.text = listOfNotNull(Hero.flow(activity, battery), watts, activity.getString(R.string.volts, "%.2f".format(battery.volts))).joinToString("  ·  ")
        battery.current?.let(flow::add)
    }

    private fun measure() {
        eaters.removeAllViews()
        eaters.addView(activity.small(R.string.who_eats))
        val wait = activity.card(activity.link(0, activity.getString(R.string.measuring_long)).view)
        eaters.addView(wait, wide())
        activity.centum.background({ Drain.read().take(10) }) { list ->
            eaters.removeView(wait)
            val most = list.sumOf { it.second.toDouble() }.coerceAtLeast(0.1)
            val rows = list.map { (uid, amount) ->
                val name = activity.packageManager.getPackagesForUid(uid)?.singleOrNull()
                val label = name?.let { runCatching { activity.packageManager.getApplicationInfo(it, 0).loadLabel(activity.packageManager).toString() }.getOrNull() }
                activity.link(0, label ?: (if (uid < 10_000) activity.getString(R.string.system_part, activity.packageManager.getNameForUid(uid) ?: "$uid") else name ?: "UID $uid"), end = activity.getString(R.string.milliampere_hours, amount.roundToInt().coerceAtLeast(1), (amount * 100 / most).roundToInt()),
                    act = name?.takeIf { uid >= 10_000 }?.let { app -> { activity.startActivity(AppActivity.intent(activity, app)) } }).view
            }.ifEmpty { listOf(activity.link(0, activity.getString(R.string.unknown)).view) }
            eaters.addView(activity.card(*rows.toTypedArray()), wide())
        }
    }

    /** The current of the last two minutes. The middle line is zero: above it the battery fills. */
    private class Flow(context: Context) : View(context) {
        private val values = ArrayDeque<Int>()
        private val density = resources.displayMetrics.density
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND }
        private val path = Path()

        fun add(value: Int) {
            values += value
            if (values.size > 80) values.removeFirst()
            contentDescription = "$value"
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            val (low, high) = minOf(values.minOrNull() ?: 0, 0) to maxOf(values.maxOrNull() ?: 0, 0)
            val room = (high - low).coerceAtLeast(100).toFloat()
            fun y(value: Int) = height - 4 * density - (value - low) / room * (height - 8 * density)
            line.color = context.getColor(R.color.divider)
            line.strokeWidth = density
            canvas.drawLine(0f, y(0), width.toFloat(), y(0), line)
            if (values.size < 2) return
            path.reset()
            val step = width / 79f
            values.forEachIndexed { i, value -> val x = width - (values.size - 1 - i) * step; if (i == 0) path.moveTo(x, y(value)) else path.lineTo(x, y(value)) }
            line.color = context.getColor(R.color.text)
            line.strokeWidth = 1.8f * density
            canvas.drawPath(path, line)
        }
    }
}
