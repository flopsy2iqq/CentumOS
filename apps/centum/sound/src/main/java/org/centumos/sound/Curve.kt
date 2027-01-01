package org.centumos.sound

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** How loud every pitch gets, in decibels. */
object Curve {
    /** What a person moves. */
    val BANDS = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    const val MOST = 12f

    /** What Android gets: narrow bands that follow the curve closely. */
    const val FINE = 64
    private const val LOW = 20.0
    private const val HIGH = 20000.0

    /** The upper end of a narrow band. */
    fun edge(i: Int): Float = (LOW * (HIGH / LOW).pow((i + 1.0) / FINE)).toFloat()
    fun centre(i: Int): Float = (LOW * (HIGH / LOW).pow((i + 0.5) / FINE)).toFloat()

    /** From 0 to 1, the way ears hear it: every octave is equally wide. */
    fun place(hz: Float): Float = (ln(hz / LOW) / ln(HIGH / LOW)).toFloat()
    fun hz(place: Float): Float = (LOW * (HIGH / LOW).pow(place.toDouble())).toFloat()

    /** A smooth line through the points that never swings beyond them. */
    fun at(gains: List<Float>, hz: Float): Float = through(BANDS.map { place(it.toFloat()) }, gains, place(hz))

    private fun through(xs: List<Float>, ys: List<Float>, x: Float): Float {
        if (x <= xs.first()) return ys.first()
        if (x >= xs.last()) return ys.last()
        val i = xs.indexOfLast { it <= x }
        // Slopes after Fritsch and Carlson: flat at every peak.
        fun step(k: Int) = (ys[k + 1] - ys[k]) / (xs[k + 1] - xs[k])
        fun slope(k: Int): Float {
            if (k == 0) return step(0)
            if (k == xs.lastIndex) return step(k - 1)
            val (a, b) = step(k - 1) to step(k)
            return if (a * b <= 0) 0f else 2 * a * b / (a + b)
        }
        val wide = xs[i + 1] - xs[i]
        val t = (x - xs[i]) / wide
        val (t2, t3) = t * t to t * t * t
        return (2 * t3 - 3 * t2 + 1) * ys[i] + (t3 - 2 * t2 + t) * wide * slope(i) +
            (3 * t2 - 2 * t3) * ys[i + 1] + (t3 - t2) * wide * slope(i + 1)
    }

    /** The wish of the person and the correction for the headphones together. */
    fun whole(profile: Profile): List<Float> =
        List(FINE) { i -> at(profile.gains, centre(i)) + (profile.correction?.get(i) ?: 0f) }

    /** Everything gets quieter by the highest peak, so that nothing is cut off. */
    fun quieter(whole: List<Float>): Float = -whole.max().coerceAtLeast(0f)

    /**
     * Reads the corrections of the AutoEq project: the text for GraphicEQ and for ParametricEQ. Returns one value for every
     * narrow band, or null when the text is something else.
     */
    fun parse(text: String): List<Float>? = graphic(text) ?: parametric(text)

    private fun graphic(text: String): List<Float>? {
        val line = text.lineSequence().map { it.trim() }.find { it.startsWith("GraphicEQ:", ignoreCase = true) } ?: return null
        val points = line.substringAfter(':').split(';').mapNotNull { part ->
            val numbers = part.trim().split(Regex("\\s+")).mapNotNull(String::toFloatOrNull)
            if (numbers.size == 2 && numbers[0] in 1f..48000f && abs(numbers[1]) <= 40) place(numbers[0]) to numbers[1] else null
        }.sortedBy { it.first }.distinctBy { it.first }
        if (points.size < 2) return null
        return tidy(List(FINE) { i -> through(points.map { it.first }, points.map { it.second }, place(centre(i))) })
    }

    private val filter = Regex(
        """Filter\s+\d+:\s+ON\s+(PK|PEQ|LS|LSC|HS|HSC)\s+Fc\s+([\d.]+)\s*Hz\s+Gain\s+(-?[\d.]+)\s*dB(?:\s+Q\s+([\d.]+))?""", RegexOption.IGNORE_CASE,
    )

    private fun parametric(text: String): List<Float>? {
        val filters = filter.findAll(text).toList()
        if (filters.isEmpty()) return null
        val sum = MutableList(FINE) { 0f }
        for (found in filters) {
            val (kind, hz, gain, q) = found.destructured
            val (f, g) = (hz.toDoubleOrNull() ?: return null) to (gain.toDoubleOrNull() ?: return null)
            if (f !in 1.0..24000.0 || abs(g) > 40) return null
            val sharpness = (q.toDoubleOrNull() ?: 0.707).coerceIn(0.05, 50.0)
            for (i in 0 until FINE) sum[i] += response(kind.uppercase().take(2), f, g, sharpness, centre(i).toDouble()).toFloat()
        }
        return tidy(sum)
    }

    /** The mean is removed: a correction changes the colour of the sound and not its loudness. */
    private fun tidy(values: List<Float>): List<Float> {
        val mean = values.average().toFloat()
        return values.map { (it - mean).coerceIn(-24f, 24f) }
    }

    /** What a filter does to one pitch. The formulas are from the Audio EQ Cookbook by Robert Bristow-Johnson. */
    private fun response(kind: String, f: Double, gain: Double, q: Double, at: Double): Double {
        val rate = 48000.0
        val a = 10.0.pow(gain / 40)
        val w = 2 * PI * f / rate
        val alpha = sin(w) / (2 * q)
        val c = cos(w)
        val r = 2 * sqrt(a) * alpha
        val (b, d) = when (kind) {
            "LS" -> listOf(a * ((a + 1) - (a - 1) * c + r), 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - r)) to
                listOf((a + 1) + (a - 1) * c + r, -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - r)
            "HS" -> listOf(a * ((a + 1) + (a - 1) * c + r), -2 * a * ((a - 1) + (a + 1) * c), a * ((a + 1) + (a - 1) * c - r)) to
                listOf((a + 1) - (a - 1) * c + r, 2 * ((a - 1) - (a + 1) * c), (a + 1) - (a - 1) * c - r)
            else -> listOf(1 + alpha * a, -2 * c, 1 - alpha * a) to listOf(1 + alpha / a, -2 * c, 1 - alpha / a)
        }
        fun power(k: List<Double>): Double {
            val x = 2 * PI * at / rate
            val real = k[0] + k[1] * cos(x) + k[2] * cos(2 * x)
            val imaginary = k[1] * sin(x) + k[2] * sin(2 * x)
            return real * real + imaginary * imaginary
        }
        return 10 * log10(power(b) / power(d))
    }
}
