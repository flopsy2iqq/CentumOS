package org.centumos.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.view.View
import org.centumos.kit.R
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Everything that is drawn over the picture: corners, grid, level, focus, histogram, marks. */
class Overlay(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val silver = context.getColor(R.color.silver)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = silver; strokeCap = Paint.Cap.ROUND }
    private val page = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.night) }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = silver }
    private val picture = Paint(Paint.FILTER_BITMAP_FLAG)
    private val number = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = silver
        textAlign = Paint.Align.CENTER
        textSize = 120 * density
        typeface = Typeface.create(Typeface.DEFAULT, 200, false)
        setShadowLayer(12 * density, 0f, 0f, 0x66000000)
    }
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x50000000; strokeCap = Paint.Cap.ROUND }
    private val dark = Paint()
    private var shadeTop = 0f
    private var shadeBottom = 0f
    private val corners = Path()
    private val curve = Path()

    var grid = 0
        set(value) { field = value; invalidate() }

    /** In degrees. Null hides the level. */
    var tilt: Float? = null
        set(value) {
            val before = field
            field = value
            if (before == null || value == null || abs(before - value) > 0.15f) invalidate()
        }

    /** Heights from 0 to 1. Null hides the histogram. */
    var histogram: FloatArray? = null
        set(value) { field = value; invalidate() }

    var marks: Bitmap? = null
        set(value) { field = value; invalidate() }

    /** Seconds until the picture. */
    var countdown = 0
        set(value) { field = value; invalidate() }

    /** Black while the camera changes its mode. */
    var veil = 1f
        set(value) { field = value; invalidate() }

    /** How far the picture gets darker from its upper and from its lower edge. */
    fun shade(top: Int, bottom: Int) {
        shadeTop = top.toFloat()
        shadeBottom = bottom.toFloat()
        invalidate()
    }

    private fun drawShade(canvas: Canvas, w: Float, h: Float) {
        if (shadeTop > 0) {
            dark.shader = LinearGradient(0f, 0f, 0f, shadeTop + 24 * density, 0xD0000000.toInt(), 0, Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, shadeTop + 24 * density, dark)
        }
        if (shadeBottom > 0) {
            val from = h - shadeBottom - 40 * density
            dark.shader = LinearGradient(0f, from, 0f, h - shadeBottom + 12 * density, 0, 0xD6000000.toInt(), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, from, w, h, dark)
        }
    }

    /** A thin line that can be seen on snow and at night. */
    private fun both(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float) {
        shadow.strokeWidth = line.strokeWidth + 1.6f * density
        shadow.alpha = line.alpha * 2 / 5
        canvas.drawLine(x1, y1, x2, y2, shadow)
        canvas.drawLine(x1, y1, x2, y2, line)
    }

    private var spot: Pair<Float, Float>? = null
    private var spotState = Spot.HUNTING
    private var spotAt = 0L
    private var brightness = 0f

    enum class Spot { HUNTING, FOUND, LOCKED }

    val hasSpot get() = spot != null

    fun spot(x: Float, y: Float) {
        spot = x to y
        spotState = Spot.HUNTING
        spotAt = System.nanoTime()
        brightness = 0f
        invalidate()
    }

    fun spotState(state: Spot) {
        if (spot == null || spotState == state || spotState == Spot.LOCKED) return
        spotState = state
        invalidate()
    }

    /** From -1 to 1, drawn as a small sun on a line next to the focus ring. */
    fun spotBrightness(value: Float) {
        brightness = value
        invalidate()
    }

    fun noSpot() {
        if (spot == null) return
        spot = null
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        // A surface has no round corners, so the page covers them.
        corners.reset()
        corners.addRect(-1f, -1f, w + 1f, h + 1f, Path.Direction.CW)
        corners.addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 24 * density, 24 * density, Path.Direction.CCW)
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        marks?.let { canvas.drawBitmap(it, null, RectF(0f, 0f, w, h), picture) }
        drawShade(canvas, w, h)
        drawGrid(canvas, w, h)
        drawLevel(canvas, w, h)
        drawSpot(canvas)
        histogram?.let { drawHistogram(canvas, it, w) }
        if (countdown > 0) canvas.drawText(countdown.toString(), w / 2, h / 2 + 42 * density, number)
        if (veil > 0) {
            page.alpha = (veil * 255).toInt()
            canvas.drawRect(0f, 0f, w, h, page)
            page.alpha = 255
        }
        canvas.drawPath(corners, page)
    }

    private fun drawGrid(canvas: Canvas, w: Float, h: Float) {
        val parts = when (grid) {
            1 -> listOf(1 / 3f, 2 / 3f)
            2 -> listOf(0.382f, 0.618f)
            3 -> listOf(0.25f, 0.5f, 0.75f)
            else -> return
        }
        line.alpha = 0x55
        line.strokeWidth = density * 0.8f
        for (part in parts) {
            both(canvas, w * part, 0f, w * part, h)
            both(canvas, 0f, h * part, w, h * part)
        }
    }

    private fun drawLevel(canvas: Canvas, w: Float, h: Float) {
        // The level follows the side on which the phone lies, so it shows the distance to the nearest right angle.
        val angle = tilt ?: return
        val off = angle - 90 * Math.round(angle / 90f)
        if (abs(off) > 12) return
        val straight = abs(off) < 0.6f
        canvas.save()
        canvas.rotate(-90f * Math.round(angle / 90f), w / 2, h / 2)
        line.strokeWidth = density * 1.4f
        line.alpha = if (straight) 0xFF else 0x70
        val inner = 34 * density
        val outer = 62 * density
        both(canvas, w / 2 - outer, h / 2, w / 2 - inner, h / 2)
        both(canvas, w / 2 + inner, h / 2, w / 2 + outer, h / 2)
        canvas.rotate(-off, w / 2, h / 2)
        line.alpha = if (straight) 0xFF else 0xC8
        both(canvas, w / 2 - inner + 4 * density, h / 2, w / 2 + inner - 4 * density, h / 2)
        canvas.restore()
    }

    private fun drawSpot(canvas: Canvas) {
        val (x, y) = spot ?: return
        val age = (System.nanoTime() - spotAt) / 1e9f
        val ease = (age / 0.25f).coerceAtMost(1f)
        val radius = density * (42 - 10 * ease)
        line.strokeWidth = density * 1.4f
        line.alpha = when (spotState) {
            Spot.HUNTING -> 0x90
            else -> 0xFF
        }
        // The same thin lines as everywhere. When the focus is found, every line is lit.
        for (i in 0 until 36) {
            if (spotState == Spot.HUNTING && i % 3 != 0) continue
            val angle = Math.toRadians(i * 10.0 + 60 * (1 - ease))
            val a = cos(angle).toFloat()
            val b = sin(angle).toFloat()
            both(canvas, x + a * radius, y + b * radius, x + a * (radius + 5 * density), y + b * (radius + 5 * density))
        }
        if (spotState == Spot.LOCKED) canvas.drawCircle(x, y, 2.5f * density, fill)
        // The line for brightness stands on the side with more room.
        val side = if (x > width * 0.75f) -1 else 1
        val at = x + side * (radius + 22 * density)
        line.alpha = 0x60
        both(canvas, at, y - 36 * density, at, y + 36 * density)
        canvas.drawCircle(at, y - brightness * 36 * density, 5.6f * density, shadow)
        canvas.drawCircle(at, y - brightness * 36 * density, 4.5f * density, fill)
        if (ease < 1) postInvalidateOnAnimation()
    }

    private fun drawHistogram(canvas: Canvas, values: FloatArray, w: Float) {
        val wide = 104 * density
        val tall = 40 * density
        // The upper right corner: the upper left one may be damaged.
        val left = w - wide - 14 * density
        // In a long picture the buttons stand where the corner is.
        val top = if (shadeTop > 0) shadeTop + 4 * density else 6 * density
        val bottom = top + 8 * density + tall
        curve.reset()
        curve.moveTo(left, bottom)
        values.forEachIndexed { i, value -> curve.lineTo(left + wide * i / (values.size - 1), bottom - tall * value) }
        curve.lineTo(left + wide, bottom)
        curve.close()
        dark.shader = null
        dark.color = 0x73000000
        canvas.drawRoundRect(left - 8 * density, top, left + wide + 8 * density, bottom + 8 * density, 12 * density, 12 * density, dark)
        dark.color = -0x1000000
        fill.alpha = 0xD0
        canvas.drawPath(curve, fill)
        fill.alpha = 0xFF
        line.alpha = 0x60
        line.strokeWidth = density
        canvas.drawLine(left, bottom, left + wide, bottom, line)
    }
}
