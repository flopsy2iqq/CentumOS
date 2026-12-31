package org.centumos.bar

import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.provider.Settings

/** Reads the options that the Centum app writes and reports changes. */
class Options(private val context: Context, handler: Handler, private val changed: () -> Unit) {
    private val observer = object : ContentObserver(handler) {
        override fun onChange(self: Boolean, uri: Uri?) = changed()
    }

    fun start() = KEYS.forEach {
        context.contentResolver.registerContentObserver(Settings.Secure.getUriFor(it), false, observer)
    }

    fun stop() = context.contentResolver.unregisterContentObserver(observer)

    operator fun get(key: String, default: Int = 0) = Settings.Secure.getInt(context.contentResolver, key, default)

    companion object {
        const val BATTERY = "centum_battery_bar"
        const val BATTERY_SIZE = "centum_battery_bar_size"
        const val BATTERY_COLOR = "centum_battery_bar_color"
        const val BATTERY_FROM = "centum_battery_bar_from"
        const val MARK = "centum_mark"
        const val DATE = "centum_date"
        const val BRIGHTNESS = "centum_bar_brightness"
        const val PULSE = "centum_pulse"
        const val CHARGE_INFO = "centum_lock_charge"
        const val COVER = "centum_cover"
        const val EDGE = "centum_edge"
        private val KEYS = listOf(
            BATTERY, BATTERY_SIZE, BATTERY_COLOR, BATTERY_FROM, MARK, DATE, BRIGHTNESS, PULSE, CHARGE_INFO, COVER,
        )
    }
}

/** A hidden constant of WindowManager. SystemUI may use this window type. */
const val TYPE_SECURE_SYSTEM_OVERLAY = 2015

fun Context.dp(value: Float) = value * resources.displayMetrics.density

fun Context.accent() = getColor(android.R.color.system_accent1_300)
