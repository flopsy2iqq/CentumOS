package org.centumos.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** The place in a song as a hundred thin lines. Around the hand they rise. A finger moves the hand. */
class Lines(context: Context, ink: Int = context.getColor(R.color.text)) : View(context) {
    var onSeek: (Float) -> Unit = {}
    private val density = resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeCap = Paint.Cap.ROUND; strokeWidth = 1.5f * density }
    private var seed = 0L
    private var held: Float? = null

    /** From 0 to 1. */
    var place = 0f
        set(value) {
            if (abs(field - value) < 0.0005f) return
            field = value
            if (held == null) invalidate()
        }

    /** Every song has its own pattern, so a hand finds a place again. */
    fun song(id: Long) {
        seed = id
        invalidate()
    }

    init { minimumHeight = (56 * density).toInt() }

    val shown get() = held ?: place

    override fun onDraw(canvas: Canvas) {
        val side = 4 * density
        val wide = width - 2 * side
        val middle = height / 2f
        val now = shown
        for (i in 0 until COUNT) {
            val at = i / (COUNT - 1f)
            val pattern = 0.35f + 0.25f * sin(i * 0.9 + seed % 97).toFloat() * sin(i * 0.37 + seed % 31).toFloat()
            val near = exp(-((at - now) * 26) * ((at - now) * 26)).coerceAtMost(1f)
            val half = (height / 2f - 2 * density) * (pattern + (1 - pattern) * near * if (held != null) 1f else 0.7f)
            line.alpha = if (at <= now) 0xF2 else 0x42
            val x = side + wide * at
            canvas.drawLine(x, middle - half, x, middle + half, line)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val at = ((event.x - 4 * density) / (width - 8 * density)).coerceIn(0f, 1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                held = at
            }
            MotionEvent.ACTION_UP -> {
                held = null
                place = at
                onSeek(at)
                performClick()
            }
            MotionEvent.ACTION_CANCEL -> held = null
        }
        invalidate()
        return true
    }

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
        val way = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1
            else -> return super.performAccessibilityAction(action, arguments)
        }
        onSeek((place + way * 0.05f).coerceIn(0f, 1f))
        return true
    }

    private companion object { const val COUNT = 100 }
}
