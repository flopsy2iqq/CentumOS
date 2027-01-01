package org.centumos.files

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.Formatter
import android.view.View
import org.centumos.kit.ButtonRole
import org.centumos.kit.dp
import org.centumos.kit.pressable
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A memory: its name, how much is free, and a ring of a hundred lines of which the taken ones are bright. */
@SuppressLint("ViewConstructor")
class Room(context: Context, private val name: String, all: Long, private val free: Long) : View(context) {
    private val part = if (all > 0) ((all - free).toFloat() / all).coerceIn(0f, 1f) else 0f
    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text); strokeCap = Paint.Cap.ROUND; strokeWidth = 1.6f * density }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text); textSize = 34 * density; typeface = android.graphics.Typeface.create("sans-serif-light", android.graphics.Typeface.NORMAL) }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.muted); textSize = 14 * density }
    private val middle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text); textSize = 18 * density; textAlign = Paint.Align.CENTER; typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
    private val room = Formatter.formatShortFileSize(context, free)
    private val note = context.getString(R.string.free_of, Formatter.formatShortFileSize(context, all))

    init {
        background = context.pressable(context.getColor(R.color.card), 24)
        contentDescription = "$name, $room $note"
        accessibilityDelegate = ButtonRole
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(MeasureSpec.getSize(w), context.dp(132))

    override fun onDraw(canvas: Canvas) {
        val (x, y) = width - 66 * density to height / 2f
        for (i in 0 until 100) {
            val turn = (i * 3.6 - 90) * PI / 180
            val (c, s) = cos(turn).toFloat() to sin(turn).toFloat()
            line.alpha = if (i < part * 100) 0xF2 else 0x38
            canvas.drawLine(x + c * 37 * density, y + s * 37 * density, x + c * 48 * density, y + s * 48 * density, line)
        }
        canvas.drawText("${(part * 100).toInt()} %", x, y + 6.5f * density, middle)
        canvas.drawText(name, 22 * density, 36 * density, small)
        canvas.drawText(room, 21 * density, 78 * density, big)
        canvas.drawText(note, 22 * density, 103 * density, small)
    }
}

/** A name, a size, and a line as long as the size. */
@SuppressLint("ViewConstructor")
class Bar(context: Context, private val name: String, private val size: String, private val part: Float) : View(context) {
    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text); strokeCap = Paint.Cap.ROUND; strokeWidth = 2 * density }
    private val words = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text); textSize = 16 * this@Bar.density }
    private val end = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.muted); textSize = 14 * density; textAlign = Paint.Align.RIGHT; fontFeatureSettings = "tnum" }

    init {
        background = context.pressable(context.getColor(R.color.card), 16)
        contentDescription = "$name, $size"
        accessibilityDelegate = ButtonRole
    }

    override fun onDraw(canvas: Canvas) {
        val (left, right) = 16 * density to width - 16 * density
        val room = right - left - end.measureText(size) - 16 * density
        canvas.drawText(TextUtils.ellipsize(name, words, room, TextUtils.TruncateAt.MIDDLE).toString(), left, 27 * density, words)
        canvas.drawText(size, right, 27 * density, end)
        line.alpha = 0x26
        canvas.drawLine(left, 43 * density, right, 43 * density, line)
        line.alpha = 0xF2
        canvas.drawLine(left, 43 * density, left + (right - left) * part, 43 * density, line)
    }
}
