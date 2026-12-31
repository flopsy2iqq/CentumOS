package org.centumos.centum

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Not a check: plays a chord with a cover for the test of the lock screen. */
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
        val session = MediaSession(InstrumentationRegistry.getInstrumentation().targetContext, "tone")
        val cover = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawPaint(Paint().apply {
                shader = LinearGradient(0f, 0f, 300f, 300f, Color.rgb(200, 120, 60), Color.rgb(40, 90, 160), Shader.TileMode.CLAMP)
            })
        }
        session.setMetadata(MediaMetadata.Builder().putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover).build())
        session.setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
        session.isActive = true
        track.play()
        repeat(9) { track.write(samples, 0, samples.size) }
        track.release()
        session.release()
    }
}
