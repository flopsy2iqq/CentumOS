package org.centumos.clock

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.time.ZonedDateTime

/** Tells Android when to wake the phone. */
object Plan {
    const val ALARM = "org.centumos.clock.ALARM"
    const val TIMER = "org.centumos.clock.TIMER"

    private fun ring(context: Context, action: String, id: Int) = PendingIntent.getBroadcast(
        context, 0, Intent(context, AlarmReceiver::class.java).setAction(action).setData(Uri.fromParts("id", id.toString(), null)), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun page(context: Context, tab: Int) =
        PendingIntent.getActivity(context, 10 + tab, Intent(context, ClockActivity::class.java).putExtra(ClockActivity.TAB, tab), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun set(context: Context, alarm: Alarm) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val ring = ring(context, ALARM, alarm.id)
        val next = alarm.next(ZonedDateTime.now())
        // The phone shows this kind in the shade and never delays it.
        if (next == null) manager.cancel(ring) else manager.setAlarmClock(AlarmManager.AlarmClockInfo(next.toInstant().toEpochMilli(), page(context, 0)), ring)
    }

    fun drop(context: Context, alarm: Alarm) = context.getSystemService(AlarmManager::class.java).cancel(ring(context, ALARM, alarm.id))

    fun set(context: Context, timer: Timer) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val notes = context.getSystemService(NotificationManager::class.java)
        val ring = ring(context, TIMER, timer.id)
        if (timer.end == 0L) {
            manager.cancel(ring)
            notes.cancel("timer", timer.id)
            return
        }
        manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.end, ring)
        notes.createNotificationChannel(NotificationChannel("timers", context.getString(R.string.timers), NotificationManager.IMPORTANCE_LOW))
        // Android counts down by itself here, so nothing of this app has to run.
        notes.notify("timer", timer.id, Notification.Builder(context, "timers").setSmallIcon(R.drawable.ic_timer)
            .setContentTitle(timer.name.ifEmpty { context.getString(R.string.timer) }).setContentIntent(page(context, 2)).setOngoing(true).setOnlyAlertOnce(true)
            .setUsesChronometer(true).setChronometerCountDown(true).setWhen(timer.end).setShowWhen(true).build())
    }

    fun showWatch(context: Context, watch: Watch, on: Boolean) {
        val notes = context.getSystemService(NotificationManager::class.java)
        if (!on || watch.start == 0L) return notes.cancel("watch", 0)
        notes.createNotificationChannel(NotificationChannel("timers", context.getString(R.string.timers), NotificationManager.IMPORTANCE_LOW))
        notes.notify("watch", 0, Notification.Builder(context, "timers").setSmallIcon(R.drawable.ic_watch).setContentTitle(context.getString(R.string.watch))
            .setContentIntent(page(context, 3)).setOngoing(true).setOnlyAlertOnce(true).setUsesChronometer(true).setWhen(watch.start).setShowWhen(true).build())
    }

    /** After a restart, an update or a change of the time. */
    fun all(context: Context) {
        val store = Store(context)
        val now = System.currentTimeMillis()
        // A pause that ended while the phone was off is over.
        store.alarms = store.alarms.map { if (it.later in 1..now) it.copy(later = 0, on = it.on && it.days != 0) else it }
        store.alarms.forEach { set(context, it) }
        store.timers.forEach { if (it.end > 0) set(context, it) }
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.data?.schemeSpecificPart?.toIntOrNull()
        if (id == null) return Plan.all(context)
        context.startForegroundService(Intent(context, RingService::class.java).setAction(intent.action).putExtra("id", id))
    }
}
