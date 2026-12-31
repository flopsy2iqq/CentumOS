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
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.BatteryManager
import android.os.Bundle
import android.provider.AlarmClock
import android.text.format.DateFormat
import android.util.TypedValue
import android.widget.RemoteViews
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * The clock of the home screen. One hundred ticks show the battery, and at 80% they form the CentumOS mark.
 * The clock runs inside the launcher by itself. The ring is drawn again only when the level changes.
 */
class RingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = ids.forEach { draw(context, manager, it) }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        draw(context, manager, id)

    // The add-on reports every new battery level. Without a widget nobody listens, so nothing starts.
    override fun onEnabled(context: Context) = listen(context, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
    override fun onDisabled(context: Context) = listen(context, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)

    private fun listen(context: Context, state: Int) = context.packageManager.setComponentEnabledSetting(
        ComponentName(context, RingLevel::class.java), state, PackageManager.DONT_KILL_APP,
    )

    companion object {
        fun drawAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            manager.getAppWidgetIds(ComponentName(context, RingWidget::class.java)).forEach { draw(context, manager, it) }
        }

        private fun draw(context: Context, manager: AppWidgetManager, id: Int) {
            val options = manager.getAppWidgetOptions(id)
            val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
            val side = min(width, height).takeIf { it > 0 } ?: 240
            val battery = context.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = (battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) ?: 0).coerceIn(0, 100)
            val charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            val ink = if (lightWallpaper(context)) Color.rgb(0x1B, 0x1D, 0x21) else Color.rgb(0xE4, 0xE6, 0xE9)

            val views = RemoteViews(context.packageName, R.layout.ring_widget)
            views.setImageViewBitmap(R.id.ring, Ring.bitmap(480, level, ink))
            views.setTextViewText(
                R.id.level, context.getString(if (charging) R.string.ring_charging else R.string.ring_level, level),
            )
            val date = DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMMM")
            views.setCharSequence(R.id.date, "setFormat12Hour", date)
            views.setCharSequence(R.id.date, "setFormat24Hour", date)
            for ((view, share) in listOf(R.id.time to 0.20f, R.id.date to 0.055f, R.id.level to 0.055f)) {
                views.setTextViewTextSize(view, TypedValue.COMPLEX_UNIT_DIP, side * share)
                views.setTextColor(view, if (view == R.id.time) ink else ink and 0xFFFFFF or (0xB4 shl 24))
            }
            views.setOnClickPendingIntent(
                R.id.root, PendingIntent.getActivity(context, 2, Intent(AlarmClock.ACTION_SHOW_ALARMS), PendingIntent.FLAG_IMMUTABLE),
            )
            manager.updateAppWidget(id, views)
        }

        private fun lightWallpaper(context: Context): Boolean {
            val colors = WallpaperManager.getInstance(context).getWallpaperColors(WallpaperManager.FLAG_SYSTEM) ?: return false
            return colors.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT != 0
        }
    }
}

/** Gets the battery level from the add-on inside SystemUI, which hears it from Android anyway. */
class RingLevel : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = RingWidget.drawAll(context)
}

object Ring {
    private const val TICKS = 100
    private const val GAP = 20
    private const val LOW = 15
    private val RED = Color.rgb(0xE0, 0x5C, 0x4C)

    /** The first tick is at the lower end of the C, the next ones follow clockwise. */
    fun bitmap(size: Int, level: Int, ink: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val centre = size / 2f
        val lit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (level <= LOW) RED else ink
            strokeWidth = size * 0.0115f
        }
        val dim = Paint(lit).apply {
            color = ink
            alpha = 0x30
        }
        for (i in 0 until TICKS) {
            val angle = Math.toRadians(360.0 / TICKS * (GAP / 2 + 0.5 + i))
            val x = cos(angle).toFloat() * size
            val y = sin(angle).toFloat() * size
            canvas.drawLine(
                centre + x * 0.425f, centre + y * 0.425f, centre + x * 0.49f, centre + y * 0.49f, if (i < level) lit else dim,
            )
        }
        return bitmap
    }
}
