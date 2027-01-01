package org.centumos.sound

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.roundToInt

/** A hundred thin lines that stand on the middle and reach up or down to the curve. A finger bends them. */
class CurveView(context: Context) : View(context) {
    var onPick: (Int) -> Unit = {}
    var onGain: (Int, Float) -> Unit = { _, _ -> }

    var gains: List<Float> = List(Curve.BANDS.size) { 0f }
        set(value) { field = value; describe(); invalidate() }
    var correction: List<Float>? = null
        set(value) { field = value; invalidate() }
    var band = 5
        set(value) { field = value; describe(); invalidate() }
    var live = true
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text); strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.text) }
    private val other = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.muted)
        style = Paint.Style.STROKE
        strokeWidth = 1.2f * density
        alpha = 0x90
    }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = context.getColor(R.color.muted)
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
    }
    private val path = Path()
    private val side = 22 * density
    private val upper = 20 * density
    private val lower get() = height - 34 * density
    private val middle get() = (upper + lower) / 2

    init {
        isFocusable = true
        minimumHeight = (240 * density).toInt()
    }

    private fun x(place: Float) = side + (place - FIRST) / (LAST - FIRST) * (width - 2 * side)
    private fun y(gain: Float) = middle - gain / SPAN * (lower - upper) / 2

    private fun describe() {
        contentDescription = context.getString(R.string.band, pitch(context, Curve.BANDS[band]))
        stateDescription = context.getString(R.string.decibels, "%+.1f".format(gains[band]))
    }

    override fun onDraw(canvas: Canvas) {
        val strong = if (live) 1f else 0.45f
        correction?.let { values ->
            path.reset()
            values.forEachIndexed { i, gain ->
                val (px, py) = x(Curve.place(Curve.centre(i)).coerceIn(FIRST, LAST)) to y(gain.coerceIn(-SPAN, SPAN))
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            canvas.drawPath(path, other)
        }
        for (i in 0..100) {
            val place = FIRST + (LAST - FIRST) * i / 100
            val gain = Curve.at(gains, Curve.hz(place))
            // A flat curve is a row of short lines, like the scale of a radio.
            val rest = if (i % 10 == 0) 7 * density else 4 * density
            val end = y(gain)
            line.strokeWidth = density * 1.2f
            line.alpha = ((0x60 + 0x8C * (abs(gain) / Curve.MOST).coerceAtMost(1f)) * strong).toInt()
            canvas.drawLine(x(place), middle + if (gain >= 0) rest / 2 else -rest / 2, x(place), if (abs(end - middle) > rest / 2) end else middle - if (gain >= 0) rest / 2 else -rest / 2, line)
        }
        Curve.BANDS.forEachIndexed { i, hz ->
            val px = x(Curve.place(hz.toFloat()))
            val here = i == band
            dot.alpha = ((if (here) 0xFF else 0xA0) * strong).toInt()
            canvas.drawCircle(px, y(gains[i]), density * if (here) 7f else 3.5f, dot)
            words.color = context.getColor(if (here) R.color.text else R.color.muted)
            words.typeface = Typeface.create(Typeface.DEFAULT, if (here) 600 else 400, false)
            canvas.drawText(name(hz), px, height - 12 * density, words)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val nearest = Curve.BANDS.indices.minBy { abs(x(Curve.place(Curve.BANDS[it].toFloat())) - event.x) }
                if (nearest != band) {
                    band = nearest
                    onPick(nearest)
                }
                startY = event.y
                startGain = gains[band]
            }
            MotionEvent.ACTION_MOVE -> {
                // The point keeps its distance to the finger, so that the finger does not hide it.
                val gain = startGain + (startY - event.y) / ((lower - upper) / 2) * SPAN
                val step = ((gain * 2).roundToInt() / 2f).coerceIn(-Curve.MOST, Curve.MOST)
                if (step != gains[band]) {
                    performHapticFeedback(if (step == 0f) HapticFeedbackConstants.CONTEXT_CLICK else HapticFeedbackConstants.CLOCK_TICK)
                    onGain(band, step)
                }
            }
            MotionEvent.ACTION_UP -> performClick()
        }
        return true
    }

    private var startY = 0f
    private var startGain = 0f

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val change = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1f
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1f
            else -> return super.performAccessibilityAction(action, arguments)
        }
        onGain(band, (gains[band] + change).coerceIn(-Curve.MOST, Curve.MOST))
        return true
    }

    companion object {
        private const val SPAN = 15f
        private val FIRST = Curve.place(26f)
        private val LAST = Curve.place(19000f)

        fun pitch(context: Context, hz: Int): String =
            if (hz >= 1000) context.getString(R.string.kilohertz, hz / 1000) else context.getString(R.string.hertz, hz)

        fun name(hz: Int) = if (hz >= 1000) "${hz / 1000}k" else hz.toString()
    }
}
