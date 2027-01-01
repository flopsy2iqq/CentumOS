package org.centumos.recorder

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.roundToInt

/** The shape of a sound as thin lines. It runs under a fixed hand, and a finger can move it. */
class Waves(context: Context) : View(context) {
    /** A finger chose another moment, in milliseconds. */
    var onSeek: (Long) -> Unit = {}
    var movable = false

    private val density = resources.displayMetrics.density
    private val step = 4 * density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 1.6f * density }
    private val ink = context.getColor(R.color.text)
    private val red = context.getColor(R.color.red)
    private var levels = ByteArray(0)
    private var marks = emptyList<Long>()
    private var cut: LongRange? = null
    private var at = 0f
    private var perLine = RecordService.BLOCK.toFloat()
    private val scroller = OverScroller(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var tracker: VelocityTracker? = null
    private var lastX = 0f
    private var downX = 0f
    private var dragging = false

    /** [length] is the time of the whole sound. */
    fun show(levels: ByteArray, marks: List<Long>, length: Long? = null) {
        this.levels = levels
        this.marks = marks
        perLine = if (length != null && levels.isNotEmpty()) length.toFloat() / levels.size else RecordService.BLOCK.toFloat()
        invalidate()
    }

    fun cut(range: LongRange?) {
        cut = range
        invalidate()
    }

    /** Moves the hand to a moment, unless a finger holds the sound. */
    fun to(time: Long) {
        if (dragging || !scroller.isFinished) return
        at = time / perLine
        invalidate()
    }

    val time get() = (at * perLine).toLong()

    override fun onDraw(canvas: Canvas) {
        val middle = width / 2f
        val centre = height / 2f
        val tall = height / 2f - 14 * density
        val around = (middle / step).toInt() + 1
        for (i in (at.toInt() - around).coerceAtLeast(0)..(at.toInt() + around)) {
            val x = middle + (i - at) * step
            val value = levels.getOrNull(i)
            val half = if (value == null) 1 * density else maxOf(1.5f * density, tall * (value / 127f) * (value / 127f))
            val near = (1 - abs(x - middle) / middle).coerceIn(0f, 1f)
            val outside = cut?.let { (i * perLine).toLong() !in it } == true
            line.color = ink
            line.alpha = ((if (value == null) 50 else if (outside) 60 else if (i <= at) 235 else 130) * (near * 3).coerceAtMost(1f)).toInt()
            canvas.drawLine(x, centre - half, x, centre + half, line)
        }
        line.color = red
        for (mark in marks) {
            val x = middle + (mark / perLine - at) * step
            if (x in 0f..width.toFloat()) canvas.drawCircle(x, 7 * density, 3 * density, line)
        }
        line.alpha = 255
        canvas.drawLine(middle, 14 * density, middle, height - 14 * density, line)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!movable) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                downX = event.x
                lastX = event.x
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(event.x - downX) > slop) {
                    dragging = true
                    lastX = event.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) move(at + (lastX - event.x) / step)
                lastX = event.x
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    tracker!!.addMovement(event)
                    tracker!!.computeCurrentVelocity(1000)
                    scroller.fling((at * step).toInt(), 0, -tracker!!.xVelocity.roundToInt(), 0, 0, (levels.size * step).toInt(), 0, 0)
                    dragging = false
                    postInvalidateOnAnimation()
                } else performClick()
                tracker?.recycle()
                tracker = null
            }
        }
        tracker?.addMovement(event)
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun move(to: Float) {
        at = to.coerceIn(0f, levels.size.toFloat())
        onSeek(time)
        invalidate()
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            move(scroller.currX / step)
            postInvalidateOnAnimation()
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        if (!movable) return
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
        if (!movable) return false
        move(at + way * 5000 / perLine)
        return true
    }
}
