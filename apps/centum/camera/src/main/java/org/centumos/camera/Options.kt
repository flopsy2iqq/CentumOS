package org.centumos.camera

import android.content.Context
import android.hardware.camera2.CameraMetadata

/** What a person chose. Everything stays until the next change. */
class Options(context: Context) {
    val store = context.getSharedPreferences("camera", Context.MODE_PRIVATE)!!

    private inline fun <reified T : Enum<T>> pick(key: String, default: T): T =
        store.getString(key, null)?.let { name -> enumValues<T>().find { it.name == name } } ?: default

    private fun put(key: String, value: Any) = store.edit().apply {
        when (value) {
            is Int -> putInt(key, value)
            is Boolean -> putBoolean(key, value)
            else -> putString(key, value.toString())
        }
    }.apply()

    var mode: Mode get() = pick("mode", Mode.PHOTO); set(value) = put("mode", value.name)
    var flash: Flash get() = pick("flash", Flash.OFF); set(value) = put("flash", value.name)
    var ratio: Ratio get() = pick("ratio", Ratio.PHOTO); set(value) = put("ratio", value.name)
    var timer: Int get() = store.getInt("timer", 0); set(value) = put("timer", value)
    var stack: Boolean get() = store.getBoolean("stack", true); set(value) = put("stack", value)
    var sound: Boolean get() = store.getBoolean("sound", true); set(value) = put("sound", value)
    var height: Int get() = store.getInt("height", 1080); set(value) = put("height", value)
    var speed: Int get() = store.getInt("speed", 10); set(value) = put("speed", value)

    val raw get() = store.getBoolean("raw", false)
    val quality get() = store.getInt("quality", 95)
    val grid get() = store.getInt("grid", 0)
    val level get() = store.getBoolean("level", true)
    val histogram get() = store.getBoolean("histogram", false)
    val zebra get() = store.getBoolean("zebra", false)
    val edges get() = store.getBoolean("edges", true)
    val volume get() = store.getInt("volume", 0)
    val click get() = store.getBoolean("click", true)
    val hevc get() = store.getInt("codec", 0) == 1
    val bitrate get() = store.getInt("bitrate", 17)
    val steady get() = store.getBoolean("steady", true)
    val flicker
        get() = when (store.getInt("flicker", 0)) {
            50 -> CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_50HZ
            60 -> CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_60HZ
            else -> CameraMetadata.CONTROL_AE_ANTIBANDING_MODE_AUTO
        }

    companion object {
        val SPEEDS = listOf(5, 10, 30, 60, 120)
        val TIMERS = listOf(0, 3, 10)
    }
}
