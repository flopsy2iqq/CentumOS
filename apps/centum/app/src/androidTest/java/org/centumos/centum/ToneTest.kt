package org.centumos.centum

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Not a check: plays a chord for the test of the music pulse. */
class ToneTest {
    @Test
    fun play() {
        val rate = 44_100
        val tones = listOf(110.0, 440.0, 1_200.0, 3_000.0, 7_000.0)
        val samples = ShortArray(rate) { i ->
            (tones.sumOf { sin(2 * PI * it * i / rate) } / tones.size * Short.MAX_VALUE * 0.9).toInt().toShort()
        }
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
            ).build()
        track.play()
        repeat(9) { track.write(samples, 0, samples.size) }
        track.release()
    }
}
