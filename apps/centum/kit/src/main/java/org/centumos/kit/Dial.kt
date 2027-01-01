package org.centumos.kit

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.OverScroller
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A scale of thin lines that slides under a fixed hand, like on an old radio. It picks one of [count] positions.
 * The same control sets every number in the apps of CentumOS.
 */
class Dial(context: Context, private val ink: Int = context.getColor(R.color.silver)) : View(context) {
    /** Called for every position that passes the hand while a person moves the scale. */
    var onPick: (Int) -> Unit = {}

    /** Called once when the scale comes to rest. */
    var onRest: (Int) -> Unit = {}

    var index = 0
        private set
    private var count = 1
    private var major = 10
    private var label: (Int) -> String = { it.toString() }
    private var offset = 0f

    private val density = resources.displayMetrics.density
    private val step = 9 * density
    private val scroller = OverScroller(context)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val fastest = ViewConfiguration.get(context).scaledMaximumFlingVelocity.toFloat()
    private var tracker: VelocityTracker? = null
    private var downX = 0f
    private var lastX = 0f
    private var dragging = false
    private var settling = false

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; strokeCap = Paint.Cap.ROUND }
    private val words = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ink
        textAlign = Paint.Align.CENTER
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15f, resources.displayMetrics)
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        fontFeatureSettings = "tnum"
    }

    init {
        isFocusable = true
        minimumHeight = (64 * density).toInt()
    }

    /** Shows another scale. [major] is the distance between long lines, [label] names a position. */
    fun show(count: Int, index: Int, major: Int = 10, label: (Int) -> String) {
        scroller.forceFinished(true)
        settling = false
        this.count = count.coerceAtLeast(1)
        this.major = major.coerceAtLeast(1)
        this.label = label
        this.index = index.coerceIn(0, this.count - 1)
        offset = this.index * step
        describe()
        invalidate()
    }

    /** Follows a value that changed elsewhere. A scale under a finger stays where it is. */
    fun follow(index: Int) {
        if (dragging || settling || !scroller.isFinished) return
        val next = index.coerceIn(0, count - 1)
        if (next == this.index) return
        this.index = next
        offset = next * step
        describe()
        invalidate()
    }

    private fun describe() {
        stateDescription = label(index)
    }

    override fun onDraw(canvas: Canvas) {
        val middle = width / 2f
        val bottom = height - 6 * density
        val tall = 22 * density
        val first = ((offset - middle) / step).toInt().coerceAtLeast(0)
        val last = ((offset + middle) / step).toInt().coerceAtMost(count - 1)
        for (i in first..last) {
            val x = middle + i * step - offset
            val long = i % major == 0
            // The lines fade towards the edges.
            val near = 1 - abs(x - middle) / middle
            line.alpha = ((if (long) 230 else 120) * (near * 2.2f).coerceIn(0f, 1f)).toInt()
            line.strokeWidth = density * if (long) 1.5f else 1f
            canvas.drawLine(x, bottom - tall * if (long) 0.72f else 0.42f, x, bottom, line)
        }
        line.alpha = 255
        line.strokeWidth = 2.5f * density
        canvas.drawLine(middle, bottom - tall, middle, bottom, line)
        canvas.drawText(label(index), middle, bottom - tall - 8 * density, words)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                settling = false
                tracker?.recycle()
                tracker = VelocityTracker.obtain()
                downX = event.x
                lastX = event.x
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(event.x - downX) > slop) {
                    dragging = true
                    lastX = event.x
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
                if (dragging) move(offset + lastX - event.x)
                lastX = event.x
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    tracker!!.addMovement(event)
                    tracker!!.computeCurrentVelocity(1000, fastest)
                    scroller.fling(offset.toInt(), 0, -tracker!!.xVelocity.toInt(), 0, 0, ((count - 1) * step).toInt(), 0, 0)
                    postInvalidateOnAnimation()
                } else {
                    // A tap beside the hand moves the scale by one line.
                    val side = if (event.x > width / 2f) 1 else -1
                    pick((index + side).coerceIn(0, count - 1))
                    offset = index * step
                    invalidate()
                    onRest(index)
                    performClick()
                }
                end()
            }
            MotionEvent.ACTION_CANCEL -> {
                end()
                settle()
            }
        }
        tracker?.addMovement(event)
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun end() {
        dragging = false
        tracker?.recycle()
        tracker = null
    }

    private fun move(to: Float) {
        offset = to.coerceIn(0f, (count - 1) * step)
        pick((offset / step).roundToInt())
        invalidate()
    }

    private fun pick(next: Int) {
        if (next == index) return
        index = next
        describe()
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        onPick(next)
    }

    private fun settle() {
        val target = index * step
        if (abs(target - offset) < 1) {
            offset = target
            settling = false
            onRest(index)
            invalidate()
            return
        }
        settling = true
        scroller.startScroll(offset.toInt(), 0, (target - offset).roundToInt(), 0, 160)
        postInvalidateOnAnimation()
    }

    override fun computeScroll() {
        if (dragging) return
        if (scroller.computeScrollOffset()) {
            move(scroller.currX.toFloat())
            if (scroller.isFinished) finish()
            postInvalidateOnAnimation()
        }
    }

    private fun finish() {
        if (settling) {
            settling = false
            offset = index * step
            onRest(index)
        } else {
            settle()
        }
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.rangeInfo = AccessibilityNodeInfo.RangeInfo(AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT, 0f, (count - 1).toFloat(), index.toFloat())
        if (index < count - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        if (index > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        val side = when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> 1
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> -1
            else -> return super.performAccessibilityAction(action, arguments)
        }
        val next = (index + side).coerceIn(0, count - 1)
        if (next == index) return false
        pick(next)
        offset = index * step
        onRest(index)
        invalidate()
        return true
    }
}
