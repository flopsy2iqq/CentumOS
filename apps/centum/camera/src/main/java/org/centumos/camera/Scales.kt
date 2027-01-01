package org.centumos.camera

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** Positions and names on the scales for manual settings. */
object Scales {
    private const val SECOND = 1_000_000_000L
    private val isoSteps = listOf(
        50, 64, 80, 100, 125, 160, 200, 250, 320, 400, 500, 640, 800, 1000, 1250, 1600, 2000, 2500, 3200, 4000, 5000, 6400, 8000, 10000, 12800,
    )
    private val parts = listOf(
        16000, 12800, 10000, 8000, 6400, 5000, 4000, 3200, 2500, 2000, 1600, 1250, 1000, 800, 640, 500, 400, 320, 250, 200, 160, 125, 100,
        80, 60, 50, 40, 30, 25, 20, 15, 13, 10, 8, 6, 5, 4, 3,
    )
    private val tenths = listOf(4, 5, 6, 8, 10, 13, 16, 20, 25, 32, 40, 50, 60, 80, 100, 130, 150, 200, 250, 300)

    fun iso(from: Int, to: Int): List<Int> = (isoSteps.filter { it in from..to } + from + to).distinct().sorted()

    fun shutter(from: Long, to: Long): List<Long> {
        val steps = parts.map { SECOND / it } + tenths.map { it * SECOND / 10 }
        return steps.filter { it in from..to }.ifEmpty { listOf(from) }
    }

    fun zoom(from: Float, to: Float): List<Float> = ((from * 10).roundToInt()..(to * 10).roundToInt()).map { it / 10f }

    val kelvin: List<Int> = (2300..8000 step 100).toList()

    /** In dioptres, from far to near. One dioptre is one metre, two are half a metre. */
    fun focus(near: Float): List<Float> = (0..60).map { near * (it / 60f).pow(1.4f) }

    /** The index of the closest step. Times and ISO values are compared by ratio, the rest by difference. */
    fun <T : Number> nearest(steps: List<T>, value: Number, byRatio: Boolean = false): Int = steps.indices.minBy {
        val (a, b) = steps[it].toDouble() to value.toDouble()
        if (byRatio) abs(ln(a / b.coerceAtLeast(1e-9))) else abs(a - b)
    }

    /** Photographers write 1/60 for a sixtieth of a second, and 0.5″ for half a second. */
    fun shutterName(time: Long): String {
        if (time >= 3 * SECOND / 10) {
            val tenth = (time * 10.0 / SECOND).roundToInt()
            return if (tenth % 10 == 0) "${tenth / 10}″" else "${tenth / 10}.${tenth % 10}″"
        }
        val part = SECOND.toDouble() / time
        return "1/${parts.minBy { abs(ln(it / part)) }.takeIf { abs(it / part - 1) < 0.04 } ?: part.roundToLong()}"
    }

    /** The colour of white paper under light of this temperature, as x and y of the CIE diagram. After Kim and others, 2002. */
    fun white(kelvin: Int): Pair<Double, Double> {
        val t = kelvin.coerceIn(1667, 25000).toDouble()
        val x = if (t <= 4000) -0.2661239e9 / t.pow(3) - 0.2343589e6 / t.pow(2) + 0.8776956e3 / t + 0.179910
        else -3.0258469e9 / t.pow(3) + 2.1070379e6 / t.pow(2) + 0.2226347e3 / t + 0.240390
        val y = when {
            t <= 2222 -> -1.1063814 * x.pow(3) - 1.34811020 * x.pow(2) + 2.18555832 * x - 0.20219683
            t <= 4000 -> -0.9549476 * x.pow(3) - 1.37418593 * x.pow(2) + 2.09137015 * x - 0.16748867
            else -> 3.0817580 * x.pow(3) - 5.87338670 * x.pow(2) + 3.75112997 * x - 0.37001483
        }
        return x to y
    }

    /**
     * How much stronger red, green and blue have to be, so that white paper looks white. [toSensor] turns the CIE colours
     * XYZ into what the sensor sees, row by row.
     */
    fun gains(kelvin: Int, toSensor: DoubleArray): FloatArray {
        val (x, y) = white(kelvin)
        val light = doubleArrayOf(x / y, 1.0, (1 - x - y) / y)
        val seen = DoubleArray(3) { row -> (0..2).sumOf { toSensor[row * 3 + it] * light[it] }.coerceAtLeast(0.05) }
        // No gain may be below one, or white clouds turn pink.
        val most = seen.max()
        return FloatArray(3) { (most / seen[it]).toFloat().coerceAtMost(8f) }
    }

    /** Where a point of the upright preview lies on the sensor. All values go from 0 to 1. */
    fun toSensor(x: Float, y: Float, orientation: Int, mirrored: Boolean): Pair<Float, Float> {
        val across = if (mirrored) 1 - x else x
        return when (orientation) {
            90 -> y to 1 - across
            180 -> 1 - across to 1 - y
            270 -> 1 - y to across
            else -> across to y
        }
    }
}
