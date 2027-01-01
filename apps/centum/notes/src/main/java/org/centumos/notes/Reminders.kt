package org.centumos.notes

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

object Reminders {
    private fun intent(context: Context, id: String, action: String) =
        Intent(context, ReminderReceiver::class.java).setAction(action).setData(Uri.fromParts("note", id, null))

    private fun pending(context: Context, id: String, action: String) =
        PendingIntent.getBroadcast(context, 0, intent(context, id, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    fun set(context: Context, note: Note) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val ring = pending(context, note.id, RING)
        if (note.remind == 0L || note.trashed != 0L) alarms.cancel(ring)
        else alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, note.remind, ring)
    }

    /** The same hour on a later day, also when the clocks change in between. */
    fun next(time: Long, repeat: Repeat, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        if (repeat == Repeat.NEVER) return 0
        val first = Instant.ofEpochMilli(time).atZone(zone)
        var i = 1L
        while (true) {
            // Counted from the first day, because the 31st comes back after a short month.
            val next: ZonedDateTime = when (repeat) {
                Repeat.DAY -> first.plusDays(i)
                Repeat.WEEK -> first.plusWeeks(i)
                else -> first.plusMonths(i)
            }
            val moment = next.toInstant().toEpochMilli()
            if (moment > now) return moment
            i++
        }
    }

    fun show(context: Context, note: Note) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, EditActivity::class.java).setData(Uri.fromParts("note", note.id, null)), PendingIntent.FLAG_IMMUTABLE,
        )
        // A locked note keeps its words for itself.
        val title = if (note.locked) context.getString(R.string.locked_note) else Marks.title(note.text).ifEmpty { context.getString(R.string.app_name) }
        manager.notify(note.id, 1, Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_bell).setContentTitle(title)
            .setContentText(if (note.locked) null else Marks.preview(note.text)).setContentIntent(open).setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, context.getString(R.string.in_an_hour), pending(context, note.id, LATER)).build()).build())
    }

    const val RING = "ring"
    const val LATER = "later"
    private const val CHANNEL = "reminders"
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val store = Store.of(context)
        val now = System.currentTimeMillis()
        val note = intent.data?.schemeSpecificPart?.let(store::get)
        when (intent.action) {
            Reminders.RING -> if (note != null && note.trashed == 0L && note.remind > 0) ring(context, store, note, now)
            Reminders.LATER -> if (note != null) {
                context.getSystemService(NotificationManager::class.java).cancel(note.id, 1)
                val later = now + 3600_000
                // The next day of a repeating reminder stays, unless it comes even earlier.
                if (note.remind == 0L || note.repeat == Repeat.NEVER) note.copy(remind = later).let { store.put(it); Reminders.set(context, it) }
                else Reminders.set(context, note.copy(remind = minOf(later, note.remind)))
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED ->
                for (one in store.reminders()) if (one.remind <= now) ring(context, store, one, now) else Reminders.set(context, one)
        }
    }

    private fun ring(context: Context, store: Store, note: Note, now: Long) {
        Reminders.show(context, note)
        // An earlier ring, asked for with "in an hour", does not move the real one.
        val next = if (note.remind > now) note.remind else Reminders.next(note.remind, note.repeat, now)
        note.copy(remind = next).let { store.put(it); Reminders.set(context, it) }
    }
}
