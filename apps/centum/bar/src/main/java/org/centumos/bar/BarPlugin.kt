package org.centumos.bar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
    private lateinit var cover: Cover

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) = safely {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    statusBar.battery(intent)
                    charge.battery(intent)
                    ring(intent)
                }
                Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
                Intent.ACTION_LOCALE_CHANGED -> statusBar.date()
                else -> {
                    if (intent.action == Intent.ACTION_SCREEN_ON) ring(null)
                    pulse.update()
                    charge.update()
                    cover.update()
                }
            }
        }
    }

    private var listening = false
    private var known = -1
    private var drawn = -1

    /** Tells the clock on the home screen about a new level, but only while somebody can see it. */
    private fun ring(intent: Intent?) {
        if (intent != null) {
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            known = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 2 + if (plugged) 1 else 0
        }
        if (known == drawn || !context.getSystemService(PowerManager::class.java).isInteractive) return
        drawn = known
        context.sendBroadcast(Intent().setClassName("org.centumos.centum", "org.centumos.centum.BatteryLevel"))
    }

    override fun onCreate(sysuiContext: Context, pluginContext: Context) {
        context = sysuiContext
        options = Options(context, main) { safely(::refresh) }
        statusBar = StatusBarParts(context, pluginContext, options, main)
        pulse = Pulse(context, options, main)
        charge = ChargeInfo(context, options)
        cover = Cover(context, options, main)
    }

    override fun setup(statusBar: View, navBar: View?) = safely {
        val lock = statusBar.findViewById<ViewGroup>(context.resources.getIdentifier("keyguard_root_view", "id", context.packageName))
        pulse.host(lock)
        charge.host(lock)
        cover.host(statusBar as? ViewGroup)
        options.start()
        listening = true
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
        cover.update()
    }

    override fun onDestroy() = safely {
        // Android may drop the add-on before the status bar was ready for it.
        if (listening) context.unregisterReceiver(receiver)
        listening = false
        options.stop()
        statusBar.stop()
        pulse.stop()
        charge.stop()
        cover.stop()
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
