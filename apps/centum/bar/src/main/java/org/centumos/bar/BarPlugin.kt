package org.centumos.bar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import com.android.systemui.plugins.OverlayPlugin
import com.android.systemui.plugins.annotations.Requires

/**
 * Adds the parts of Centum to the windows SystemUI already has: the status bar, the lock screen and the navigation bar.
 * Nothing here has a timer. The parts react to events the system sends anyway.
 */
@Requires(target = OverlayPlugin::class, version = OverlayPlugin.VERSION)
class BarPlugin : OverlayPlugin {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var context: Context
    private lateinit var options: Options
    private lateinit var statusBar: StatusBarParts
    private lateinit var pulse: Pulse
    private lateinit var charge: ChargeInfo

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = safely {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    statusBar.battery(intent)
                    charge.battery(intent)
                }
                Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_LOCALE_CHANGED -> statusBar.date()
                else -> {
                    pulse.update()
                    charge.update()
                }
            }
        }
    }

    override fun onCreate(sysuiContext: Context, pluginContext: Context) {
        context = sysuiContext
        options = Options(context, main) { safely(::refresh) }
        statusBar = StatusBarParts(context, pluginContext, options, main)
        pulse = Pulse(context, options, main)
        charge = ChargeInfo(context, options)
    }

    override fun setup(statusBar: View, navBar: View?) = safely {
        val lock = statusBar.findViewById<ViewGroup>(context.resources.getIdentifier("keyguard_root_view", "id", context.packageName))
        pulse.host(lock)
        charge.host(lock)
        options.start()
        context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_DATE_CHANGED)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_LOCALE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }, null, main, Context.RECEIVER_EXPORTED)
        refresh()
    }

    private fun refresh() {
        statusBar.refresh()
        pulse.update()
        charge.update()
    }

    override fun onDestroy() = safely {
        context.unregisterReceiver(receiver)
        options.stop()
        statusBar.stop()
        pulse.stop()
        charge.stop()
    }
}

/** A fault here must never take SystemUI down with it. */
inline fun safely(block: () -> Unit) {
    try {
        block()
    } catch (e: Exception) {
        Log.e("CentumBar", "Skipped", e)
    }
}
