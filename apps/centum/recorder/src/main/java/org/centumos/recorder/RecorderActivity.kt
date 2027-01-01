package org.centumos.recorder

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.Ring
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
import java.util.concurrent.Executors

/** The list of recordings and the button to make a new one. */
class RecorderActivity : Activity() {
    private val library by lazy { Library(this) }
    private val settings by lazy { Settings(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var recordings: List<Recording> = emptyList()
    private lateinit var list: ListView
    private lateinit var empty: TextView
    private lateinit var waves: Waves
    private lateinit var clock: TextView
    private lateinit var caption: TextView
    private lateinit var ring: Ring
    private lateinit var mark: ImageView
    private lateinit var pause: ImageView
    private var wasOn = false

    /** The time of the last mark, told for a moment instead of the format. */
    private var marked = -1L

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column()
        val head = FrameLayout(this)
        head.addView(text(getString(R.string.app_name), 28f, bold = true).apply {
            gravity = Gravity.CENTER
            isAccessibilityHeading = true
        }, FrameLayout.LayoutParams(MATCH_PARENT, dp(64)))
        head.addView(icon(R.drawable.ic_gear, R.string.settings, R.color.muted) { startActivity(Intent(this, SettingsActivity::class.java)) },
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(8) })
        root.addView(head, wide())

        val middle = FrameLayout(this)
        list = ListView(this).apply {
            adapter = items
            divider = null
            selector = getDrawable(android.R.color.transparent)
            clipToPadding = false
            setPadding(dp(16), 0, dp(16), dp(12))
            isVerticalScrollBarEnabled = false
        }
        middle.addView(list)
        empty = text(getString(R.string.empty), 16f, R.color.muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(40), 0, dp(40), 0)
            visibility = View.GONE
        }
        middle.addView(empty, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(middle, wide(0).apply { weight = 1f })
        root.addView(panel(), wide())
        show(root)
    }

    private fun panel() = column().apply {
        background = shape(getColor(R.color.card), 28)
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(12), dp(14), dp(12), dp(14))
        waves = Waves(this@RecorderActivity)
        addView(waves, wide(dp(110)))
        clock = text("0:00", 30f).apply {
            fontFeatureSettings = "tnum"
            gravity = Gravity.CENTER
        }
        addView(clock, wide())
        caption = text("", 13f, R.color.muted).apply { gravity = Gravity.CENTER }
        addView(caption, wide())
        val row = line().apply { gravity = Gravity.CENTER }
        mark = icon(R.drawable.ic_mark, R.string.mark) {
            RecordService.mark()
            marked = RecordService.now.time
            bind()
        }
        pause = icon(R.drawable.ic_pause, R.string.pause) { RecordService.order(RecordService.PAUSE) }
        ring = Ring(this@RecorderActivity, getColor(R.color.text)).apply {
            look = Ring.Look.RECORD
            setOnClickListener { press() }
        }
        row.addView(mark)
        row.addView(ring, LinearLayout.LayoutParams(dp(88), dp(88)).apply { setMargins(dp(36), 0, dp(36), 0) })
        row.addView(pause)
        addView(row, wide(top = dp(10)))
    }

    private fun press() {
        if (RecordService.now.on) return RecordService.order(RecordService.STOP)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        RecordService.record(this)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) press()
        else if (results.isNotEmpty()) Toast.makeText(this, R.string.no_permission, Toast.LENGTH_LONG).show()
    }

    private fun bind() {
        val now = RecordService.now
        clock.text = clock(now.time)
        clock.setTextColor(getColor(if (now.on && !now.paused) R.color.text else R.color.muted))
        ring.look = if (now.on) Ring.Look.STOP else Ring.Look.RECORD
        ring.progress = if (now.on) now.time % 60_000 / 60_000f else null
        ring.contentDescription = getString(if (now.on) R.string.stop else R.string.record)
        waves.visibility = if (now.on) View.VISIBLE else View.GONE
        clock.visibility = waves.visibility
        mark.visibility = if (now.on) View.VISIBLE else View.INVISIBLE
        pause.visibility = mark.visibility
        pause.setImageResource(if (now.paused) R.drawable.ic_play else R.drawable.ic_pause)
        pause.contentDescription = getString(if (now.paused) R.string.go_on else R.string.pause)
        caption.text = when {
            now.problem != null -> getString(R.string.problem, now.problem)
            now.on && marked >= 0 && now.time - marked < 2500 -> getString(R.string.marked, clock(marked))
            now.paused -> getString(R.string.paused)
            now.silent -> getString(R.string.silence)
            else -> listOf(
                settings.format.label, getString(R.string.kilohertz, if (settings.rate % 1000 == 0) "${settings.rate / 1000}" else "%.1f".format(settings.rate / 1000f)),
                getString(if (settings.channels == 2) R.string.stereo else R.string.mono),
            ).joinToString(", ")
        }
        if (now.on) {
            waves.show(RecordService.shape(), RecordService.marks())
            waves.to(now.time)
        }
        if (!now.on) marked = -1
        if (wasOn && !now.on) {
            // Another app asked for a sound and waits for it.
            if (now.last != null && intent.action == MediaStore.Audio.Media.RECORD_SOUND_ACTION) {
                setResult(RESULT_OK, Intent().setData(now.last).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                return finish()
            }
            load()
        }
        wasOn = now.on
    }

    private fun load() = worker.execute {
        val all = library.all()
        main.post {
            recordings = all
            items.notifyDataSetChanged()
            empty.visibility = if (all.isEmpty()) View.VISIBLE else View.GONE
        }
    }

    private val items = object : BaseAdapter() {
        override fun getCount() = recordings.size
        override fun getItem(i: Int) = recordings[i]
        override fun getItemId(i: Int) = i.toLong()

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val frame = old as? LinearLayout ?: column().apply {
                setPadding(0, 0, 0, dp(8))
                addView(line().apply {
                    minimumHeight = dp(64)
                    setPadding(dp(16), dp(8), dp(16), dp(8))
                    background = pressable(getColor(R.color.card), 18)
                    accessibilityDelegate = ButtonRole
                    addView(column().apply {
                        addView(text("", 16f).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE })
                        addView(text("", 13f, R.color.muted))
                    }, share())
                    addView(text("", 15f).apply { fontFeatureSettings = "tnum" }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginStart = dp(12) })
                })
            }
            val one = recordings[i]
            val row = frame.getChildAt(0) as LinearLayout
            val words = row.getChildAt(0) as LinearLayout
            (words.getChildAt(0) as TextView).text = one.title
            (words.getChildAt(1) as TextView).text = listOf(
                DateUtils.formatDateTime(this@RecorderActivity, one.date, if (DateUtils.isToday(one.date)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH),
                one.name.substringAfterLast('.').uppercase(), Formatter.formatShortFileSize(this@RecorderActivity, one.size),
            ).joinToString("  ·  ")
            (row.getChildAt(1) as TextView).text = clock(one.seconds * 1000L)
            row.setOnClickListener { startActivity(Intent(this@RecorderActivity, PlayerActivity::class.java).setData(one.uri)) }
            return frame
        }
    }

    override fun onResume() {
        super.onResume()
        RecordService.listener = ::bind
        bind()
        load()
        worker.execute {
            val saved = library.rescue(RecordService.now.uri)
            if (saved > 0) main.post {
                Toast.makeText(this, resources.getQuantityString(R.plurals.rescued, saved, saved), Toast.LENGTH_LONG).show()
                load()
            }
        }
        // Only the tile and the shortcut of this app can open this name, so no other app starts a recording.
        if (intent.component?.className == START && !RecordService.now.on) {
            setIntent(Intent(this, RecorderActivity::class.java))
            press()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onPause() {
        RecordService.listener = null
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        const val START = "org.centumos.recorder.Start"

        fun clock(time: Long): String {
            val seconds = time / 1000
            return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
        }
    }
}
