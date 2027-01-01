package org.centumos.recorder

import android.content.Context
import android.media.MediaRecorder

class Settings(context: Context) {
    val store = context.getSharedPreferences("recorder", Context.MODE_PRIVATE)!!

    val format get() = Format.entries.getOrElse(store.getInt("format", 1)) { Format.FLAC }
    val rate get() = store.getInt("rate", 48000)
    val channels get() = store.getInt("channels", 1)
    val bitrate get() = store.getInt("bitrate", 192)
    val gain get() = store.getInt("gain", 0)
    val gate get() = store.getInt("gate", 0)
    val source
        get() = when (store.getInt("source", 0)) {
            1 -> MediaRecorder.AudioSource.VOICE_RECOGNITION
            2 -> MediaRecorder.AudioSource.UNPROCESSED
            else -> MediaRecorder.AudioSource.MIC
        }
}
