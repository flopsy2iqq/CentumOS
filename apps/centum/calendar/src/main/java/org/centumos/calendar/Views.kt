package org.centumos.calendar

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.animation.PathInterpolator
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs

/** Pages that a finger pushes to the left and to the right. */
abstract class Sliding(context: Context) : View(context) {
    protected val density = resources.displayMetrics.density
    protected val ink = context.getColor(R.color.text)
    protected val muted = context.getColor(R.color.muted)
    protected val card = context.getColor(R.color.card)
    protected val page = context.getColor(R.color.page)
    protected var shift = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var way = 0
    private var running: ValueAnimator? = null
    private var tracker: VelocityTracker? = null

    protected fun font(name: String): Typeface = Typeface.create(name, Typeface.NORMAL)
    protected abstract fun step(way: Int)
    protected abstract fun tap(x: Float, y: Float)
    protected open fun hold(x: Float, y: Float) = Unit
    protected open fun drag(event: MotionEvent) = Unit

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent) = true
        override fun onSingleTapUp(event: MotionEvent): Boolean { performClick(); tap(event.x, event.y); return true }
        override fun onLongPress(event: MotionEvent) { if (way == 0) { performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); hold(event.x, event.y) } }
    })

    override fun onTouchEvent(event: MotionEvent): Boolean {
        taps.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                running?.end()
                downX = event.x
                downY = event.y
                way = 0
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
            }
            MotionEvent.ACTION_MOVE -> {
                if (way == 0 && abs(event.x - downX) > slop && abs(event.x - downX) > abs(event.y - downY)) { way = 1; parent?.requestDisallowInterceptTouchEvent(true) }
                else if (way == 0 && abs(event.y - downY) > slop) way = 2
                if (way == 1) { shift = event.x - downX; invalidate() }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (way == 1) {
                tracker?.computeCurrentVelocity(1000)
                val speed = tracker?.xVelocity ?: 0f
                val go = if (event.actionMasked == MotionEvent.ACTION_CANCEL) 0 else if (shift < -width / 3f || speed < -600 * density) 1 else if (shift > width / 3f || speed > 600 * density) -1 else 0
                slide(go)
            }
        }
        tracker?.addMovement(event)
        if (way != 1) drag(event)
        return true
    }

    fun slide(way: Int) {
        running?.end()
        running = ValueAnimator.ofFloat(shift, -way * width.toFloat()).apply {
            duration = 240
            interpolator = PathInterpolator(0.2f, 0.7f, 0.1f, 1f)
            addUpdateListener { shift = it.animatedValue as Float; invalidate() }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    shift = 0f
                    if (way != 0) step(way)
                    invalidate()
                }
            })
            start()
        }
    }

    override fun performClick() = super.performClick()

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> step(1)
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> step(-1)
            else -> return super.performAccessibilityAction(action, arguments)
        }
        return true
    }
}

/** A month. Every event is a thin line in the colour of its calendar, and a long event is one line over all its days. */
class MonthView(context: Context, private val start: DayOfWeek) : Sliding(context) {
    var onDay: (LocalDate) -> Unit = {}
    var onMonth: (YearMonth) -> Unit = {}
    var onHold: (LocalDate) -> Unit = {}
    var month: YearMonth = YearMonth.now()
        private set
    var chosen: LocalDate = LocalDate.now()
        private set
    private val zone = ZoneId.systemDefault()
    private var bars: Map<LocalDate, List<Grid.Bar>> = emptyMap()
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 16 * density; fontFeatureSettings = "tnum" }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textAlign = Paint.Align.CENTER; textSize = 12 * density }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 2.4f * density }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val plain = font("sans-serif")
    private val strong = font("sans-serif-medium")
    private val names = List(7) { start.plus(it.toLong()) }
    private val head get() = 26 * density
    private val cell get() = (height - head) / 6

    fun show(events: List<Event>) {
        bars = generateSequence(Grid.month(month.minusMonths(1), start)[0]) { it.plusWeeks(1) }.take(18).associateWith { Grid.lanes(events, it, 7, zone) }
        invalidate()
    }

    fun go(day: LocalDate) {
        chosen = day
        val new = YearMonth.from(day)
        if (new != month) { month = new; onMonth(month) }
        contentDescription = "${day.dayOfMonth} ${month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())}"
        onDay(day)
        invalidate()
    }

    override fun step(way: Int) = month.plusMonths(way.toLong()).let { new -> go(if (new == YearMonth.now()) LocalDate.now() else new.atDay(1)) }

    override fun onDraw(canvas: Canvas) {
        for (k in -1..1) {
            val x = k * width + shift
            if (x > -width && x < width) draw(canvas, month.plusMonths(k.toLong()), x)
        }
    }

    private fun draw(canvas: Canvas, which: YearMonth, x: Float) {
        val wide = width / 7f
        val today = LocalDate.now()
        for (i in 0 until 7) canvas.drawText(names[i].getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()), x + wide * (i + 0.5f), 15 * density, small)
        val days = Grid.month(which, start)
        for ((i, day) in days.withIndex()) {
            val (cx, top) = x + wide * (i % 7 + 0.5f) to head + cell * (i / 7)
            val inside = YearMonth.from(day) == which
            val cy = top + 15 * density
            if (day == chosen && inside) { fill.color = ink; canvas.drawCircle(cx, cy, 15 * density, fill) }
            else if (day == today) { fill.color = card; canvas.drawCircle(cx, cy, 15 * density, fill) }
            number.color = if (day == chosen && inside) page else if (day.dayOfWeek >= DayOfWeek.SATURDAY) muted else ink
            number.alpha = if (inside) 255 else 70
            number.typeface = if (day == today || day == chosen) strong else plain
            canvas.drawText(day.dayOfMonth.toString(), cx, cy + 5.6f * density, number)
        }
        val lanes = ((cell - 34 * density) / (5 * density)).toInt().coerceIn(1, 4)
        for (week in 0 until 6) for (bar in bars[days[week * 7]].orEmpty()) {
            val y = head + cell * week + 35 * density + bar.lane * 5 * density
            if (bar.lane >= lanes) continue
            line.color = bar.event.color
            line.alpha = if (bar.event.declined) 90 else 255
            // A short event is a short line, so that a day with five of them still looks quiet.
            val (a, b) = if (bar.from == bar.to && !bar.event.allDay) wide * (bar.from + 0.5f) - 6 * density to wide * (bar.from + 0.5f) + 6 * density else wide * bar.from + 7 * density to wide * (bar.to + 1) - 7 * density
            canvas.drawLine(x + a, y, x + b, y, line)
        }
    }

    private fun day(x: Float, y: Float) = if (y < head) null else Grid.month(month, start)[((y - head) / cell).toInt().coerceIn(0, 5) * 7 + (x / width * 7).toInt().coerceIn(0, 6)]
    override fun tap(x: Float, y: Float) { day(x, y)?.let(::go) }
    override fun hold(x: Float, y: Float) { day(x, y)?.let { go(it); onHold(it) } }
}

/** One, three or seven days with their hours. */
class WeekView(context: Context, private val start: DayOfWeek) : Sliding(context) {
    var onEvent: (Event) -> Unit = {}
    var onEmpty: (LocalDate, LocalTime) -> Unit = { _, _ -> }
    var onMove: (LocalDate) -> Unit = {}
    var days = 3
        set(value) { field = value; from(first); invalidate() }
    var first: LocalDate = LocalDate.now()
        private set
    private val zone = ZoneId.systemDefault()
    private var events: List<Event> = emptyList()
    private val hour = 52 * density
    private val left = 44 * density
    private var y = 7.5f * 52 * density
    private val scroller = android.widget.OverScroller(context)
    private val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = muted; textSize = 12 * this@WeekView.density; fontFeatureSettings = "tnum" }
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; textSize = 13 * this@WeekView.density; typeface = font("sans-serif-medium") }
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; textSize = 18 * density; typeface = font("sans-serif-medium"); fontFeatureSettings = "tnum" }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private val head get() = 52 * density + (if (whole == 0) 0f else whole * 20 * density + 6 * density)
    private var whole = 0
    private val colors = HashMap<Int, Int>()

    fun from(day: LocalDate) {
        first = if (days == 7) Grid.week(day, start) else day
        onMove(first)
        invalidate()
    }

    fun show(new: List<Event>) {
        events = new
        whole = Grid.lanes(new.filter { it.allDay }, first, days, zone).maxOfOrNull { it.lane + 1 }?.coerceAtMost(3) ?: 0
        invalidate()
    }

    override fun step(way: Int) = from(first.plusDays(way.toLong() * days))

    private fun most() = (24 * hour - (height - head) + 12 * density).coerceAtLeast(0f)

    /** A quiet shade of the colour of the calendar, on which letters can be read. */
    private fun shade(color: Int) = colors.getOrPut(color) {
        fun mix(k: Int) = ((color shr k and 255) * 0.24f + (card shr k and 255) * 0.76f).toInt() shl k
        Color.BLACK or mix(16) or mix(8) or mix(0)
    }

    override fun onDraw(canvas: Canvas) {
        y = y.coerceIn(0f, most())
        canvas.save()
        canvas.clipRect(0f, head, width.toFloat(), height.toFloat())
        line.strokeWidth = density * 0.8f
        for (h in 0..24) {
            val at = head + 6 * density + h * hour - y
            line.color = context.getColor(R.color.divider)
            canvas.drawLine(left, at, width.toFloat(), at, line)
            if (h in 1..23) canvas.drawText("$h:00", 8 * density, at + 4 * density, small)
        }
        canvas.clipRect(left, head, width.toFloat(), height.toFloat())
        for (k in -1..1) { val x = k * (width - left) + shift * (width - left) / width; if (abs(x) < width) hours(canvas, first.plusDays(k.toLong() * days), left + x) }
        canvas.restore()
        canvas.save()
        canvas.clipRect(left, 0f, width.toFloat(), head)
        for (k in -1..1) { val x = k * (width - left) + shift * (width - left) / width; if (abs(x) < width) heads(canvas, first.plusDays(k.toLong() * days), left + x) }
        canvas.restore()
    }

    private fun heads(canvas: Canvas, from: LocalDate, x: Float) {
        val wide = (width - left) / days
        for (i in 0 until days) {
            val day = from.plusDays(i.toLong())
            val cx = x + wide * (i + 0.5f)
            small.textAlign = Paint.Align.CENTER
            canvas.drawText(day.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()), cx, 14 * density, small)
            small.textAlign = Paint.Align.LEFT
            val today = day == LocalDate.now()
            if (today) { fill.color = ink; canvas.drawCircle(cx, 32 * density, 15 * density, fill) }
            number.color = if (today) page else ink
            canvas.drawText(day.dayOfMonth.toString(), cx, 38.5f * density, number)
        }
        for (bar in Grid.lanes(events.filter { it.allDay }, from, days, zone)) if (bar.lane < 3) {
            box.set(x + wide * bar.from + 2 * density, 52 * density + bar.lane * 20 * density, x + wide * (bar.to + 1) - 2 * density, 52 * density + bar.lane * 20 * density + 18 * density)
            fill.color = shade(bar.event.color)
            canvas.drawRoundRect(box, 6 * density, 6 * density, fill)
            words.alpha = if (bar.event.declined) 110 else 255
            canvas.drawText(TextUtils.ellipsize(bar.event.title, words, box.width() - 10 * density, TextUtils.TruncateAt.END).toString(), box.left + 6 * density, box.top + 13.4f * density, words)
        }
    }

    private fun place(one: Grid.Box, x: Float, wide: Float) {
        val part = (wide - 4 * density) / one.columns
        box.set(x + 2 * density + part * one.column, head + 6 * density + one.from / 60f * hour - y + density, x + 2 * density + part * (one.column + 1) - 2 * density, head + 6 * density + one.to / 60f * hour - y - density)
    }

    private fun hours(canvas: Canvas, from: LocalDate, x: Float) {
        val wide = (width - left) / days
        for (i in 0 until days) {
            val day = from.plusDays(i.toLong())
            for (one in Grid.boxes(events, day, zone)) {
                place(one, x + wide * i, wide)
                fill.color = shade(one.event.color)
                canvas.drawRoundRect(box, 7 * density, 7 * density, fill)
                line.color = one.event.color
                line.strokeWidth = 2.6f * density
                canvas.drawLine(box.left + 4 * density, box.top + 5 * density, box.left + 4 * density, box.bottom - 5 * density, line)
                canvas.save()
                canvas.clipRect(box)
                words.alpha = if (one.event.declined) 110 else 255
                // As many lines as there is room for.
                val room = box.width() - 13 * density
                // A word that is a little too long gets smaller and does not break.
                val longest = one.event.title.split(' ').maxOf { words.measureText(it) }
                words.textSize *= (room / longest.coerceAtLeast(1f)).coerceIn(0.75f, 1f)
                var rest: CharSequence = one.event.title
                var at = box.top + 15 * density
                while (rest.isNotEmpty() && room > 8 * density) {
                    val last = at + 16 * density > box.bottom
                    val n = if (last) rest.length else words.breakText(rest, 0, rest.length, true, room, null).let { n -> if (n < rest.length) rest.toString().lastIndexOf(' ', n).takeIf { it > 0 } ?: n else n }.coerceAtLeast(1)
                    canvas.drawText(if (last) TextUtils.ellipsize(rest, words, room, TextUtils.TruncateAt.END).toString() else rest.substring(0, n), box.left + 10 * density, at, words)
                    if (last) break
                    rest = rest.substring(n).trim()
                    at += 16 * density
                }
                words.textSize = 13 * density
                canvas.restore()
            }
            if (day == LocalDate.now()) {
                val at = head + 6 * density + LocalTime.now().toSecondOfDay() / 3600f * hour - y
                line.color = context.getColor(R.color.red)
                line.strokeWidth = 1.6f * density
                canvas.drawLine(x + wide * i, at, x + wide * (i + 1), at, line)
            }
        }
    }

    private fun under(x: Float, y: Float): Event? {
        val wide = (width - left) / days
        val i = ((x - left) / wide).toInt()
        if (x < left || i !in 0 until days) return null
        if (y < head) return Grid.lanes(events.filter { it.allDay }, first, days, zone).find { i in it.from..it.to && it.lane == ((y - 52 * density) / (20 * density)).toInt() && y > 52 * density }?.event
        return Grid.boxes(events, first.plusDays(i.toLong()), zone).find { place(it, left + wide * i, wide); box.contains(x, y) }?.event
    }

    override fun tap(x: Float, y: Float) { under(x, y)?.let(onEvent) }

    override fun hold(x: Float, y: Float) {
        if (x < left || y < head || under(x, y) != null) return
        val half = ((y - head - 6 * density + this.y) / hour * 2).toInt().coerceIn(0, 47)
        onEmpty(first.plusDays(((x - left) / ((width - left) / days)).toLong()), LocalTime.of(half / 2, half % 2 * 30))
    }

    private var last = 0f
    private var tracker: VelocityTracker? = null

    override fun drag(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { scroller.forceFinished(true); last = event.y; tracker?.recycle(); tracker = VelocityTracker.obtain() }
            MotionEvent.ACTION_MOVE -> { y = (y + last - event.y).coerceIn(0f, most()); last = event.y; invalidate() }
            MotionEvent.ACTION_UP -> {
                tracker?.computeCurrentVelocity(1000)
                scroller.fling(0, y.toInt(), 0, -(tracker?.yVelocity ?: 0f).toInt(), 0, 0, 0, most().toInt())
                postInvalidateOnAnimation()
            }
        }
        tracker?.addMovement(event)
    }

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        y = scroller.currY.toFloat()
        postInvalidateOnAnimation()
    }
}
