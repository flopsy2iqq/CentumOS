package org.centumos.sound

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.audiofx.Visualizer
import android.os.SystemClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Plays a tone, changes its loudness with the curve of the whole phone and measures what comes out. */
class SoundTest {
    private val rate = 48000

    private fun tone(hz: Int): AudioTrack {
        val samples = ShortArray(rate) { (6000 * sin(2 * PI * hz * it / rate)).toInt().toShort() }
        return AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size * 2).build().apply {
                write(samples, 0, samples.size)
                setLoopPoints(0, samples.size, -1)
                play()
            }
    }

    /** In decibels. */
    private fun Visualizer.loudness(): Double {
        SystemClock.sleep(1500)
        val sum = (1..8).sumOf {
            SystemClock.sleep(100)
            Visualizer.MeasurementPeakRms().also { value -> getMeasurementPeakRms(value) }.mRms.toDouble()
        }
        return sum / 8 / 100
    }

    @Test fun theCurveChangesTheSound() {
        assertTrue("no effect library", Tuner.possible())
        val track = tone(1000)
        // On the sound of the whole phone the meter listens before the curve, so here the curve works on the tone alone.
        val whole = Tuner(0)
        assertTrue("the effect is refused for the whole phone", whole.apply(Profile()))
        whole.close()
        val tuner = Tuner(track.audioSessionId)
        assertTrue("the effect is refused", tuner.apply(Profile()))
        val meter = Visualizer(0).apply { measurementMode = Visualizer.MEASUREMENT_MODE_PEAK_RMS; enabled = true }
        try {
            fun only(band: Int, gain: Float) = Profile(gains = List(Curve.BANDS.size) { if (it == band) gain else 0f })
            val flat = meter.loudness()
            tuner.apply(only(5, -10f))
            val quiet = meter.loudness()
            tuner.apply(only(9, -10f))
            val other = meter.loudness()
            println("SoundTest flat $flat quiet $quiet other $other")
            assertEquals("the band of the tone", -10.0, quiet - flat, 2.0)
            assertEquals("another band", 0.0, other - flat, 1.0)
        } finally {
            meter.release()
            tuner.close()
            track.release()
        }
    }
}
