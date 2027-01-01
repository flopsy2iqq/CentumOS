package org.centumos.clock

import android.animation.ValueAnimator
import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.centumos.kit.Ring
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.pressable
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.ZonedDateTime
import kotlin.random.Random

/** What a person sees who just woke up: the time, a large field for a pause, and a ring to hold for the end. */
class RingActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var clock: TextView
    private lateinit var title: TextView
    private lateinit var later: TextView
    private lateinit var ring: Ring
    private lateinit var hint: TextView
    private lateinit var sum: EditText
    private var answer = 0
    private var hold: ValueAnimator? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = column().apply { gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(24), dp(24), dp(24), dp(24)) }
        root.addView(View(this), wide(0).apply { weight = 1f })
        clock = text("", 84f, R.color.silver).apply { gravity = Gravity.CENTER; typeface = android.graphics.Typeface.create("sans-serif-thin", android.graphics.Typeface.NORMAL); fontFeatureSettings = "tnum" }
        root.addView(clock, wide())
        title = text("", 20f, R.color.ash).apply { gravity = Gravity.CENTER }
        root.addView(title, wide())
        root.addView(View(this), wide(0).apply { weight = 1f })
        later = button(R.string.later) { RingService.running?.later(false) }.apply {
            textSize = 20f
            setTextColor(getColor(R.color.silver))
            minHeight = dp(120)
            background = pressable(0xFF1C1E21.toInt(), 32)
        }
        root.addView(later, wide())
        sum = EditText(this).apply {
            visibility = View.GONE
            inputType = InputType.TYPE_CLASS_NUMBER
            gravity = Gravity.CENTER
            textSize = 28f
            setTextColor(getColor(R.color.silver))
            setHintTextColor(getColor(R.color.ash))
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(text: android.text.Editable) { if (text.toString() == answer.toString()) RingService.running?.stop() }
            })
        }
        root.addView(sum, wide(top = dp(16)))
        ring = object : Ring(this@RingActivity, getColor(R.color.silver)) {
            override fun performClick(): Boolean {
                // For a screen reader a tap is enough. Fingers that only brush the ring do nothing.
                if (getSystemService(android.view.accessibility.AccessibilityManager::class.java).isTouchExplorationEnabled) held()
                return super.performClick()
            }
        }.apply {
            contentDescription = getString(R.string.stop)
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> press(true)
                    MotionEvent.ACTION_UP -> { press(false); view.performClick() }
                    MotionEvent.ACTION_CANCEL -> press(false)
                }
                true
            }
        }
        root.addView(ring, LinearLayout.LayoutParams(dp(120), dp(120)).apply { topMargin = dp(36) })
        hint = text(getString(R.string.hold), 14f, R.color.ash).apply { gravity = Gravity.CENTER }
        root.addView(hint, wide(top = dp(10)))
        show(root, dark = true)
    }

    private fun press(on: Boolean) {
        hold?.cancel()
        ring.isPressed = on
        if (!on) {
            ring.progress = null
            return
        }
        hold = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900
            interpolator = LinearInterpolator()
            addUpdateListener {
                val now = it.animatedValue as Float
                ring.progress = now
                if (now == 1f && ring.isPressed) {
                    ring.isPressed = false
                    ring.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                    held()
                }
            }
            start()
        }
    }

    private fun held() {
        if (RingService.ring?.alarm?.sum != true) return RingService.running?.stop().let { }
        val (a, b) = Random.nextInt(13, 90) to Random.nextInt(13, 90)
        answer = a + b
        sum.setText("")
        sum.hint = "$a + $b"
        sum.visibility = View.VISIBLE
        sum.requestFocus()
        sum.post { getSystemService(InputMethodManager::class.java).showSoftInput(sum, 0) }
        hint.text = getString(R.string.solve)
    }

    private val bind = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            val now = RingService.ring ?: return finish()
            val time = ZonedDateTime.now()
            title.text = now.title(this@RingActivity)
            if (now.timer != null) {
                clock.text = ClockActivity.length(-now.timer.rest(System.currentTimeMillis()).coerceAtMost(0))
                later.text = getString(R.string.one_more)
            } else {
                clock.text = ClockActivity.time(this@RingActivity, time.hour, time.minute)
                later.text = getString(R.string.later_by, now.alarm?.pause ?: 10)
            }
            main.postDelayed(this, 1000)
        }
    }

    override fun onStart() {
        super.onStart()
        RingService.listener = { bind.run() }
        bind.run()
    }

    override fun onStop() {
        RingService.listener = null
        main.removeCallbacks(bind)
        super.onStop()
    }

    /** The keys at the side give a pause, because they can be found in the dark. */
    override fun onKeyDown(code: Int, event: KeyEvent): Boolean {
        if (code != KeyEvent.KEYCODE_VOLUME_DOWN && code != KeyEvent.KEYCODE_VOLUME_UP) return super.onKeyDown(code, event)
        if (event.repeatCount == 0) RingService.running?.later(false)
        return true
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() = Unit
}
