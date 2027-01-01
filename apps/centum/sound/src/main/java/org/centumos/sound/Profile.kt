package org.centumos.sound

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** How one output sounds. */
data class Profile(
    val gains: List<Float> = List(Curve.BANDS.size) { 0f },
    /** For every narrow band, from a file. */
    val correction: List<Float>? = null,
    val correctionName: String? = null,
    /** From -1, only left, to 1, only right. */
    val balance: Float = 0f,
    /** Louder than the music was made, in decibels. */
    val boost: Int = 0,
    /** Quiet parts louder, loud parts quieter. */
    val night: Boolean = false,
) {
    fun json(): JSONObject = JSONObject().apply {
        put("gains", JSONArray(gains.map { it.toDouble() }))
        correction?.let { put("correction", JSONArray(it.map(Float::toDouble))) }
        correctionName?.let { put("name", it) }
        put("balance", balance.toDouble())
        put("boost", boost)
        put("night", night)
    }

    companion object {
        /** A broken file gives null, and never numbers that could hurt ears. */
        fun of(json: JSONObject): Profile? = try {
            fun floats(key: String, count: Int, most: Float): List<Float>? = json.optJSONArray(key)?.let { array ->
                require(array.length() == count)
                List(count) { array.getDouble(it).toFloat().also { value -> require(value.isFinite()) }.coerceIn(-most, most) }
            }
            Profile(
                floats("gains", Curve.BANDS.size, Curve.MOST)!!, floats("correction", Curve.FINE, 24f), json.optString("name").ifEmpty { null },
                json.optDouble("balance", 0.0).toFloat().coerceIn(-1f, 1f), json.optInt("boost").coerceIn(0, 12), json.optBoolean("night"),
            )
        } catch (_: JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: NullPointerException) {
            null
        }
    }
}

/** Where sound comes out. Every pair of wireless headphones and every USB device has its own profile. */
data class Output(val key: String, val kind: Kind, val name: String?) {
    enum class Kind(val title: Int) {
        SPEAKER(R.string.out_speaker), WIRED(R.string.out_wired), USB(R.string.out_usb), BLUETOOTH(R.string.out_bluetooth), OTHER(R.string.out_other),
    }

    fun title(context: Context) = name ?: context.getString(kind.title)

    companion object {
        val SPEAKER = Output("speaker", Kind.SPEAKER, null)
        val WIRED = Output("wired", Kind.WIRED, null)

        private val media = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()

        fun now(audio: AudioManager): Output = audio.getAudioDevicesForAttributes(media).firstOrNull()?.let(::of) ?: SPEAKER

        fun of(device: AudioDeviceInfo): Output {
            val name = device.productName?.toString()?.trim()?.ifEmpty { null }
            return when (device.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE, AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> SPEAKER
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG -> WIRED
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> Output("usb:$name", Kind.USB, name)
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER ->
                    Output("bt:$name", Kind.BLUETOOTH, name)
                else -> Output("other", Kind.OTHER, null)
            }
        }

        fun ofKey(key: String): Output = when {
            key == "wired" -> WIRED
            key.startsWith("usb:") -> Output(key, Kind.USB, key.drop(4))
            key.startsWith("bt:") -> Output(key, Kind.BLUETOOTH, key.drop(3))
            key == "other" -> Output(key, Kind.OTHER, null)
            else -> SPEAKER
        }
    }
}

/** All profiles and saved curves of the phone. */
class Store(context: Context) {
    val settings = context.getSharedPreferences("sound", Context.MODE_PRIVATE)!!

    var on: Boolean
        get() = settings.getBoolean("on", false)
        set(value) = settings.edit().putBoolean("on", value).apply()

    /** Instead of the whole phone, only apps that announce their music. For phones where the whole sound does not change. */
    val single get() = settings.getBoolean("single", false)

    fun profile(output: Output): Profile = read("profile.${output.key}") ?: Profile()

    fun save(output: Output, profile: Profile) = settings.edit().putString("profile.${output.key}", profile.json().toString()).apply()

    fun outputs(): List<Output> = settings.all.keys.filter { it.startsWith("profile.") }.map { Output.ofKey(it.removePrefix("profile.")) }

    fun curves(): List<String> = settings.all.keys.filter { it.startsWith("curve.") }.map { it.removePrefix("curve.") }.sorted()

    fun curve(name: String): Profile? = read("curve.$name")

    fun saveCurve(name: String, profile: Profile) = settings.edit().putString("curve.$name", profile.json().toString()).apply()

    fun dropCurve(name: String) = settings.edit().remove("curve.$name").apply()

    private fun read(key: String): Profile? = settings.getString(key, null)?.let { text ->
        try {
            Profile.of(JSONObject(text))
        } catch (_: JSONException) {
            null
        }
    }
}
