package org.centumos.recorder

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tanh

/** Work on samples of 16 bits. */
object Pcm {
    /** From 0 to 32768. */
    fun peak(block: ShortArray, count: Int): Int {
        var most = 0
        for (i in 0 until count) most = maxOf(most, abs(block[i].toInt()))
        return most
    }

    /** A full scale is 0, silence is very far below. */
    fun decibels(peak: Int): Float = if (peak <= 0) -96f else (20 * log10(peak / 32768.0)).toFloat()

    /** From 0 to 1, the way a meter shows it: 60 dB from silence to full. */
    fun height(peak: Int): Float = ((decibels(peak) + 60) / 60).coerceIn(0f, 1f)

    /** Loud parts bend softly towards the limit, because a flat cut crackles. */
    fun louder(block: ShortArray, count: Int, decibels: Int) {
        if (decibels == 0) return
        val gain = 10.0.pow(decibels / 20.0).toFloat()
        for (i in 0 until count) {
            val value = block[i] * gain / 32768f
            val size = abs(value)
            val bent = if (size <= KNEE) value else (KNEE + (1 - KNEE) * tanh((size - KNEE) / (1 - KNEE))) * if (value < 0) -1 else 1
            block[i] = (bent * 32767).roundToInt().coerceIn(-32768, 32767).toShort()
        }
    }

    private const val KNEE = 0.7f
}

/**
 * Leaves out long silence. A short pause stays, and the start of a word too: the block before the sound is written with it.
 */
class Gate(private val limit: Float, private val patience: Int) {
    private var silent = 0
    private var before: ShortArray? = null

    /** What to write now. */
    fun pass(block: ShortArray, decibels: Float): List<ShortArray> {
        if (decibels >= limit) {
            silent = 0
            return listOfNotNull(before, block).also { before = null }
        }
        silent++
        if (silent <= patience) return listOf(block)
        before = block
        return emptyList()
    }
}
