package org.centumos.centum.core

import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.Process
import android.os.storage.StorageManager

/** An installed app. [last] is when it was open, 0 if nobody knows. [own] means that Android brought it along. */
data class Program(
    val name: String, val label: String, val own: Boolean, val visible: Boolean, val frozen: Boolean, val last: Long = 0, val week: Long = 0,
    val size: Long = 0, val data: Long = 0, val cache: Long = 0,
)

object Programs {
    private const val DAY = 24 * 3600_000L
    private val KEEP = setOf("android", "com.android.systemui", "com.android.settings", "com.android.phone", "com.android.launcher3", "com.android.permissioncontroller")

    /** Without these Android would stop working, or this app could not bring them back. */
    fun fixed(program: Program, context: Context) = program.name in KEEP || program.name == context.packageName || program.own && !program.visible

    /** The permissions that Android gives only through a root shell or the image. Asked once. */
    fun grants(context: Context) {
        val name = context.packageName
        RootShell.run(listOf("cmd appops set $name GET_USAGE_STATS allow", "cmd appops set $name WRITE_SETTINGS allow", "cmd notification allow_dnd $name"))
    }

    fun read(context: Context): List<Program> {
        val packages = context.packageManager
        val now = System.currentTimeMillis()
        val usage = context.getSystemService(UsageStatsManager::class.java)
        fun used(days: Int) = runCatching { usage.queryAndAggregateUsageStats(now - days * DAY, now) }.getOrDefault(emptyMap())
        val (year, week) = used(365) to used(7)
        val visible = packages.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_DISABLED_COMPONENTS).mapTo(HashSet()) { it.activityInfo.packageName }
        return packages.getInstalledApplications(0).map { app ->
            Program(
                app.packageName, app.loadLabel(packages).toString(), app.flags and ApplicationInfo.FLAG_SYSTEM != 0, app.packageName in visible, !app.enabled,
                // Android writes the year 1970 for apps that were never open.
                year[app.packageName]?.lastTimeUsed?.takeIf { it > DAY * 365 } ?: 0, week[app.packageName]?.totalTimeInForeground ?: 0,
            )
        }.sortedBy { it.label.lowercase() }
    }

    fun measured(context: Context, program: Program): Program = runCatching {
        val stats = context.getSystemService(StorageStatsManager::class.java).queryStatsForPackage(StorageManager.UUID_DEFAULT, program.name, Process.myUserHandle())
        program.copy(size = stats.appBytes + stats.dataBytes, data = stats.dataBytes - stats.cacheBytes, cache = stats.cacheBytes)
    }.getOrDefault(program)

    // What can be done with an app. Every command changes one thing.

    fun freeze(name: String, on: Boolean) = RootShell.run(listOf(if (on) "pm disable-user --user 0 ${quote(name)}" else "pm enable ${quote(name)}"))
    fun stop(name: String) = RootShell.run(listOf("am force-stop ${quote(name)}"))
    fun clearCache(name: String) = RootShell.run(listOf("pm clear --user 0 --cache-only ${quote(name)}"))
    fun clearAll(name: String) = RootShell.run(listOf("pm clear --user 0 ${quote(name)}"))
    fun trim() = RootShell.run(listOf("pm trim-caches 9999999999999"))

    enum class Background { FREE, NORMAL, STRICT }

    fun background(context: Context, name: String): Background {
        val mode = RootShell.run(listOf("cmd appops get ${quote(name)} RUN_ANY_IN_BACKGROUND")).text
        return when {
            "ignore" in mode || "deny" in mode -> Background.STRICT
            context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(name) -> Background.FREE
            else -> Background.NORMAL
        }
    }

    fun background(name: String, mode: Background) = RootShell.run(
        listOf(
            "cmd appops set ${quote(name)} RUN_ANY_IN_BACKGROUND ${if (mode == Background.STRICT) "ignore" else "allow"}",
            "cmd deviceidle whitelist ${if (mode == Background.FREE) "+" else "-"}${quote(name)}",
        ),
    )

    /** What people understand as one right, and the permissions of Android behind it. */
    enum class Right(private vararg val parts: String) {
        NOTES("POST_NOTIFICATIONS"), CAMERA("CAMERA"), MICROPHONE("RECORD_AUDIO"), PLACE("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "ACCESS_BACKGROUND_LOCATION"),
        PICTURES("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_VISUAL_USER_SELECTED", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE"), MUSIC("READ_MEDIA_AUDIO"),
        CONTACTS("READ_CONTACTS", "WRITE_CONTACTS", "GET_ACCOUNTS"), CALENDAR("READ_CALENDAR", "WRITE_CALENDAR"), PHONE("READ_PHONE_STATE", "CALL_PHONE", "READ_PHONE_NUMBERS", "ANSWER_PHONE_CALLS"),
        CALLS("READ_CALL_LOG", "WRITE_CALL_LOG", "PROCESS_OUTGOING_CALLS"), SMS("SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_MMS"),
        NEARBY("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADVERTISE", "NEARBY_WIFI_DEVICES"), MOTION("ACTIVITY_RECOGNITION", "BODY_SENSORS");

        val names = parts.map { "android.permission.$it" }
    }

    /** The rights an app asks for, and whether it has them. */
    fun rights(info: PackageInfo): Map<Right, Boolean> {
        val names = info.requestedPermissions.orEmpty()
        return Right.entries.filter { right -> right.names.any { it in names } }.associateWith { right ->
            names.indices.any { names[it] in right.names && info.requestedPermissionsFlags!![it] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0 }
        }
    }

    fun right(info: PackageInfo, right: Right, on: Boolean): RootOutput {
        // The names reach a root shell, so they come from the list above and never from the app.
        val asked = right.names.filter { it in info.requestedPermissions.orEmpty() }
            // Nobody asked here for the place of the phone while the app is closed.
            .filter { !on || !it.endsWith("BACKGROUND_LOCATION") }
        // Not every part exists for every app, so one that fails does not stop the others.
        return RootShell.run(asked.map { "pm ${if (on) "grant" else "revoke"} --user 0 ${quote(info.packageName)} $it || true" })
    }
}
