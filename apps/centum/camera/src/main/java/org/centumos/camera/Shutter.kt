package org.centumos.camera

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import org.centumos.kit.ButtonRole
import org.centumos.kit.R
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The shutter button: a disc inside a hundred thin lines. At rest the lines draw the mark of CentumOS. While something is
 * going on they fill up: with the seconds of the timer, with the pictures of a series, with the seconds of a film.
 */
class Shutter(context: Context) : View(context) {
    enum class Look { PHOTO, FILM, FILMING }

    var look = Look.PHOTO
        set(value) {
            if (field == value) return
            field = value
            animate(if (value == Look.FILMING) 1f else 0f)
        }

    /** From 0 to 1. Null is rest. */
    var progress: Float? = null
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    private val silver = context.getColor(R.color.silver)
    private val red = context.getColor(R.color.red)
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val density = resources.displayMetrics.density
    private var square = 0f
    private var running: ValueAnimator? = null

    init {
        isClickable = true
        isLongClickable = true
        isHapticFeedbackEnabled = true
        accessibilityDelegate = ButtonRole
    }

    private fun animate(to: Float) {
        running?.cancel()
        running = ValueAnimator.ofFloat(square, to).apply {
            duration = 220
            interpolator = PathInterpolator(0.3f, 0f, 0.1f, 1f)
            addUpdateListener {
                square = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        val centre = width / 2f
        val middle = height / 2f
        val radius = min(centre, middle)
        val lit = progress?.let { (it * 100).toInt() } ?: 80
        for (i in 0 until 100) {
            val major = i % 10 == 0
            // At rest the first line is at the lower end of the C. A process starts at the top, like a clock.
            val angle = Math.toRadians(if (progress == null) 3.6 * (10.5 + i) else 3.6 * i - 90)
            val x = cos(angle).toFloat()
            val y = sin(angle).toFloat()
            line.color = if (look == Look.FILMING) red else silver
            line.alpha = if (i < lit) (if (major) 0xF2 else 0xB0) else 0x2E
            line.strokeWidth = density * if (major) 1.5f else 1.1f
            val from = radius * if (major) 0.85f else 0.89f
            val to = radius * 0.97f
            canvas.drawLine(centre + x * from, middle + y * from, centre + x * to, middle + y * to, line)
        }
        disc.color = if (look == Look.PHOTO) silver else red
        disc.alpha = if (isEnabled) 255 else 110
        val side = radius * (0.72f - 0.38f * square) * if (isPressed) 0.93f else 1f
        val corner = side * (1 - 0.72f * square)
        canvas.drawRoundRect(centre - side, middle - side, centre + side, middle + side, corner, corner, disc)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    /** Called when a finger leaves the button after a long press. */
    var onLetGo: () -> Unit = {}

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) onLetGo()
        return super.onTouchEvent(event)
    }
}
