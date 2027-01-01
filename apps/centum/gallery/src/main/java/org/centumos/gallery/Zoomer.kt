package org.centumos.gallery

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.OverScroller
import kotlin.math.abs

/** One picture that two fingers make larger. */
class Zoomer(context: Context) : View(context) {
    var onTap: () -> Unit = {}

    /** The person looks closer, and the small copy is not enough any more. */
    var onClose: () -> Unit = {}

    private var picture: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val matrix = Matrix()
    private val fit = RectF()
    private var scale = 1f
    private var dx = 0f
    private var dy = 0f
    private val scroller = OverScroller(context)
    private var running: ValueAnimator? = null

    val zoomed get() = scale > 1.02f

    /** A sharper copy takes the place of the small one without a jump. */
    fun show(new: Bitmap?) {
        val fresh = picture == null
        picture = new
        if (fresh) reset()
        place()
    }

    fun reset() {
        running?.cancel()
        scroller.forceFinished(true)
        scale = 1f
        dx = 0f
        dy = 0f
        invalidate()
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) { reset(); place() }

    private fun place() {
        val p = picture ?: return invalidate()
        if (width == 0) return
        val part = minOf(width.toFloat() / p.width, height.toFloat() / p.height)
        val (w, h) = p.width * part to p.height * part
        fit.set((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val p = picture ?: return
        if (p.isRecycled) return
        matrix.setRectToRect(RectF(0f, 0f, p.width.toFloat(), p.height.toFloat()), fit, Matrix.ScaleToFit.CENTER)
        matrix.postScale(scale, scale, width / 2f, height / 2f)
        matrix.postTranslate(dx, dy)
        // Single points are shown as they are when somebody looks that close.
        paint.isFilterBitmap = scale * fit.width() / p.width < 6
        canvas.drawBitmap(p, matrix, paint)
    }

    private fun limitX() = ((fit.width() * scale - width) / 2).coerceAtLeast(0f)
    private fun limitY() = ((fit.height() * scale - height) / 2).coerceAtLeast(0f)

    private fun keep() {
        dx = dx.coerceIn(-limitX(), limitX())
        dy = dy.coerceIn(-limitY(), limitY())
    }

    /** True when the picture itself can still move this way, so that the page stays. */
    fun canMove(way: Float) = zoomed && if (way > 0) dx < limitX() - 1 else dx > -limitX() + 1

    private val fingers = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(detector: ScaleGestureDetector): Boolean {
            zoom(scale * detector.scaleFactor, detector.focusX, detector.focusY)
            return true
        }
    }).apply { isQuickScaleEnabled = false }

    private fun zoom(to: Float, x: Float, y: Float) {
        val before = scale
        scale = to.coerceIn(0.8f, 24f)
        val part = scale / before
        dx = (x - width / 2f) * (1 - part) + dx * part
        dy = (y - height / 2f) * (1 - part) + dy * part
        if (scale >= 1) keep()
        if (scale > 1.4f) onClose()
        invalidate()
    }

    private fun run(to: Float, x: Float, y: Float) {
        running?.cancel()
        running = ValueAnimator.ofFloat(scale, to).apply {
            duration = 260
            interpolator = PathInterpolator(0.3f, 0f, 0.1f, 1f)
            addUpdateListener { zoom(it.animatedValue as Float, x, y) }
            start()
        }
    }

    private val taps = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(event: MotionEvent): Boolean {
            scroller.forceFinished(true)
            return true
        }

        override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
            performClick()
            return true
        }

        override fun onDoubleTap(event: MotionEvent): Boolean {
            // First so large that the picture fills the screen, or three times.
            val full = maxOf(width / fit.width(), height / fit.height())
            run(if (zoomed) 1f else if (full > 1.3f) full else 3f, event.x, event.y)
            return true
        }

        override fun onScroll(first: MotionEvent?, now: MotionEvent, x: Float, y: Float): Boolean {
            if (!zoomed) return false
            dx -= x
            dy -= y
            keep()
            invalidate()
            return true
        }

        override fun onFling(first: MotionEvent?, now: MotionEvent, vx: Float, vy: Float): Boolean {
            if (!zoomed) return false
            scroller.fling(dx.toInt(), dy.toInt(), vx.toInt(), vy.toInt(), -limitX().toInt(), limitX().toInt(), -limitY().toInt(), limitY().toInt())
            postInvalidateOnAnimation()
            return true
        }
    })

    override fun computeScroll() {
        if (!scroller.computeScrollOffset()) return
        dx = scroller.currX.toFloat()
        dy = scroller.currY.toFloat()
        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        fingers.onTouchEvent(event)
        if (!fingers.isInProgress) taps.onTouchEvent(event)
        if ((event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) && scale < 1) run(1f, width / 2f, height / 2f)
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        onTap()
        return true
    }
}

/** Three pages side by side. A finger pushes them, and a push down closes the whole. */
class Pager(context: Context, private val make: (Int) -> View?, private val drop: (View) -> Unit) : android.view.ViewGroup(context) {
    var onPage: (Int) -> Unit = {}
    var onDown: () -> Unit = {}

    /** Tells whether the page needs the finger for itself. */
    var busy: (View, Float) -> Boolean = { _, _ -> false }
    var now = 0
        private set
    private val pages = HashMap<Int, View>()
    private val slop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var way = 0
    private var shift = 0f
    private var fall = 0f
    private var running: ValueAnimator? = null
    private var tracker: android.view.VelocityTracker? = null

    fun go(to: Int) {
        now = to
        shift = 0f
        fill()
    }

    fun page(i: Int = now): View? = pages[i]

    /** Everything is made anew, for example after a picture was deleted. */
    fun again(to: Int) {
        pages.values.forEach { removeView(it); drop(it) }
        pages.clear()
        go(to)
    }

    private fun fill() {
        for (i in pages.keys.filter { abs(it - now) > 1 }) pages.remove(i)!!.let { removeView(it); drop(it) }
        for (i in listOf(now, now + 1, now - 1)) if (i !in pages) make(i)?.let { pages[i] = it; addView(it) }
        place()
        onPage(now)
    }

    private fun place() {
        for ((i, page) in pages) {
            page.translationX = (i - now) * (width + GAP * resources.displayMetrics.density) + shift
            page.translationY = if (i == now) fall else 0f
            val part = if (i == now && height > 0) 1 - abs(fall) / height * 0.4f else 1f
            page.scaleX = part
            page.scaleY = part
            page.visibility = if (i == now || shift != 0f) VISIBLE else INVISIBLE
        }
        background?.alpha = if (height > 0) (255 * (1 - abs(fall) / height * 1.4f).coerceIn(0f, 1f)).toInt() else 255
    }

    override fun onMeasure(w: Int, h: Int) {
        setMeasuredDimension(MeasureSpec.getSize(w), MeasureSpec.getSize(h))
        val (wide, high) = MeasureSpec.makeMeasureSpec(measuredWidth, MeasureSpec.EXACTLY) to MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.EXACTLY)
        for (i in 0 until childCount) getChildAt(i).measure(wide, high)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) getChildAt(i).layout(0, 0, r - l, b - t)
        place()
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                running?.end()
                downX = event.x
                downY = event.y
                lastX = event.x
                way = 0
                tracker?.recycle()
                tracker = android.view.VelocityTracker.obtain()
            }
            MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1) {
                val (x, y) = event.x - downX to event.y - downY
                val page = pages[now]
                if (abs(x) > slop && abs(x) > abs(y) && page != null && !busy(page, x)) way = 1
                else if (y > slop && y > abs(x) * 1.5f && page != null && !busy(page, 0f)) way = 2
                lastX = event.x
            }
        }
        tracker?.addMovement(event)
        return way != 0
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        tracker?.addMovement(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (way == 1) {
                    val edge = pages[now - 1] == null && shift + event.x - lastX > 0 || pages[now + 1] == null && shift + event.x - lastX < 0
                    shift += (event.x - lastX) * if (edge) 0.35f else 1f
                } else if (way == 2) fall = (event.y - downY).coerceAtLeast(0f)
                lastX = event.x
                place()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.computeCurrentVelocity(1000)
                val (vx, vy) = (tracker?.xVelocity ?: 0f) to (tracker?.yVelocity ?: 0f)
                if (way == 2) {
                    if (fall > height / 6f || vy > 1800) onDown() else run(fall, 0f) { fall = it }
                } else {
                    val fast = 500 * resources.displayMetrics.density
                    val step = if ((shift < -width / 2.5f || vx < -fast) && shift < 0 && pages[now + 1] != null) 1 else if ((shift > width / 2.5f || vx > fast) && shift > 0 && pages[now - 1] != null) -1 else 0
                    if (step != 0) {
                        now += step
                        shift += step * (width + GAP * resources.displayMetrics.density)
                    }
                    run(shift, 0f, { if (step != 0) fill() }) { shift = it }
                }
                way = 0
            }
        }
        return true
    }

    private fun run(from: Float, to: Float, end: () -> Unit = {}, step: (Float) -> Unit) {
        running = ValueAnimator.ofFloat(from, to).apply {
            duration = 240
            interpolator = PathInterpolator(0.2f, 0.7f, 0.1f, 1f)
            addUpdateListener { step(it.animatedValue as Float); place() }
            addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(animation: android.animation.Animator) = end() })
            start()
        }
    }

    private companion object { const val GAP = 20 }
}
