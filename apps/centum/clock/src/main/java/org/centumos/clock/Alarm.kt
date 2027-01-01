package org.centumos.clock

import android.content.Context
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.Duration
import java.time.ZoneId
import java.time.ZonedDateTime

data class Alarm(
    val id: Int,
    val hour: Int = 7,
    val minute: Int = 0,
    /** Bit 0 is Monday. No day means once. */
    val days: Int = 0,
    val on: Boolean = true,
    val name: String = "",
    /** The address of a melody, empty for the own one of this app, or "none". */
    val sound: String = "",
    /** Seconds from the first whisper to the full loudness. */
    val rise: Int = 30,
    val vibrate: Boolean = true,
    /** Minutes of a pause. */
    val pause: Int = 10,
    /** A sum has to be solved before it stops. */
    val sum: Boolean = false,
    /** Rings before this moment do not happen: the person skipped one. */
    val skip: Long = 0,
    /** The end of a pause, or 0. */
    val later: Long = 0,
    /** How many pauses there were by themselves, because nobody was there. */
    val alone: Int = 0,
) {
    fun on(day: Int) = days and (1 shl day) != 0

    /** When it rings by its plan, after [now]. */
    fun planned(now: ZonedDateTime): ZonedDateTime {
        val after = maxOf(now.toInstant().toEpochMilli(), skip)
        for (i in 0L..15L) {
            val date = now.toLocalDate().plusDays(i)
            if (days != 0 && !on(date.dayOfWeek.value - 1)) continue
            // In the night when the clocks go forward, an hour that is missing becomes the next one.
            val time = date.atTime(hour, minute).atZone(now.zone)
            if (time.toInstant().toEpochMilli() > after) return time
        }
        error("no day in two weeks")
    }

    /** When it really rings next, or null. */
    fun next(now: ZonedDateTime): ZonedDateTime? = when {
        later > now.toInstant().toEpochMilli() -> java.time.Instant.ofEpochMilli(later).atZone(now.zone)
        !on -> null
        else -> planned(now)
    }

    fun json(): JSONObject = JSONObject().put("id", id).put("hour", hour).put("minute", minute).put("days", days).put("on", on).put("name", name)
        .put("sound", sound).put("rise", rise).put("vibrate", vibrate).put("pause", pause).put("sum", sum).put("skip", skip).put("later", later).put("alone", alone)

    companion object {
        fun of(json: JSONObject) = Alarm(
            json.getInt("id"), json.getInt("hour").coerceIn(0, 23), json.getInt("minute").coerceIn(0, 59), json.getInt("days") and 127, json.getBoolean("on"),
            json.getString("name"), json.getString("sound"), json.getInt("rise").coerceIn(0, 600), json.getBoolean("vibrate"), json.getInt("pause").coerceIn(1, 60),
            json.getBoolean("sum"), json.getLong("skip"), json.getLong("later"), json.optInt("alone"),
        )

        /** Days, hours and minutes until then. A started minute counts as a whole one. */
        fun until(now: ZonedDateTime, then: ZonedDateTime): Triple<Int, Int, Int> {
            val minutes = (Duration.between(now, then).seconds + 59) / 60
            return Triple((minutes / 1440).toInt(), (minutes / 60 % 24).toInt(), (minutes % 60).toInt())
        }
    }
}

data class Timer(
    val id: Int,
    /** In milliseconds. */
    val length: Long,
    val name: String = "",
    /** The moment of the end while it runs, or 0. */
    val end: Long = 0,
    /** What is left while it waits. */
    val left: Long = length,
) {
    fun rest(now: Long) = if (end > 0) end - now else left

    fun json(): JSONObject = JSONObject().put("id", id).put("length", length).put("name", name).put("end", end).put("left", left)

    companion object {
        fun of(json: JSONObject) = Timer(json.getInt("id"), json.getLong("length"), json.getString("name"), json.getLong("end"), json.getLong("left"))
    }
}

data class Watch(
    /** When it started, moved back by what had run before. 0 while it stands. */
    val start: Long = 0,
    val sum: Long = 0,
    /** The whole time at every lap. */
    val laps: List<Long> = emptyList(),
) {
    fun time(now: Long) = if (start > 0) now - start else sum
}

/**
 * Everything lives in the part of the memory that is open before the first unlock. Otherwise an alarm would stay silent when
 * the phone restarts at night.
 */
class Store(context: Context) {
    val settings = context.createDeviceProtectedStorageContext().getSharedPreferences("clock", Context.MODE_PRIVATE)!!

    private fun <T> list(key: String, read: (JSONObject) -> T): List<T> {
        val array = try {
            JSONArray(settings.getString(key, "[]"))
        } catch (_: JSONException) {
            JSONArray()
        }
        // One broken entry must not take the others with it.
        return List(array.length()) { i -> runCatching { read(array.getJSONObject(i)) }.getOrNull() }.filterNotNull()
    }

    private fun write(key: String, items: List<JSONObject>) = settings.edit().putString(key, JSONArray(items).toString()).commit()

    var alarms: List<Alarm>
        get() = list("alarms", Alarm::of)
        set(value) { write("alarms", value.map(Alarm::json)) }

    var timers: List<Timer>
        get() = list("timers", Timer::of)
        set(value) { write("timers", value.map(Timer::json)) }

    var cities: List<String>
        get() = settings.getString("cities", "")!!.split(';').filter { name -> name.isNotEmpty() && runCatching { ZoneId.of(name) }.isSuccess }
        set(value) = settings.edit().putString("cities", value.joinToString(";")).apply()

    var watch: Watch
        get() = Watch(settings.getLong("watch.start", 0), settings.getLong("watch.sum", 0), settings.getString("watch.laps", "")!!.split(';').mapNotNull(String::toLongOrNull))
        set(value) = settings.edit().putLong("watch.start", value.start).putLong("watch.sum", value.sum).putString("watch.laps", value.laps.joinToString(";")).apply()

    fun newId(): Int = (settings.getInt("id", 0) + 1).also { settings.edit().putInt("id", it).commit() }

    fun alarm(id: Int) = alarms.find { it.id == id }

    fun put(alarm: Alarm) {
        val old = alarms
        alarms = if (old.any { it.id == alarm.id }) old.map { if (it.id == alarm.id) alarm else it } else old + alarm
    }

    fun put(timer: Timer) {
        val old = timers
        timers = if (old.any { it.id == timer.id }) old.map { if (it.id == timer.id) timer else it } else old + timer
    }
}
