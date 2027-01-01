package org.centumos.gallery

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SectionIndexer
import android.widget.TextView
import org.centumos.kit.Pictures
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.share
import org.centumos.kit.text
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** A picture of the list. It draws the length of a film, the heart and the mark by itself, because one view is faster than four. */
@SuppressLint("AppCompatCustomView")
class Cell(context: Context) : ImageView(context) {
    var item: Item? = null
    var picking = false
    var chosen = false
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; textSize = 11.5f * density; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
    private val mark = Path()

    init {
        scaleType = ScaleType.CENTER_CROP
        setBackgroundColor(context.getColor(R.color.track))
        foreground = android.graphics.drawable.RippleDrawable(context.getColorStateList(R.color.press), null, android.graphics.drawable.ColorDrawable(-1))
    }

    override fun onMeasure(w: Int, h: Int) = MeasureSpec.getSize(w).let { setMeasuredDimension(it, it) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val one = item ?: return
        val (w, h) = width.toFloat() to height.toFloat()
        if (one.film) {
            val time = clock(one.length)
            val wide = letters.measureText(time)
            paint.style = Paint.Style.FILL
            paint.color = 0x99000000.toInt()
            canvas.drawRoundRect(w - wide - 16 * density, h - 24 * density, w - 5 * density, h - 5 * density, 9 * density, 9 * density, paint)
            canvas.drawText(time, w - wide - 10.5f * density, h - 10.5f * density, letters)
        }
        if (one.loved && !picking) {
            val (x, y) = 14 * density to h - 14 * density
            mark.rewind()
            mark.moveTo(x, y + 5 * density)
            mark.cubicTo(x - 9 * density, y - 1 * density, x - 5 * density, y - 7.5f * density, x, y - 3 * density)
            mark.cubicTo(x + 5 * density, y - 7.5f * density, x + 9 * density, y - 1 * density, x, y + 5 * density)
            paint.style = Paint.Style.FILL
            paint.color = -1
            canvas.drawPath(mark, paint)
        }
        if (!picking) return
        if (chosen) canvas.drawColor(0x73000000)
        val (x, y) = w - 16 * density to 16 * density
        paint.style = Paint.Style.FILL
        paint.color = if (chosen) -1 else 0x40000000
        canvas.drawCircle(x, y, 9.5f * density, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.6f * density
        paint.color = if (chosen) 0xFF17181B.toInt() else -1
        if (chosen) {
            canvas.drawLine(x - 4 * density, y, x - 1 * density, y + 3.2f * density, paint)
            canvas.drawLine(x - 1 * density, y + 3.2f * density, x + 4.2f * density, y - 3.4f * density, paint)
        } else canvas.drawCircle(x, y, 9.5f * density, paint)
    }

    companion object {
        fun clock(time: Long): String {
            val seconds = (time + 500) / 1000
            return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
        }
    }
}

/** The list of pictures. Two fingers change how many stand side by side, and a finger that moves after a long press chooses many. */
@SuppressLint("ViewConstructor")
class Grid(private val activity: Activity, private val library: Library, private val pictures: Pictures, private val onOpen: (Item) -> Unit, private val onPick: () -> Unit) : ListView(activity) {
    val chosen = LinkedHashMap<Long, Item>()

    /** When true, a tap always chooses. */
    var always = false
    var build: (Int) -> List<Line> = { emptyList() }
    private var lines: List<Line> = emptyList()
    private var months: List<Pair<YearMonth, Int>> = emptyList()
    var columns = library.settings.getInt("columns", 3)
        private set
    val picking get() = always || chosen.isNotEmpty()

    private val day = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault())
    private val dayAndYear = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.getDefault())
    private val month = DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault())
    private val today = LocalDate.now()

    private fun name(date: LocalDate): String = when {
        date == today -> activity.getString(R.string.today)
        date == today.minusDays(1) -> activity.getString(R.string.yesterday)
        date.year == today.year -> date.format(day)
        else -> date.format(dayAndYear)
    }.replaceFirstChar(Char::uppercaseChar)

    private val content = object : BaseAdapter(), SectionIndexer {
        override fun getCount() = lines.size
        override fun getItem(i: Int) = lines[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getViewTypeCount() = 2
        override fun getItemViewType(i: Int) = if (lines[i] is Line.Row) 0 else 1
        override fun areAllItemsEnabled() = false
        override fun isEnabled(i: Int) = false

        override fun getView(i: Int, old: View?, parent: ViewGroup): View = when (val one = lines[i]) {
            is Line.Row -> {
                val row = (old as? LinearLayout)?.takeIf { it.childCount == columns } ?: activity.line().apply {
                    repeat(columns) { k -> addView(Cell(activity), share(if (k == 0) 0 else dp(2))) }
                    setPadding(0, 0, 0, dp(2))
                }
                for (k in 0 until columns) bind(row.getChildAt(k) as Cell, one.items.getOrNull(k))
                row
            }
            is Line.Day -> head(old, name(one.date), one.count.toString()) { all(i) }
            is Line.Title -> head(old, one.title, one.note) { one.items }
        }

        override fun getSections(): Array<Any> = months.map { it.first.format(month).replaceFirstChar(Char::uppercaseChar) }.toTypedArray()
        override fun getPositionForSection(section: Int) = months.getOrNull(section)?.second ?: 0
        override fun getSectionForPosition(position: Int) = months.indexOfLast { it.second <= position }.coerceAtLeast(0)
    }

    private fun head(old: View?, title: String, note: String, mine: () -> List<Item>): View {
        val row = old as? LinearLayout ?: activity.line().apply {
            setPadding(dp(16), dp(18), dp(16), dp(10))
            addView(activity.text("", 16f, bold = true).apply { isAccessibilityHeading = true }, share())
            addView(activity.text("", 13f, R.color.muted))
        }
        (row.getChildAt(0) as TextView).text = title
        (row.getChildAt(1) as TextView).text = note
        // A tap on a day chooses the whole day, once something is chosen.
        row.setOnClickListener {
            if (!picking) return@setOnClickListener
            val items = mine()
            if (items.all { it.id in chosen }) items.forEach { chosen -= it.id } else items.forEach { chosen[it.id] = it }
            changed()
        }
        return row
    }

    private fun all(from: Int): List<Item> = lines.drop(from + 1).takeWhile { it is Line.Row }.flatMap { (it as Line.Row).items }

    private fun bind(cell: Cell, item: Item?) {
        cell.visibility = if (item == null) View.INVISIBLE else View.VISIBLE
        cell.item = item
        if (item == null) return
        cell.picking = picking
        cell.chosen = item.id in chosen
        cell.isSelected = cell.chosen
        val size = if (columns < 4) 320 else 160
        pictures.into(cell, "$size/${item.id}/${item.date}") { library.small(item, size) }
        cell.contentDescription = item.name
        cell.setOnClickListener { if (picking) turn(item) else onOpen(item) }
        cell.setOnLongClickListener {
            if (always) onOpen(item) else {
                turn(item, true)
                dragging = true
            }
            true
        }
        cell.invalidate()
    }

    private fun turn(item: Item, on: Boolean = item.id !in chosen) {
        if (on) chosen[item.id] = item else chosen -= item.id
        changed()
    }

    private fun changed() {
        content.notifyDataSetChanged()
        onPick()
    }

    fun clear() {
        chosen.clear()
        changed()
    }

    fun fill() {
        val known = HashSet<Long>()
        lines = build(columns)
        months = buildList {
            lines.forEachIndexed { i, one ->
                val date = when (one) { is Line.Day -> one.date; is Line.Row -> one.date; is Line.Title -> null }
                if (date != null && YearMonth.from(date) != lastOrNull()?.first) add(YearMonth.from(date) to i)
                if (one is Line.Row) one.items.forEach { known += it.id }
            }
        }
        // What is gone cannot stay chosen.
        chosen.keys.retainAll(known)
        content.notifyDataSetChanged()
    }

    fun everything() = lines.filterIsInstance<Line.Row>().flatMap { it.items }

    fun chooseAll() {
        everything().forEach { chosen[it.id] = it }
        changed()
    }

    private fun columns(new: Int) {
        if (new == columns) return
        val first = lines.drop(firstVisiblePosition).firstNotNullOfOrNull { (it as? Line.Row)?.items?.firstOrNull() }
        columns = new
        library.settings.edit().putInt("columns", new).apply()
        fill()
        val place = lines.indexOfFirst { it is Line.Row && it.items.any { item -> item.id == first?.id } }
        if (place >= 0) setSelection(place)
    }

    private var span = 1f
    private val fingers = ScaleGestureDetector(activity, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
            span = 1f
            return true
        }

        override fun onScale(detector: ScaleGestureDetector): Boolean {
            span *= detector.scaleFactor
            val at = STEPS.indexOf(columns).coerceAtLeast(0)
            val new = if (span > 1.35f) at - 1 else if (span < 0.74f) at + 1 else return true
            span = 1f
            STEPS.getOrNull(new)?.let(::columns)
            return true
        }
    })

    private var dragging = false
    private val place = IntArray(2)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        fingers.onTouchEvent(event)
        if (event.pointerCount > 1) {
            // Two fingers are not a tap on a picture.
            val stop = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(stop)
            stop.recycle()
            dragging = false
            return true
        }
        if (dragging) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    under(event)?.let { if (it.id !in chosen) turn(it, true) }
                    if (event.y < dp(64)) scrollListBy(-dp(8)) else if (event.y > height - dp(64)) scrollListBy(dp(8))
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    dragging = false
                    event.action = MotionEvent.ACTION_CANCEL
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun under(event: MotionEvent): Item? {
        val row = getChildAt(pointToPosition(event.x.toInt(), event.y.toInt()).takeIf { it >= 0 }?.minus(firstVisiblePosition) ?: return null) as? LinearLayout ?: return null
        for (k in 0 until row.childCount) {
            val cell = row.getChildAt(k) as? Cell ?: return null
            cell.getLocationInWindow(place)
            if (event.rawX >= place[0] && event.rawX < place[0] + cell.width) return cell.item
        }
        return null
    }

    private fun dp(value: Int) = activity.dp(value)

    init {
        divider = null
        setSelector(android.R.color.transparent)
        clipToPadding = false
        isFastScrollEnabled = true
        isVerticalScrollBarEnabled = false
        adapter = content
    }

    private companion object { val STEPS = listOf(2, 3, 4, 6) }
}
