package org.centumos.centum.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Air
import org.centumos.centum.core.Lock
import org.centumos.centum.core.Network
import org.centumos.centum.core.RootOutput
import org.centumos.centum.core.Wifi
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide

/** Wi-Fi without the location switched on: the network in use in numbers, and all others. */
class WifiActivity : Activity() {
    private lateinit var body: LinearLayout
    private var busy: String? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        body = column()
        page(getString(R.string.l_wifi), button(R.string.look_again) { load(true) }).addView(body, wide())
        fill(null)
    }

    private val again = Runnable { load(true) }

    override fun onResume() {
        super.onResume()
        load(false)
        body.postDelayed(again, 300)
    }

    override fun onPause() {
        body.removeCallbacks(again)
        super.onPause()
    }

    private fun load(scan: Boolean) = centum.background({ Wifi.read(scan) }) {
        if (isDestroyed) return@background
        if (it != null) return@background fill(it)
        open(Intent(Settings.ACTION_WIFI_SETTINGS))
        finish()
    }

    private fun fill(air: Air?) {
        body.removeAllViews()
        val row = line().apply { minimumHeight = dp(58); setPadding(dp(16), dp(8), dp(16), dp(8)) }
        val switch = Switch(this).apply { isChecked = air?.on ?: true; isClickable = false; isFocusable = false }
        row.addView(text(getString(if (air?.on == false) R.string.is_off else R.string.is_on), 16f), share())
        row.addView(switch, LinearLayout.LayoutParams(-2, dp(32)))
        row.contentDescription = getString(R.string.l_wifi)
        row.setOnClickListener {
            switch.isChecked = !switch.isChecked
            change(null) { Wifi.switch(switch.isChecked) }
        }
        body.addView(card(row), wide())
        if (air == null || !air.on) return

        air.name?.let { name ->
            body.addView(small(R.string.connected))
            val about = listOfNotNull(air.level?.let { getString(R.string.dbm, it) }, air.speed?.let { getString(R.string.mbps, it) }, air.frequency?.let { getString(if (it > 5900) R.string.ghz6 else if (it > 3000) R.string.ghz5 else R.string.ghz2) }, air.address)
            val id = air.networks.find { it.here }?.id
            body.addView(card(network(name, about.joinToString("  ·  "), air.level ?: -60) { if (id != null) known(name, id, true) }), wide())
        }
        val others = air.networks.filter { !it.here }
        body.addView(small(R.string.around))
        body.addView(
            if (others.isEmpty()) card(link(0, getString(R.string.nothing_around)).view)
            else card(*others.map { one -> network(one.name, about(one), one.level) { tapped(one) } }.toTypedArray()), wide(),
        )
        body.addView(card(link(R.drawable.ic_gear, getString(R.string.wifi_more), getString(R.string.wifi_more_about)) { open(Intent(Settings.ACTION_WIFI_SETTINGS)) }.view), wide(top = dp(12)))
    }

    private fun about(one: Network) = listOfNotNull(
        if (busy == one.name) getString(R.string.connecting) else if (one.id != null) getString(R.string.is_known) else null,
        getString(when (one.lock) { Lock.OPEN -> R.string.no_password; Lock.OTHER -> R.string.for_work; else -> R.string.with_password }), if (one.fast) getString(R.string.ghz5) else null,
    ).joinToString("  ·  ")

    private fun network(name: String, about: String, level: Int, act: () -> Unit): View {
        val link = link(0, name, about, act = act)
        link.view.addView(Strength(this, Wifi.strength(level)), 0, LinearLayout.LayoutParams(dp(26), dp(24)).apply { marginEnd = dp(14) })
        return link.view
    }

    private fun tapped(one: Network) {
        when {
            one.id != null -> known(one.name, one.id, false)
            one.lock == Lock.OTHER -> open(Intent(Settings.ACTION_WIFI_SETTINGS))
            one.lock == Lock.OPEN -> change(one.name) { Wifi.connect(one, "") }
            else -> {
                val field = EditText(this).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD; hint = getString(R.string.password); isSingleLine = true }
                val frame = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field) }
                AlertDialog.Builder(this).setTitle(one.name).setView(frame).setNegativeButton(android.R.string.cancel, null).setPositiveButton(R.string.connect) { _, _ ->
                    val password = field.text.toString()
                    if (password.length < 8) Toast.makeText(this, R.string.short_password, Toast.LENGTH_LONG).show() else change(one.name) { Wifi.connect(one, password) }
                }.show()
                field.requestFocus()
            }
        }
    }

    private fun known(name: String, id: Int, here: Boolean) = AlertDialog.Builder(this).setTitle(name).setMessage(if (here) R.string.forget_about else R.string.known_about).apply {
        setNeutralButton(R.string.forget) { _, _ -> change(null) { Wifi.forget(id) } }
        setNegativeButton(android.R.string.cancel, null)
        if (!here) setPositiveButton(R.string.connect) { _, _ -> change(name) { Wifi.connect(id) } }
    }.show().let { }

    /** The network answers a few seconds after the command, so the page looks again until it is there. */
    private fun change(name: String?, work: () -> RootOutput) {
        busy = name
        centum.background({
            val output = work()
            var air = Wifi.read()
            for (i in 1..10) {
                if (!output.ok || (if (name == null) i > 2 else air?.name == name)) break
                Thread.sleep(800)
                air = Wifi.read()
            }
            output to air
        }) { (output, air) ->
            busy = null
            if (isDestroyed) return@background
            if (!output.ok || "failed" in output.text.lowercase() || name != null && air?.name != name) Toast.makeText(this, getString(R.string.failed, output.text.trim().take(160).ifEmpty { getString(R.string.not_connected) }), Toast.LENGTH_LONG).show()
            fill(air)
        }
    }

    /** The strength of a network as a few lines that grow. */
    private class Strength(context: android.content.Context, private val value: Float) : View(context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeWidth = 1.8f * resources.displayMetrics.density; color = context.getColor(R.color.text) }

        override fun onDraw(canvas: Canvas) {
            val lit = (value * 6).toInt().coerceAtLeast(1)
            for (i in 0 until 6) {
                val x = line.strokeWidth + (width - 2 * line.strokeWidth) * i / 5
                line.alpha = if (i < lit) 255 else 50
                canvas.drawLine(x, height * 0.9f, x, height * (0.72f - 0.12f * i), line)
            }
        }
    }
}
