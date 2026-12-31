package org.centumos.centum

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/** Writes kernel values again after a restart. The vendor boot script sets its own values late, so this waits for it. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val again = PendingIntent.getBroadcast(
                context, 1, Intent(context, BootReceiver::class.java), PendingIntent.FLAG_IMMUTABLE,
            )
            context.getSystemService(AlarmManager::class.java)
                .set(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + VENDOR_SCRIPT, again)
            return
        }
        val pending = goAsync()
        context.centum.background({
            it.reapplyNodes()
            ChargeGuard.check(context, it)
        }) { pending.finish() }
    }

    private companion object {
        const val VENDOR_SCRIPT = 60_000L
    }
}
