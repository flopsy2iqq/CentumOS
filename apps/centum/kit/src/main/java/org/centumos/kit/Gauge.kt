package org.centumos.kit

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.view.animation.PathInterpolator
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** What [Gauge] and [Scale] have in common: a part of a hundred lines is lit, and it grows to a new value once. */
abstract class Lit(context: Context) : View(context) {
    protected val density = resources.displayMetrics.density
    protected val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    protected var seen = 0f
    private var running: ValueAnimator? = null

    var ink = context.getColor(R.color.text)
        set(value) { field = value; invalidate() }

    /** From 0 to 1. */
    var value = 0f
        set(new) {
            val to = new.coerceIn(0f, 1f)
            if (field == to) return
            field = to
            running?.cancel()
            running = ValueAnimator.ofFloat(seen, to).apply {
                duration = 420
                interpolator = PathInterpolator(0.2f, 0.7f, 0.1f, 1f)
                addUpdateListener { seen = it.animatedValue as Float; invalidate() }
                start()
            }
        }

    protected fun paint(i: Int, major: Boolean) {
        line.color = ink
        line.alpha = if (i < (seen * 100).roundToInt()) (if (major) 255 else 190) else 46
        line.strokeWidth = density * if (major) 1.9f else 1.4f
    }
}

/** A ring of a hundred lines with a number in the middle. [mark] turns it into the sign of CentumOS. */
class Gauge(context: Context, private val mark: Boolean = false) : Lit(context) {
    var number = ""
        set(new) { field = new; invalidate() }
    var note = ""
        set(new) { field = new; invalidate() }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = context.getColor(R.color.text)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        fontFeatureSettings = "tnum"
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; color = context.getColor(R.color.muted) }

    override fun onDraw(canvas: Canvas) {
        val (cx, cy) = width / 2f to height / 2f
        val radius = min(cx, cy) - density
        for (i in 0 until 100) {
            val major = i % 10 == 0
            paint(i, major)
            val angle = Math.toRadians(if (mark) 3.6 * (10.5 + i) else 3.6 * i - 90)
            val (x, y) = cos(angle).toFloat() to sin(angle).toFloat()
            val from = radius * if (major) 0.84f else 0.88f
            canvas.drawLine(cx + x * from, cy + y * from, cx + x * radius, cy + y * radius, line)
        }
        if (number.isEmpty()) return
        big.textSize = radius * 0.72f
        canvas.drawText(number, cx, cy + radius * if (note.isEmpty()) 0.26f else 0.16f, big)
        small.textSize = radius * 0.2f
        canvas.drawText(note, cx, cy + radius * 0.46f, small)
    }
}

/** The same in a row: how much of something is taken. */
class Scale(context: Context) : Lit(context) {
    override fun onMeasure(wide: Int, high: Int) = setMeasuredDimension(MeasureSpec.getSize(wide), (12 * density).toInt())

    override fun onDraw(canvas: Canvas) {
        // As many lines as there is room for, and never so dense that they become a grey bar.
        val count = min(100, (width / (4 * density)).toInt()).coerceAtLeast(10)
        for (i in 0 until count) {
            val major = i % 10 == 0
            paint(i * 100 / count, major)
            val x = density + (width - 2 * density) * i / (count - 1)
            canvas.drawLine(x, height * if (major) 0.1f else 0.25f, x, height * if (major) 0.9f else 0.75f, line)
        }
    }
}
