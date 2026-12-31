package org.centumos.centum

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.cos
import kotlin.math.sin

/** One hundred hairlines that show the battery: as a scale, as a dial or as a thin column. Sizes are in dp. */
class Lines(private val density: Float, private val ink: Int) {
    private fun paint(level: Int, on: Boolean, major: Boolean) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (on && level <= LOW) RED else ink
        alpha = if (!on) 0x33 else if (major) 0xF2 else 0xB8
        strokeWidth = density * if (major) 1.15f else 0.85f
    }

    private fun canvas(width: Float, height: Float, draw: (Canvas) -> Unit): Bitmap {
        val bitmap = Bitmap.createBitmap((width * density).toInt().coerceAtLeast(1), (height * density).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        return bitmap
    }

    /** Like the scale of an old radio: the long line is the level. */
    fun scale(level: Int, width: Float, height: Float) = canvas(width, height) { canvas ->
        val bottom = canvas.height.toFloat()
        fun x(i: Int) = density + i * (canvas.width - 2 * density) / 100
        for (i in 0..100) {
            val part = if (i % 10 == 0) 0.62f else if (i % 5 == 0) 0.42f else 0.27f
            canvas.drawLine(x(i), bottom * (1 - part), x(i), bottom, paint(level, i <= level, i % 10 == 0))
        }
        val hand = paint(level, true, true).apply { strokeWidth = density * 1.8f; alpha = 0xFF }
        canvas.drawLine(x(level), 0f, x(level), bottom, hand)
    }

    /** The first line is at the lower end of the C, the next ones follow clockwise. At 80% the lines form the mark. */
    fun dial(level: Int, side: Float) = canvas(side, side) { canvas ->
        val centre = canvas.width / 2f
        for (i in 0 until 100) {
            val major = i % 10 == 0
            val angle = Math.toRadians(3.6 * (10.5 + i))
            val x = cos(angle).toFloat()
            val y = sin(angle).toFloat()
            val from = centre * if (major) 0.885f else 0.93f
            val to = centre * 0.99f
            canvas.drawLine(centre + x * from, centre + y * from, centre + x * to, centre + y * to, paint(level, i < level, major))
        }
    }

    fun column(level: Int, height: Float) = canvas(2f, height) { canvas ->
        val middle = canvas.width / 2f
        val split = canvas.height * (1 - level / 100f)
        canvas.drawLine(middle, 0f, middle, split, paint(level, false, true))
        canvas.drawLine(middle, split, middle, canvas.height.toFloat(), paint(level, true, true).apply { strokeWidth = density * 1.6f })
    }

    private companion object {
        const val LOW = 15
        val RED = Color.rgb(0xE0, 0x6A, 0x5C)
    }
}
