package org.centumos.bar

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.BatteryManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs

/** Current, voltage and temperature on the lock screen while the phone charges. */
class ChargeInfo(private val context: Context, private val options: Options) {
    private var host: ViewGroup? = null
    private var text: TextView? = null
    private var battery: Intent? = null
    private val place = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> move() }

    fun host(lock: ViewGroup?) {
        host = lock
    }

    fun battery(intent: Intent) {
        battery = intent
        update()
    }

    fun update() {
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (options[Options.CHARGE_INFO] != 1 || !plugged || !locked) return stop()
        val view = text ?: create() ?: return
        view.text = describe(battery ?: return)
    }

    fun stop() {
        text?.let {
            host?.removeOnLayoutChangeListener(place)
            host?.removeView(it)
        }
        text = null
    }

    private fun create(): TextView? {
        val lock = host ?: return null
        val view = TextView(context).apply {
            // The lock screen is a ConstraintLayout, which needs an id on every child.
            id = View.generateViewId()
            textSize = 13f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        lock.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, context.dp(24f).toInt())
        lock.addOnLayoutChangeListener(place)
        text = view
        move()
        return view
    }

    private fun move() {
        text?.translationY = (host?.height ?: 0) - context.dp(140f)
    }

    private fun describe(intent: Intent): String {
        val manager = context.getSystemService(BatteryManager::class.java)
        val current = manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        // Drivers disagree about the unit. A phone never charges with less than 10 mA for long or with 10 000 A.
        val amperes = abs(current.toLong()) / if (abs(current.toLong()) > 10_000) 1_000_000f else 1_000f
        val volts = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f
        val degrees = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
        return String.format(Locale.getDefault(), "%.2f A  ·  %.2f V  ·  %.0f °C", amperes, volts, degrees)
    }
}
