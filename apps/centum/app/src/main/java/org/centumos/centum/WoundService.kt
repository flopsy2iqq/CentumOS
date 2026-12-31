package org.centumos.centum

import android.accessibilityservice.AccessibilityService
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import org.centumos.centum.core.Catalog
import org.centumos.centum.core.Slider

/** An invisible window over the damaged corner that swallows touches. It receives no events and reads no content. */
class WoundService : AccessibilityService() {
    private var shield: View? = null
    private val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && "wound_" in key) place()
    }

    override fun onServiceConnected() {
        centum.engine.listen(listener)
        place()
    }

    private fun place() {
        val windows = getSystemService(WindowManager::class.java)
        val params = WindowManager.LayoutParams(
            size("wound_width"), size("wound_height"),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSPARENT,
        )
        params.gravity = when (value("wound_corner")) {
            "tr" -> Gravity.TOP or Gravity.RIGHT
            "bl" -> Gravity.BOTTOM or Gravity.LEFT
            "br" -> Gravity.BOTTOM or Gravity.RIGHT
            else -> Gravity.TOP or Gravity.LEFT
        }
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        params.title = "CentumWound"
        val current = shield
        if (current == null) shield = View(this).also { windows.addView(it, params) }
        else windows.updateViewLayout(current, params)
    }

    private fun value(id: String) = centum.engine.own(id) ?: Catalog.item(id).default

    private fun size(id: String) =
        ((Catalog.item(id) as Slider).position(value(id)) * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        centum.engine.forget(listener)
        shield?.let { getSystemService(WindowManager::class.java).removeView(it) }
        shield = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) = Unit
    override fun onInterrupt() = Unit
}
