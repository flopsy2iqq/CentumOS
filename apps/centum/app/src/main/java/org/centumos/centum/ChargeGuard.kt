package org.centumos.centum

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.SystemClock
import org.centumos.centum.core.Catalog
import org.centumos.centum.core.ChargePlan
import org.centumos.centum.core.ChargeSwitch
import org.centumos.centum.core.Engine

/**
 * Keeps the charge limit. Nothing runs while the phone is off the charger: Android starts [ChargeJob] when charging
 * begins, and an alarm repeats the check only until the cable is out.
 */
object ChargeGuard {
    private const val JOB = 1
    private const val CHECK_EVERY = 3 * 60_000L

    /** Call after boot and whenever a charging setting changes. */
    fun start(context: Context) = context.centum.background({ check(context, it) })

    /** Must run off the main thread. */
    fun check(context: Context, engine: Engine) {
        val limit = value(engine, "charge_limit").toInt()
        val cool = value(engine, "charge_cool") == "1"
        val jobs = context.getSystemService(JobScheduler::class.java)
        val state = ChargeSwitch.read()
        if (state == null || (limit >= 100 && !cool)) {
            jobs.cancel(JOB)
            if (state?.paused == true) ChargeSwitch.set(false)
            return
        }
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return
        val pause = ChargePlan.pause(
            plugged = state.plugged,
            level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 0),
            heat = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0),
            limit = limit,
            cool = cool,
            paused = state.paused,
        )
        if (pause != state.paused) ChargeSwitch.set(pause)
        if (state.plugged) {
            context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + CHECK_EVERY, alarm(context),
            )
        } else {
            jobs.schedule(
                JobInfo.Builder(JOB, ComponentName(context, ChargeJob::class.java))
                    .setRequiresCharging(true).setPersisted(true).build()
            )
        }
    }

    private fun value(engine: Engine, id: String) = engine.own(id) ?: Catalog.item(id).default

    private fun alarm(context: Context) = PendingIntent.getBroadcast(
        context, 0, Intent(context, ChargeAlarm::class.java), PendingIntent.FLAG_IMMUTABLE,
    )
}

class ChargeJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        centum.background({ ChargeGuard.check(this, it) }) { jobFinished(params, false) }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}

class ChargeAlarm : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        context.centum.background({ ChargeGuard.check(context, it) }) { pending.finish() }
    }
}
