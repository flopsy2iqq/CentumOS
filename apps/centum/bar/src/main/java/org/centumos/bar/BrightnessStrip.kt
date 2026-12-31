package org.centumos.bar

import android.annotation.SuppressLint
import android.content.Context
import android.provider.Settings
import android.provider.Settings.System.SCREEN_BRIGHTNESS
import android.provider.Settings.System.SCREEN_BRIGHTNESS_MODE
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import kotlin.math.abs
import kotlin.math.pow

/**
 * Changes the brightness with a slide along the status bar. Every touch still goes to the status bar until the slide is
 * clearly sideways, so the shade opens as before.
 */
@SuppressLint("ViewConstructor")
class BrightnessStrip(context: Context, private val bar: ViewGroup) : View(context) {
    private var startX = 0f
    private var startY = 0f
    private var start = 0f
    private var sliding = false
    private var automatic = false
    private var last = Float.NaN

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                sliding = false
            }
            MotionEvent.ACTION_MOVE -> {
                val x = event.x - startX
                if (!sliding && abs(x) > context.dp(28f) && abs(x) > 2 * abs(event.y - startY)) {
                    sliding = true
                    val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                    bar.onTouchEvent(cancel)
                    cancel.recycle()
                    startX = event.x
                    start = read()
                }
                if (sliding) safely { write((start + (event.x - startX) / width).coerceIn(0f, 1f)) }
            }
        }
        if (!sliding) bar.onTouchEvent(event)
        return true
    }

    /** Position from 0 to 1 on a scale that looks even to the eye. */
    private fun read(): Float {
        val resolver = context.contentResolver
        automatic = Settings.System.getInt(resolver, SCREEN_BRIGHTNESS_MODE, 0) == 1
        last = Float.NaN
        return if (automatic) (Settings.System.getFloat(resolver, ADJUSTMENT, 0f) + 1) / 2
        else (Settings.System.getInt(resolver, SCREEN_BRIGHTNESS, 128) / 255f).pow(1 / EYE)
    }

    private fun write(position: Float) {
        if (abs(position - last) < 0.01f) return
        last = position
        val resolver = context.contentResolver
        if (automatic) Settings.System.putFloat(resolver, ADJUSTMENT, position * 2 - 1)
        else Settings.System.putInt(resolver, SCREEN_BRIGHTNESS, (1 + 254 * position.pow(EYE)).toInt())
    }

    private companion object {
        const val EYE = 2.2f
        const val ADJUSTMENT = "screen_auto_brightness_adj"
    }
}
