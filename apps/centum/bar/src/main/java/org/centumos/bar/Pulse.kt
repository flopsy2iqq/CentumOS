package org.centumos.bar

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.PowerManager
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max

/** Bars that move with the music. It listens only while music plays, the screen is on and the bars can be seen. */
class Pulse(private val context: Context, private val options: Options, private val main: Handler) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var lock: ViewGroup? = null
    private val views = ArrayList<PulseView>()
    private var visualizer: Visualizer? = null
    private var registered = false
    private var strip: FrameLayout? = null
    private var shown = Pair(false, false)
    private val settle = Runnable { safely(::look) }

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) = safely {
            look()
            // The system reports a player a moment before its sound starts or stops.
            main.removeCallbacks(settle)
            main.postDelayed(settle, 700)
        }
    }

    fun host(lock: ViewGroup?) {
        this.lock = lock
    }

    fun update() {
        val wanted = options[Options.PULSE] != 0
        if (wanted != registered) {
            if (wanted) audio.registerAudioPlaybackCallback(playback, main) else audio.unregisterAudioPlaybackCallback(playback)
            registered = wanted
        }
        look()
    }

    fun stop() {
        main.removeCallbacks(settle)
        if (registered) audio.unregisterAudioPlaybackCallback(playback)
        registered = false
        hide()
    }

    /** Since Android 15 the navigation bar can belong to the launcher, so the bars get a window of their own there. */
    private fun navigation(): ViewGroup {
        strip?.let { return it }
        val windows = context.getSystemService(WindowManager::class.java)
        val inset = windows.currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.navigationBars()).bottom
        val params = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, max(inset, context.dp(24f).toInt()), TYPE_SECURE_SYSTEM_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        )
        params.gravity = Gravity.BOTTOM
        params.fitInsetsTypes = 0
        params.title = "CentumPulse"
        return FrameLayout(context).also {
            windows.addView(it, params)
            strip = it
        }
    }

    private fun look() {
        val mode = options[Options.PULSE]
        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val on = context.getSystemService(PowerManager::class.java).isInteractive
        val playing = registered && on && audio.isMusicActive
        val wanted = Pair(playing && mode and 1 != 0 && locked, playing && mode and 2 != 0 && !locked)
        if (wanted == shown) return
        hide()
        val targets = listOfNotNull(lock.takeIf { wanted.first }, if (wanted.second) navigation() else null)
        if (targets.isEmpty()) return
        shown = wanted
        targets.forEach { host ->
            val view = PulseView(context).apply { id = View.generateViewId() }
            val height = if (host === lock) context.dp(96f).toInt() else ViewGroup.LayoutParams.MATCH_PARENT
            host.addView(view, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height))
            if (host === lock) {
                view.translationY = host.height - context.dp(96f)
                // The lock screen has text in the same place.
                view.alpha = 0.45f
            }
            views += view
        }
        listen()
    }

    private fun listen() {
        visualizer = Visualizer(0).apply {
            captureSize = Visualizer.getCaptureSizeRange()[0].coerceAtLeast(128)
            setDataCaptureListener(object : Visualizer.OnDataCaptureListener {
                override fun onWaveFormDataCapture(v: Visualizer, data: ByteArray, rate: Int) = Unit
                override fun onFftDataCapture(v: Visualizer, data: ByteArray, rate: Int) = views.forEach { it.feed(data) }
            }, Visualizer.getMaxCaptureRate().coerceAtMost(20_000), false, true)
            enabled = true
        }
        Log.i("CentumBar", "Pulse in ${views.size} places")
    }

    private fun hide() {
        visualizer?.release()
        visualizer = null
        views.forEach { (it.parent as? ViewGroup)?.removeView(it) }
        views.clear()
        strip?.let { context.getSystemService(WindowManager::class.java).removeViewImmediate(it) }
        strip = null
        shown = Pair(false, false)
    }
}

class PulseView(context: Context) : View(context) {
    private val levels = FloatArray(BARS)
    private val paint = Paint().apply {
        color = context.accent()
        alpha = 170
    }

    /** [data] has pairs of real and imaginary parts, the first pair is special and skipped. */
    fun feed(data: ByteArray) {
        val pairs = data.size / 2 - 1
        for (bar in 0 until BARS) {
            // Low notes get more bars than high ones, as the ear hears them.
            val from = (pairs * (bar / BARS.toFloat()).let { it * it }).toInt()
            val to = max(from + 1, (pairs * ((bar + 1) / BARS.toFloat()).let { it * it }).toInt())
            var peak = 0f
            for (i in from until minOf(to, pairs)) {
                peak = max(peak, hypot(data[2 * i + 2].toFloat(), data[2 * i + 3].toFloat()))
            }
            val now = (ln(1 + peak) / LOUD).coerceIn(0f, 1f)
            levels[bar] = max(now, levels[bar] * 0.72f)
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val step = width / BARS.toFloat()
        val thick = step * 0.42f
        for (bar in 0 until BARS) {
            val x = step * bar + (step - thick) / 2
            canvas.drawRect(x, height * (1 - levels[bar]), x + thick, height.toFloat(), paint)
        }
    }

    private companion object {
        const val BARS = 32
        const val LOUD = 5.2f
    }
}
