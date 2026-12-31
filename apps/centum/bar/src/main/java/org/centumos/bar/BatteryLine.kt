package org.centumos.bar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** A line as long as the charge. It draws again only when the level or the colour changes. */
class BatteryLine(context: Context, private val from: Int) : View(context) {
    private val paint = Paint()
    private var level = -1

    fun show(level: Int, color: Int) {
        if (level == this.level && color == paint.color) return
        this.level = level
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val length = width * level.coerceIn(0, 100) / 100f
        val start = when (from) {
            1 -> (width - length) / 2
            2 -> width - length
            else -> 0f
        }
        canvas.drawRect(start, 0f, start + length, height.toFloat(), paint)
    }
}
