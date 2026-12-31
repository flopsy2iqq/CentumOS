package org.centumos.centum

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Gravity
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import android.window.TaskFpsCallback
import org.centumos.centum.core.Catalog
import java.io.File
import java.util.concurrent.Executor
import kotlin.math.roundToInt

/** One line with readings of the phone over every app. It works only while the screen is on. */
class InfoService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private val clocks = File("/sys/devices/system/cpu/cpufreq").listFiles().orEmpty()
        .filter { it.name.startsWith("policy") }.sorted().map { File(it, "scaling_cur_freq") }
    private var line: TextView? = null
    private var frames: Frames? = null

    private val tick = object : Runnable {
        override fun run() {
            show()
            main.postDelayed(this, 1000)
        }
    }
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_ON) resume() else pause()
        }
    }
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && "info_place" in key) line?.let { windows().updateViewLayout(it, params()) }
    }

    override fun onServiceConnected() {
        if (line != null) return
        val space = (6 * resources.displayMetrics.density).toInt()
        line = TextView(this).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.WHITE)
            setPadding(space, space / 3, space, space / 3)
            background = GradientDrawable().apply {
                setColor(0xB0101214.toInt())
                cornerRadius = space.toFloat()
            }
        }.also { windows().addView(it, params()) }
        centum.engine.listen(listener)
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_ON).apply { addAction(Intent.ACTION_SCREEN_OFF) })
        if (getSystemService(PowerManager::class.java).isInteractive) resume()
    }

    private fun windows() = getSystemService(WindowManager::class.java)

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        val top = (centum.engine.own("info_place") ?: Catalog.item("info_place").default) == "top"
        gravity = Gravity.CENTER_HORIZONTAL or if (top) Gravity.TOP else Gravity.BOTTOM
        // Next to the bars of the system, not over them.
        val bars = windows().currentWindowMetrics.windowInsets.getInsets(WindowInsets.Type.systemBars())
        fitInsetsTypes = 0
        y = if (top) bars.top else bars.bottom
        title = "CentumInfo"
    }

    private fun resume() {
        main.removeCallbacks(tick)
        main.post(tick)
    }

    private fun pause() {
        main.removeCallbacks(tick)
        frames?.stop()
        frames = null
    }

    private fun show() {
        val manager = getSystemService(ActivityManager::class.java)
        follow(manager)
        val parts = ArrayList<String>()
        frames?.rate?.let { parts += getString(R.string.info_fps, it) }
        clocks.mapNotNull { file -> runCatching { file.readText().trim().toLong() / 1_000_000f }.getOrNull() }
            .filter { it >= 0.05f }.takeIf { it.isNotEmpty() }
            ?.let { parts += getString(R.string.info_clock, it.joinToString("/") { value -> "%.1f".format(value) }) }
        val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
        parts += getString(R.string.info_free, "%.1f".format(memory.availMem / 1e9f))
        registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let {
            parts += getString(R.string.info_heat, (it.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f).roundToInt())
        }
        line?.text = parts.joinToString("  ")
    }

    /** Android counts frames for one task, so this moves the counter to the app in front. */
    private fun follow(manager: ActivityManager) {
        @Suppress("DEPRECATION")
        val task = runCatching { manager.getRunningTasks(1).firstOrNull()?.taskId }.getOrNull() ?: return
        if (frames?.task == task) return
        frames?.stop()
        frames = Frames(windows(), task, mainExecutor)
    }

    override fun onDestroy() {
        pause()
        line?.let {
            centum.engine.forget(listener)
            unregisterReceiver(screen)
            windows().removeView(it)
        }
        line = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit
    override fun onInterrupt() = Unit
}

/** Needs ACCESS_FPS_COUNTER, which only an app in the system image gets. Without it [rate] stays empty. */
private class Frames(private val windows: WindowManager, val task: Int, executor: Executor) : TaskFpsCallback() {
    var rate: Int? = null
        private set

    init {
        runCatching {
            WindowManager::class.java
                .getMethod("registerTaskFpsCallback", Int::class.java, Executor::class.java, TaskFpsCallback::class.java)
                .invoke(windows, task, executor, this)
        }
    }

    override fun onFpsReported(fps: Float) {
        rate = fps.roundToInt()
    }

    fun stop() {
        runCatching {
            WindowManager::class.java.getMethod("unregisterTaskFpsCallback", TaskFpsCallback::class.java).invoke(windows, this)
        }
    }
}
