package org.centumos.centum

import android.app.PendingIntent
import android.app.WallpaperColors
import android.app.WallpaperManager
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.BatteryManager
import android.os.Bundle
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.util.TypedValue.COMPLEX_UNIT_DIP
import android.util.Log
import android.widget.RemoteViews
import org.centumos.centum.core.Catalog
import java.util.Locale
import kotlin.math.min

/**
 * The clock of the home screen in four looks. One hundred thin lines show the battery.
 * The time runs inside the launcher by itself. The lines are drawn again only when the level changes.
 */
class ClockWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { draw(context, manager, it) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        draw(context, manager, id)

    // The add-on reports every new battery level. Without a widget nobody listens, so nothing starts.
    override fun onEnabled(context: Context) = listen(context, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
    override fun onDisabled(context: Context) = listen(context, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

    private fun listen(context: Context, state: Int) = context.packageManager.setComponentEnabledSetting(
        ComponentName(context, BatteryLevel::class.java), state, PackageManager.DONT_KILL_APP,
    )

    companion object {
        fun drawAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, ClockWidget::class.java)).forEach { draw(context, manager, it) }
        }

        private fun draw(context: Context, manager: AppWidgetManager, id: Int) {
            val options = manager.getAppWidgetOptions(id)
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 } ?: 340
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 } ?: 200
            val battery = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = (battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0).coerceIn(0, 100)
            val look = context.centum.engine.own("clock_look") ?: Catalog.item("clock_look").default
            val tap = PendingIntent.getActivity(context, 2, Intent(AlarmClock.ACTION_SHOW_ALARMS), PendingIntent.FLAG_IMMUTABLE)
            // Android limits the pictures of a widget by the size of the screen. A coarser picture is better than none.
            for (detail in listOf(1f, 0.6f)) {
                val views = Drawer(context, width, height, level, detail).views(look)
                views.setOnClickPendingIntent(R.id.root, tap)
                try {
                    return manager.updateAppWidget(id, views)
                } catch (e: IllegalArgumentException) {
                    Log.w("Centum", "The picture of the clock is too large", e)
                }
            }
        }
    }
}

/** Fills one look. Sizes are in dp and follow the size of the widget. */
private class Drawer(private val context: Context, private val width: Int, private val height: Int, private val level: Int, detail: Float) {
    private val light = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        ?.let { it.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0 } == true
    private val ink = if (light) Color.rgb(0x16, 0x18, 0x1C) else Color.rgb(0xE6, 0xE8, 0xEC)
    private val soft = ink and 0xFFFFFF or (0xB8 shl 24)
    private val lines = Lines(context.resources.displayMetrics.density * detail, ink)

    fun views(look: String): RemoteViews = when (look) {
        "stack" -> make(R.layout.clock_stack) {
            // A line of this font is 1.24 times as high as its size, and two of them have to fit.
            val size = min(width * 0.36f, height * 0.39f)
            setTextViewTextSize(R.id.time, COMPLEX_UNIT_DIP, size)
            setTextViewTextSize(R.id.minutes, COMPLEX_UNIT_DIP, size)
            if (light) {
                setTextColor(R.id.time, ink)
                setTextColor(R.id.minutes, soft)
            }
            setImageViewBitmap(R.id.lines, lines.column(level, height * 0.80f))
            date("EEEdMMMM", R.id.date)
        }
        "dial" -> make(R.layout.clock_dial) {
            val side = min(width, height).toFloat()
            setTextViewTextSize(R.id.time, COMPLEX_UNIT_DIP, side * 0.175f)
            setTextColor(R.id.time, ink)
            setImageViewBitmap(R.id.lines, lines.dial(level, side))
            date("EEEd", R.id.date)
        }
        "quiet" -> make(R.layout.clock_quiet) {
            setTextViewTextSize(R.id.time, COMPLEX_UNIT_DIP, min(width * 0.205f, height * 0.50f))
            setTextColor(R.id.time, ink)
            date("EEEEdMMMM", R.id.date)
        }
        else -> make(R.layout.clock_scale) {
            setTextViewTextSize(R.id.time, COMPLEX_UNIT_DIP, min(width * 0.235f, height * 0.45f))
            setTextColor(R.id.time, ink)
            setImageViewBitmap(R.id.lines, lines.scale(level, width - 12f, 30f))
            setTextViewText(R.id.level, level.toString())
            setTextColor(R.id.level, soft)
            date("EEEdMMMM", R.id.date)
        }
    }

    private fun make(layout: Int, fill: RemoteViews.() -> Unit) = RemoteViews(context.packageName, layout).apply(fill)

    private fun RemoteViews.date(skeleton: String, view: Int) {
        val pattern = DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton)
        setCharSequence(view, "setFormat12Hour", pattern)
        setCharSequence(view, "setFormat24Hour", pattern)
        setTextColor(view, soft)
    }
}

/** Gets the battery level from the add-on inside SystemUI, which hears it from Android anyway. */
class BatteryLevel : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = ClockWidget.drawAll(context)
}
