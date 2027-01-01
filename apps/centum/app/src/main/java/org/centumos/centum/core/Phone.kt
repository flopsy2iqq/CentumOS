package org.centumos.centum.core

import android.app.ActivityManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.os.storage.StorageManager
import java.time.Duration
import kotlin.math.abs

/** [current] is in milliamperes, and below zero while the battery gives. [left] is the time until it is empty or full. */
class Battery(val percent: Int, val charging: Boolean, val plugged: Boolean, val heat: Float, val volts: Float, val current: Int?, val left: Duration?)

/** The state of the phone in numbers that Android gives to everybody. */
class Phone(val memory: Long, val memoryUsed: Long, val storage: Long, val storageUsed: Long) {
    companion object {
        fun read(context: Context): Phone {
            val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
            val stats = context.getSystemService(StorageStatsManager::class.java)
            val total = stats.getTotalBytes(StorageManager.UUID_DEFAULT)
            return Phone(memory.totalMem, memory.totalMem - memory.availMem, total, total - stats.getFreeBytes(StorageManager.UUID_DEFAULT))
        }

        fun battery(context: Context, news: Intent? = null): Battery {
            val state = news ?: context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: Intent()
            val manager = context.getSystemService(BatteryManager::class.java)
            val charging = state.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING
            val left = runCatching {
                if (charging) manager.computeChargeTimeRemaining().takeIf { it > 0 }?.let(Duration::ofMillis)
                else context.getSystemService(PowerManager::class.java).batteryDischargePrediction
            }.getOrNull()
            return Battery(
                percent = state.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / state.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1),
                charging = charging, plugged = state.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
                heat = state.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f, volts = state.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f,
                current = current(manager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW), charging), left = left,
            )
        }

        /** Some phones count in milliamperes, and the sign is a matter of taste among them. */
        fun current(raw: Int, charging: Boolean): Int? {
            if (raw == 0 || raw == Int.MIN_VALUE) return null
            val size = abs(raw).let { if (it > 15_000) it / 1000 else it }
            return if (charging) size else -size
        }
    }
}

/** Who took how much of the battery since it was full, in milliampere hours. */
object Drain {
    fun read(): List<Pair<Int, Float>> = parse(RootShell.run(listOf("dumpsys batterystats --charged | sed -n '/Estimated power use/,/^\$/p' | head -n 400")).text)

    fun parse(text: String): List<Pair<Int, Float>> = Regex("""(?m)^\s*UID (\w+): ([\d.]+)""").findAll(text).mapNotNull { match ->
        val (name, amount) = match.destructured
        val uid = name.toIntOrNull() ?: Regex("""u(\d+)a(\d+)""").matchEntire(name)?.destructured?.let { (user, app) -> user.toInt() * 100_000 + 10_000 + app.toInt() }
        amount.toFloatOrNull()?.let { if (uid != null && it >= 0.1f) uid to it else null }
    }.sortedByDescending { it.second }.toList()
}
