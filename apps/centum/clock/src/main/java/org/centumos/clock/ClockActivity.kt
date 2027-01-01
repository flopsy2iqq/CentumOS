package org.centumos.clock

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import org.centumos.kit.ButtonRole
import org.centumos.kit.Tabs
import org.centumos.kit.dp
import org.centumos.kit.pressable
import org.centumos.kit.show
import java.time.LocalTime
import java.time.format.DateTimeFormatter

class ClockActivity : Activity() {
    val store by lazy { Store(this) }
    private val main = Handler(Looper.getMainLooper())
    private val pages by lazy { listOf(AlarmPage(this), WorldPage(this), TimerPage(this), WatchPage(this)) }
    private lateinit var tabs: Tabs

    /** One of the four pages. */
    interface Page {
        fun build(): View

        /** Called when the page comes to the front, and then again and again. Returns the milliseconds until the next time. */
        fun tick(): Long

        /** Something changed in the store. */
        fun load() = Unit
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val titles = listOf(R.string.alarms to R.drawable.ic_bell, R.string.world to R.drawable.ic_world, R.string.timers to R.drawable.ic_timer, R.string.watch to R.drawable.ic_watch)
        tabs = Tabs(this, titles.mapIndexed { i, (title, picture) -> Tabs.Page(title, picture) { pages[i].build() } }) { i ->
            store.settings.edit().putInt("tab", i).apply()
            pages[i].load()
            tick.run()
        }
        show(tabs.root)
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        // A new app, a restored copy or a stopped app: the plans of the phone are set again.
        Plan.all(this)
        open(intent, state?.getInt(TAB) ?: store.settings.getInt("tab", 0))
    }

    private fun open(intent: Intent, else_: Int) = tabs.go(
        when (intent.action) {
            AlarmClock.ACTION_SHOW_ALARMS -> 0
            AlarmClock.ACTION_SHOW_TIMERS -> 2
            else -> intent.getIntExtra(TAB, else_).coerceIn(0, 3)
        },
    )

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        open(intent, tabs.now)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt(TAB, tabs.now)
    }

    private val tick = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            if (tabs.now >= 0 && started) main.postDelayed(this, pages[tabs.now].tick())
        }
    }

    private var started = false

    override fun onStart() {
        super.onStart()
        started = true
        if (tabs.now >= 0) pages[tabs.now].load()
        Plan.showWatch(this, store.watch, false)
        RingService.listener = { if (tabs.now >= 0) pages[tabs.now].load() }
        tick.run()
    }

    override fun onStop() {
        started = false
        main.removeCallbacks(tick)
        RingService.listener = null
        Plan.showWatch(this, store.watch, true)
        super.onStop()
    }

    /** A page that scrolls under a round button for something new. */
    fun frame(page: View, title: Int, onAdd: () -> Unit) = FrameLayout(this).apply {
        addView(ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, 0, 0, dp(80))
            addView(page)
        }, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_plus)
            imageTintList = getColorStateList(R.color.page)
            scaleType = ImageView.ScaleType.CENTER
            background = pressable(getColor(R.color.text), 30)
            contentDescription = getString(title)
            accessibilityDelegate = ButtonRole
            setOnClickListener { onAdd() }
        }, FrameLayout.LayoutParams(dp(60), dp(60), android.view.Gravity.BOTTOM or android.view.Gravity.END).apply { setMargins(0, 0, dp(20), dp(10)) })
    }

    companion object {
        const val TAB = "tab"

        fun time(context: Context, hour: Int, minute: Int): String =
            LocalTime.of(hour, minute).format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a", context.resources.configuration.locales[0]))

        /** Hours only when there are any. */
        fun length(time: Long): String {
            val seconds = time / 1000
            return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
        }

        fun small() = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
    }
}
