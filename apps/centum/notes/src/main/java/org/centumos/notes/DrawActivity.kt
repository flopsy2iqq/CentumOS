package org.centumos.notes

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import org.centumos.kit.ButtonRole
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.shape
import org.centumos.kit.show
import org.centumos.kit.wide
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** A sheet of paper for a finger. The lines are kept beside the picture, so a drawing can go on later. */
class DrawActivity : Activity() {
    private lateinit var sheet: Sheet
    private lateinit var picture: File

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val store = Store.of(this)
        val id = intent.getStringExtra("note") ?: return finish()
        picture = File(store.folder(id), File(intent.getStringExtra("file") ?: return finish()).name)
        val root = column()
        sheet = Sheet(this)
        root.addView(sheet, wide(0).apply { weight = 1f; setMargins(dp(12), dp(12), dp(12), 0) })
        val tools = line().apply { gravity = Gravity.CENTER; setPadding(0, dp(8), 0, dp(8)) }
        for (color in INKS) tools.addView(View(this).apply {
            val dot = shape(color, 14)
            background = android.graphics.drawable.InsetDrawable(dot, dp(10))
            contentDescription = getString(R.string.ink)
            accessibilityDelegate = ButtonRole
            setOnClickListener {
                sheet.ink = color
                sheet.rubber = false
                mark(tools)
            }
            tag = color
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        tools.addView(icon(R.drawable.ic_rubber, R.string.rubber) { sheet.rubber = true; mark(tools) }.apply { tag = "rubber" })
        tools.addView(icon(R.drawable.ic_width, R.string.pen_width) { sheet.thick = WIDTHS[(WIDTHS.indexOf(sheet.thick) + 1) % WIDTHS.size]; mark(tools) }.apply { tag = "width" })
        tools.addView(icon(R.drawable.ic_undo, R.string.undo) { sheet.back() })
        root.addView(tools, wide())
        show(root)
        lines(picture).takeIf { it.isFile }?.let { file -> runCatching { sheet.read(JSONObject(file.readText())) } }
        if (sheet.strokes.isEmpty() && picture.length() > 0) sheet.under = BitmapFactory.decodeFile(picture.path)
        mark(tools)
    }

    private fun mark(tools: LinearLayout) {
        for (i in 0 until tools.childCount) tools.getChildAt(i).run {
            when (val what = tag) {
                is Int -> { val on = !sheet.rubber && sheet.ink == what; scaleX = if (on) 1.25f else 0.9f; scaleY = scaleX; isSelected = on }
                "rubber" -> { alpha = if (sheet.rubber) 1f else 0.5f; isSelected = sheet.rubber }
                "width" -> { scaleY = 0.7f + 0.25f * WIDTHS.indexOf(sheet.thick); scaleX = scaleY }
            }
        }
    }

    private fun lines(picture: File) = File(picture.path.removeSuffix(".png") + ".json")

    override fun onPause() {
        if (sheet.changed && sheet.thick > 0) {
            picture.outputStream().use { sheet.bitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
            lines(picture).writeText(sheet.json().toString())
            sheet.changed = false
        }
        super.onPause()
    }

    override fun finish() {
        if (::sheet.isInitialized && (sheet.strokes.isNotEmpty() || sheet.under != null)) setResult(RESULT_OK, Intent().putExtra("file", picture.name))
        super.finish()
    }

    class Stroke(val ink: Int, val wide: Float, val points: MutableList<Float>)

    class Sheet(context: Context) : View(context) {
        val strokes = ArrayList<Stroke>()
        var under: Bitmap? = null
        var changed = false
        var ink = INKS[0]
        var rubber = false
        var thick = WIDTHS[1]
        private val density = resources.displayMetrics.density
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        private val path = Path()
        private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

        /** What is finished already, so that a long drawing stays fast. */
        private var done: Bitmap? = null

        init {
            background = context.shape(PAPER, 16)
            clipToOutline = true
            contentDescription = context.getString(R.string.sheet)
        }

        override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) = again()

        private fun again() {
            if (width == 0 || height == 0) return
            done = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(done!!)
            under?.let { canvas.drawBitmap(it, null, android.graphics.Rect(0, 0, width, width * it.height / it.width), smooth) }
            strokes.forEach { draw(canvas, it) }
            invalidate()
        }

        private fun draw(canvas: Canvas, stroke: Stroke) {
            pen.color = stroke.ink
            pen.strokeWidth = stroke.wide * density
            val p = stroke.points
            path.rewind()
            path.moveTo(p[0], p[1])
            if (p.size == 2) path.lineTo(p[0] + 0.1f, p[1])
            for (i in 2 until p.size - 3 step 2) path.quadTo(p[i], p[i + 1], (p[i] + p[i + 2]) / 2, (p[i + 1] + p[i + 3]) / 2)
            if (p.size > 2) path.lineTo(p[p.size - 2], p[p.size - 1])
            canvas.drawPath(path, pen)
        }

        private var now: Stroke? = null

        override fun onDraw(canvas: Canvas) {
            done?.let { canvas.drawBitmap(it, 0f, 0f, null) }
            now?.let { draw(canvas, it) }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> now = Stroke(if (rubber) PAPER else ink, if (rubber) thick * 6 else thick, mutableListOf(event.x, event.y))
                MotionEvent.ACTION_MOVE -> now?.points?.run {
                    for (i in 0 until event.historySize) put(event.getHistoricalX(i), event.getHistoricalY(i))
                    put(event.x, event.y)
                }
                MotionEvent.ACTION_UP -> {
                    now?.let { stroke ->
                        strokes += stroke
                        done?.let { draw(Canvas(it), stroke) }
                        changed = true
                    }
                    now = null
                    performClick()
                }
                MotionEvent.ACTION_CANCEL -> now = null
            }
            invalidate()
            return true
        }

        private fun MutableList<Float>.put(x: Float, y: Float) {
            if (abs(x - this[size - 2]) + abs(y - this[size - 1]) > 2) {
                add(x)
                add(y)
            }
        }

        override fun performClick(): Boolean {
            super.performClick()
            return true
        }

        fun back() {
            if (strokes.removeLastOrNull() != null) {
                changed = true
                again()
            }
        }

        /** Only the part of the sheet that is used, so that a small sketch does not fill the whole note. */
        fun bitmap(): Bitmap {
            val margin = 20 * density
            var (top, bottom) = height.toFloat() to 0f
            under?.let { top = 0f; bottom = width.toFloat() * it.height / it.width }
            for (stroke in strokes) for (i in 1 until stroke.points.size step 2) {
                top = minOf(top, stroke.points[i] - stroke.wide * density - margin)
                bottom = maxOf(bottom, stroke.points[i] + stroke.wide * density + margin)
            }
            val first = top.coerceIn(0f, height - 1f).toInt()
            val last = bottom.coerceIn(first + 1f, height.toFloat()).toInt()
            return Bitmap.createBitmap(width, last - first, Bitmap.Config.ARGB_8888).also { bitmap ->
                Canvas(bitmap).apply {
                    drawColor(PAPER)
                    done?.let { drawBitmap(it, 0f, -first.toFloat(), null) }
                }
            }
        }

        fun json() = JSONObject().put("wide", width).put("strokes", JSONArray(strokes.map { stroke ->
            JSONObject().put("ink", stroke.ink).put("wide", stroke.wide.toDouble()).put("points", JSONArray(stroke.points.map(Float::toDouble)))
        }))

        fun read(json: JSONObject) {
            val all = json.getJSONArray("strokes")
            for (i in 0 until all.length()) {
                val one = all.getJSONObject(i)
                val points = one.getJSONArray("points")
                if (points.length() < 2) continue
                strokes += Stroke(one.getInt("ink"), one.getDouble("wide").toFloat(), MutableList(points.length()) { points.getDouble(it).toFloat() })
            }
            again()
        }
    }

    private companion object {
        val PAPER = Color.rgb(0xF7, 0xF7, 0xF5)
        val INKS = intArrayOf(Color.rgb(0x1B, 0x1C, 0x1E), Color.rgb(0xC8, 0x45, 0x38), Color.rgb(0x2F, 0x5E, 0xA8), Color.rgb(0x3B, 0x7D, 0x4F))
        val WIDTHS = listOf(1.5f, 3f, 6f)
    }
}
