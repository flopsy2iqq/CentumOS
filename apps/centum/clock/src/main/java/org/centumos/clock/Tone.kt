package org.centumos.clock

import android.content.Context
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/** The own melodies of this app. They are computed, so they belong to nobody and work before the first unlock. */
object Tone {
    private const val RATE = 32000

    /** A struck glass: the partials of a free bar fade the faster the higher they are. */
    private fun strike(out: FloatArray, at: Double, hz: Double, loud: Double) {
        val first = (at * RATE).toInt()
        val length = min(out.size - first, (RATE * 3.2).toInt())
        for ((ratio, part, fade) in listOf(Triple(1.0, 1.0, 1.5), Triple(2.0, 0.28, 2.4), Triple(2.76, 0.16, 4.0), Triple(5.4, 0.05, 8.0))) {
            val w = 2 * PI * hz * ratio / RATE
            for (i in 0 until length) {
                val t = i.toDouble() / RATE
                // Three milliseconds of rise, because a sudden start clicks.
                out[first + i] += (loud * part * exp(-fade * t) * min(1.0, t / 0.003) * sin(w * i)).toFloat()
            }
        }
    }

    /** Twelve seconds that repeat without a seam. */
    fun morning(): ShortArray {
        val long = FloatArray(RATE * 16)
        val notes = listOf(0.0 to 523.25, 0.5 to 659.26, 1.0 to 783.99, 2.0 to 987.77, 3.0 to 783.99, 4.0 to 587.33, 4.5 to 698.46, 5.0 to 880.0, 6.0 to 1046.5, 7.0 to 880.0,
            8.0 to 523.25, 8.5 to 659.26, 9.0 to 880.0, 10.0 to 783.99, 11.0 to 659.26)
        for ((at, hz) in notes) strike(long, at, hz, 0.5)
        for ((at, hz) in listOf(0.0 to 130.81, 4.0 to 146.83, 8.0 to 130.81)) strike(long, at, hz, 0.35)
        return fold(long, RATE * 12)
    }

    /** Two seconds: three strikes and a breath. */
    fun done(): ShortArray {
        val long = FloatArray(RATE * 6)
        for (i in 0 until 3) strike(long, i * 0.22, 1046.5, 0.6)
        return fold(long, RATE * 2)
    }

    /** What rings on after the end sounds at the start again. */
    private fun fold(long: FloatArray, size: Int): ShortArray {
        val whole = FloatArray(size)
        for (i in long.indices) whole[i % size] += long[i]
        val most = whole.maxOf { kotlin.math.abs(it) }
        return ShortArray(size) { (whole[it] / most * 30000).toInt().toShort() }
    }

    private fun wav(samples: ShortArray): ByteArray = ByteBuffer.allocate(44 + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + samples.size * 2); put("WAVEfmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
        putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16); put("data".toByteArray()); putInt(samples.size * 2)
        asShortBuffer().put(samples)
    }.array()

    fun file(context: Context, timer: Boolean): File {
        val file = File(context.createDeviceProtectedStorageContext().filesDir, if (timer) "done.wav" else "morning.wav")
        if (file.length() < 1000) {
            // Written beside and moved, so that a full disk never leaves half a melody.
            val half = File(file.path + ".new")
            half.writeBytes(wav(if (timer) done() else morning()))
            half.renameTo(file)
        }
        return file
    }
}
