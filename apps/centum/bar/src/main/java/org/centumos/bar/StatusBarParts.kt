package org.centumos.bar

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.BatteryManager
import android.os.Handler
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.inspector.WindowInspector
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Date
import java.util.Locale

/** The battery line, the mark, the date and the brightness gesture of the status bar. */
class StatusBarParts(
    private val context: Context,
    private val own: Context,
    private val options: Options,
    private val main: Handler,
) {
    private var root: ViewGroup? = null
    private var clock: TextView? = null
    private var line: BatteryLine? = null
    private var mark: ImageView? = null
    private var date: TextView? = null
    private var end: View? = null
    private val added = ArrayList<View>()
    private var level = 100
    private var charging = false
    private var color = 0
    private var attempts = 0
    private val again = Runnable { safely(::refresh) }

    /** The icons turn dark over light apps. The clock already follows that, so the parts copy its colour. */
    private val follow = ViewTreeObserver.OnPreDrawListener {
        val now = clock?.currentTextColor ?: color
        if (now != color) paint(now)
        // SystemUI hides its own parts one by one on the lock screen. The mark and the date go together with the icons.
        val alpha = end?.let { if (it.visibility == View.VISIBLE) it.alpha else 0f } ?: 1f
        listOfNotNull(mark, date).forEach { if (it.alpha != alpha) it.alpha = alpha }
        if (clocks().any { it.visibility == View.VISIBLE } && clock?.visibility != View.VISIBLE) retry()
        true
    }

    /** SystemUI builds the status bar again after a change of theme or size. */
    private val lost = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) {
            attempts = 0
            retry()
        }
    }

    fun refresh() {
        stop()
        val bar = find()
        if (bar == null) {
            if (attempts++ < 20) main.postDelayed(again, 500)
            return
        }
        attempts = 0
        root = bar
        clock = clocks().let { all -> all.find { it.visibility == View.VISIBLE } ?: all.firstOrNull() }
        end = view(bar, "status_bar_end_side_content")
        bar.addOnAttachStateChangeListener(lost)
        addLine(bar)
        addDate()
        addMark(bar)
        if (options[Options.BRIGHTNESS] == 1) add(bar, BrightnessStrip(context, bar), FrameLayout.LayoutParams(MATCH, MATCH))
        if (added.isNotEmpty()) bar.viewTreeObserver.addOnPreDrawListener(follow)
        paint(clock?.currentTextColor ?: Color.WHITE)
        date()
    }

    fun stop() {
        main.removeCallbacks(again)
        root?.let {
            it.removeOnAttachStateChangeListener(lost)
            it.viewTreeObserver.removeOnPreDrawListener(follow)
        }
        added.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        added.clear()
        root = null
        clock = null
        line = null
        mark = null
        date = null
        end = null
    }

    fun battery(intent: Intent) {
        level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 100)
        charging = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        line?.show(level, lineColor())
    }

    fun date() {
        val pattern = when (options[Options.DATE]) {
            1 -> "dd.MM"
            2 -> "EE"
            3 -> "EE d"
            else -> return
        }
        val locale = Locale.getDefault()
        val order = if (pattern == "dd.MM") DateFormat.getBestDateTimePattern(locale, "ddMM") else pattern
        date?.text = DateFormat.format(order, Date())
    }

    private fun addLine(bar: ViewGroup) {
        val place = options[Options.BATTERY]
        if (place == 0) return
        val height = context.dp(options[Options.BATTERY_SIZE, 2].coerceIn(1, 6).toFloat()).toInt()
        line = BatteryLine(context, options[Options.BATTERY_FROM]).also {
            // The status bar keeps a distance to the edges of the screen. The line has to reach them.
            bar.clipToPadding = false
            add(bar, it, FrameLayout.LayoutParams(MATCH, height, if (place == 1) Gravity.TOP else Gravity.BOTTOM).apply {
                setMargins(-bar.paddingLeft, -bar.paddingTop, -bar.paddingRight, -bar.paddingBottom)
            })
        }
    }

    private fun addMark(bar: ViewGroup) {
        val place = options[Options.MARK]
        if (place == 0) return
        val size = ((clock?.textSize ?: context.dp(14f)) * 1.05f).toInt()
        val params = LinearLayout.LayoutParams(size, size).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginStart = context.dp(4f).toInt()
            marginEnd = context.dp(2f).toInt()
        }
        val image = ImageView(context).apply { setImageDrawable(own.getDrawable(R.drawable.mark)) }
        val left = view<ViewGroup>(bar, "status_bar_start_side_except_heads_up")
        if (place == 1) {
            val after = (date ?: clock)?.takeIf { it.parent === left }
            left?.let { add(it, image, params, if (after == null) 0 else it.indexOfChild(after) + 1) }
        } else {
            (end as? ViewGroup)?.let { add(it, image, params) }
        }
        mark = image
    }

    private fun addDate() {
        val beside = clock ?: return
        val parent = beside.parent as? ViewGroup ?: return
        if (options[Options.DATE] == 0) return
        val text = TextView(context).apply {
            typeface = beside.typeface
            setTextSize(TypedValue.COMPLEX_UNIT_PX, beside.textSize)
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            includeFontPadding = beside.includeFontPadding
        }
        add(parent, text, LinearLayout.LayoutParams(WRAP, MATCH).apply {
            marginStart = context.dp(4f).toInt()
            marginEnd = context.dp(2f).toInt()
        }, parent.indexOfChild(beside) + 1)
        date = text
    }

    private fun paint(now: Int) {
        color = now
        mark?.setColorFilter(now)
        date?.setTextColor(now)
        line?.show(level, lineColor())
    }

    private fun lineColor(): Int = when (options[Options.BATTERY_COLOR]) {
        1 -> context.accent()
        2 -> when {
            charging -> GREEN
            level <= 15 -> RED
            level <= 35 -> AMBER
            else -> color
        }
        else -> color
    }

    private fun add(parent: ViewGroup, view: View, params: ViewGroup.LayoutParams, index: Int = -1) {
        parent.addView(view, index, params)
        added += view
    }

    private fun retry() {
        main.removeCallbacks(again)
        main.postDelayed(again, 500)
    }

    private fun clocks(): List<TextView> {
        val bar = root ?: return emptyList()
        return listOf("clock", "clock_center", "clock_right").mapNotNull { view<TextView>(bar, it) }
    }

    private fun find(): ViewGroup? = WindowInspector.getGlobalWindowViews()
        .filter { "StatusBarWindowView" in it.javaClass.name }
        .firstNotNullOfOrNull { view<ViewGroup>(it, "status_bar") }

    private fun <T : View> view(inside: View, name: String): T? {
        val id = context.resources.getIdentifier(name, "id", context.packageName)
        return if (id == 0) null else inside.findViewById(id)
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        val GREEN = Color.rgb(0x5E, 0xB0, 0x6A)
        val AMBER = Color.rgb(0xE0, 0xA8, 0x3C)
        val RED = Color.rgb(0xE0, 0x5C, 0x4C)
    }
}
