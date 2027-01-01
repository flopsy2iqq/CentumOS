package org.centumos.calendar

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.CalendarAlerts
import android.util.Log
import android.widget.RemoteViews
import java.time.LocalDate
import kotlin.concurrent.thread

/** Android counts the time of all reminders. This one only says them aloud. */
class Remind : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!Store(context).allowed()) return
        val wait = goAsync()
        thread(name = "remind") {
            try {
                when (intent.action) {
                    LATER -> later(context, intent)
                    DONE -> done(context, intent)
                    AGAIN -> tell(context, intent.getLongExtra("event", 0), intent.getLongExtra("begin", 0), intent.getLongExtra("end", 0), intent.getStringExtra("title").orEmpty(), intent.getStringExtra("place").orEmpty(), intent.getBooleanExtra("whole", false))
                    else -> due(context)
                }
            } catch (e: RuntimeException) {
                Log.w("CentumCalendar", "A reminder went wrong", e)
            } finally {
                wait.finish()
            }
        }
    }

    /** Everything that Android found due. What lies in the past by more than a day is not worth a noise. */
    private fun due(context: Context) {
        val now = System.currentTimeMillis()
        val columns = arrayOf(CalendarAlerts._ID, CalendarAlerts.EVENT_ID, CalendarAlerts.BEGIN, CalendarAlerts.END, CalendarAlerts.TITLE, CalendarAlerts.EVENT_LOCATION, CalendarAlerts.ALL_DAY, CalendarAlerts.SELF_ATTENDEE_STATUS)
        context.contentResolver.query(CalendarAlerts.CONTENT_URI, columns, "${CalendarAlerts.STATE} = ${CalendarAlerts.STATE_SCHEDULED} AND ${CalendarAlerts.ALARM_TIME} <= ?", arrayOf((now + 1000).toString()), null)?.use { c ->
            while (c.moveToNext()) {
                context.contentResolver.update(ContentUris.withAppendedId(CalendarAlerts.CONTENT_URI, c.getLong(0)), ContentValues().apply { put(CalendarAlerts.STATE, CalendarAlerts.STATE_FIRED); put(CalendarAlerts.RECEIVED_TIME, now); put(CalendarAlerts.NOTIFY_TIME, now) }, null, null)
                if (c.getLong(3) < now - 24 * 3600_000 || c.getInt(7) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                tell(context, c.getLong(1), c.getLong(2), c.getLong(3), c.getString(4).orEmpty(), c.getString(5).orEmpty(), c.getInt(6) != 0)
            }
        }
    }

    private fun tell(context: Context, id: Long, begin: Long, end: Long, title: String, place: String, whole: Boolean) {
        val notes = context.getSystemService(NotificationManager::class.java)
        notes.createNotificationChannel(NotificationChannel("remind", context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH))
        val event = Event(id, begin, end, title, allDay = whole)
        val code = (id * 31 + begin / 60_000).toInt()
        fun order(action: String) = PendingIntent.getBroadcast(
            context, code, Intent(context, Remind::class.java).setAction(action).setData(Uri.parse("remind:$id/$begin")).putExtra("event", id).putExtra("begin", begin).putExtra("end", end).putExtra("title", title).putExtra("place", place).putExtra("whole", whole),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val day = event.first(java.time.ZoneId.systemDefault())
        val text = listOf(if (day == LocalDate.now()) "" else EventActivity.day(context, day), EventActivity.time(context, event), place).filter { it.isNotEmpty() }.joinToString("  ·  ")
        val note = Notification.Builder(context, "remind").setSmallIcon(R.drawable.ic_month).setContentTitle(title.ifEmpty { context.getString(R.string.no_title) }).setContentText(text).setCategory(Notification.CATEGORY_EVENT)
            .setWhen(begin).setShowWhen(!whole).setUsesChronometer(!whole && begin > System.currentTimeMillis() && begin - System.currentTimeMillis() < 3600_000).setChronometerCountDown(true).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, code, EventActivity.of(context, id, begin, end), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            .addAction(Notification.Action.Builder(null, context.getString(R.string.later), order(LATER)).build())
        if (place.isNotBlank()) note.addAction(Notification.Action.Builder(null, context.getString(R.string.on_map), PendingIntent.getActivity(context, code, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))), PendingIntent.FLAG_IMMUTABLE)).build())
        else note.addAction(Notification.Action.Builder(null, context.getString(R.string.ready), order(DONE)).build())
        notes.notify("$id/$begin", 1, note.build())
    }

    private fun done(context: Context, intent: Intent) = context.getSystemService(NotificationManager::class.java).cancel("${intent.getLongExtra("event", 0)}/${intent.getLongExtra("begin", 0)}", 1)

    private fun later(context: Context, intent: Intent) {
        done(context, intent)
        val again = Intent(intent).setComponent(ComponentName(context, Remind::class.java)).setAction(AGAIN)
        context.getSystemService(AlarmManager::class.java).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 10 * 60_000, PendingIntent.getBroadcast(context, intent.getLongExtra("event", 0).toInt(), again, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    companion object {
        const val LATER = "later"
        const val DONE = "done"
        const val AGAIN = "again"
    }
}

/** The next days on the home screen. */
class CalendarWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        // The calendar changed, or a new day began.
        if (intent.action != AppWidgetManager.ACTION_APPWIDGET_UPDATE) update(context)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    companion object {
        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, CalendarWidget::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, view(context))
        }

        fun view(context: Context): RemoteViews {
            val store = Store(context)
            val zone = java.time.ZoneId.systemDefault()
            val today = LocalDate.now()
            val events = if (store.allowed()) store.events(today, today.plusDays(14)).filter { it.allDay || it.end > System.currentTimeMillis() }.sortedWith(compareBy({ maxOf(it.first(zone), today) }, { !it.allDay }, { it.begin })).take(25) else emptyList()
            val items = RemoteViews.RemoteCollectionItems.Builder().setHasStableIds(false).setViewTypeCount(1)
            var last: LocalDate? = null
            events.forEachIndexed { i, one ->
                val day = maxOf(one.first(zone), today)
                items.addItem(i.toLong(), RemoteViews(context.packageName, R.layout.widget_row).apply {
                    setTextViewText(R.id.day, if (day == last) "" else if (day == today) context.getString(R.string.today) else day.format(java.time.format.DateTimeFormatter.ofPattern("EE d", java.util.Locale.getDefault())))
                    setTextViewText(R.id.title, one.title)
                    setTextViewText(R.id.time, EventActivity.time(context, one))
                    setInt(R.id.color, "setBackgroundColor", one.color)
                    setOnClickFillInIntent(R.id.row, Intent().setAction(Intent.ACTION_VIEW).setData(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, one.id)).putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, one.begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, one.end))
                })
                last = day
            }
            return RemoteViews(context.packageName, R.layout.widget).apply {
                setTextViewText(R.id.heading, today.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, d MMMM", java.util.Locale.getDefault())).replaceFirstChar(Char::uppercaseChar))
                setRemoteAdapter(R.id.list, items.build())
                setEmptyView(R.id.list, R.id.empty)
                // The list fills in which event it is, so this intent has to stay open for changes. It can only lead to the own page.
                setPendingIntentTemplate(R.id.list, PendingIntent.getActivity(context, 1, Intent(context, EventActivity::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
                setOnClickPendingIntent(R.id.add, PendingIntent.getActivity(context, 2, Intent(context, EventActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
                setOnClickPendingIntent(R.id.heading, PendingIntent.getActivity(context, 3, Intent(context, CalendarActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            }
        }
    }
}
