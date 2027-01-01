package org.centumos.calculator

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/**
 * Reads a line the way a person writes it and works it out with 34 digits, so 0.1 + 0.2 is 0.3.
 *
 * Percent works like in a shop: 200 + 10% is 220, 200 × 10% is 20.
 */
object Sum {
    class Wrong(val why: Why) : Exception(why.name)
    enum class Why { SYNTAX, BY_ZERO, NOT_REAL, TOO_LARGE }

    private val context = MathContext(34, RoundingMode.HALF_EVEN)
    private const val MOST = 10_000

    /** [answer] is what the word "ans" stands for. */
    fun of(line: String, degrees: Boolean = true, answer: BigDecimal = BigDecimal.ZERO): BigDecimal {
        val parser = Parser(line.replace(" ", "").replace("\u00A0", "").replace(',', '.'), degrees, answer)
        val value = parser.sum()
        if (!parser.end()) throw Wrong(Why.SYNTAX)
        return value.now
    }

    /** What is typed so far may end in a sign or an open bracket. Returns null when there is nothing to work out yet. */
    fun soon(line: String, degrees: Boolean, answer: BigDecimal): BigDecimal? {
        val bare = line.trimEnd(' ', '+', '−', '×', '÷', '^', '(', '.', ',', '√')
        if (bare.isEmpty() || bare.all { it.isDigit() || it in " .," }) return null
        return try {
            of(bare, degrees, answer)
        } catch (_: Wrong) {
            null
        }
    }

    /** A value, and whether it came as "so many percent" that wait for what stands on the left. */
    private class Value(val now: BigDecimal, val percent: Boolean = false)

    private class Parser(val text: String, val degrees: Boolean, val answer: BigDecimal) {
        var at = 0
        var deep = 0

        fun end() = at == text.length

        private fun take(vararg signs: Char): Char? = text.getOrNull(at)?.takeIf { it in signs }?.also { at++ }

        fun sum(): Value {
            if (++deep > 200) throw Wrong(Why.TOO_LARGE)
            var left = product()
            while (true) {
                val sign = take('+', '-', '−') ?: break
                val right = product()
                // Ten percent of what stands before.
                val value = if (right.percent) left.now.multiply(right.now, context) else right.now
                left = Value(check(if (sign == '+') left.now.add(value, context) else left.now.subtract(value, context)))
            }
            deep--
            return left
        }

        private fun product(): Value {
            var left = signed()
            while (true) {
                val sign = take('×', '*', '÷', '/')
                // 2π, 3(4+5) and (1+2)(3+4) multiply without a sign.
                if (sign == null && !(text.getOrNull(at)?.let { it == '(' || it == '√' || it == 'π' || it.isLetter() } ?: false)) break
                val right = signed()
                left = Value(check(if (sign == '÷' || sign == '/') divide(left.now, right.now) else left.now.multiply(right.now, context)))
            }
            return left
        }

        private fun signed(): Value = when (take('-', '−', '+')) {
            null -> power()
            '+' -> signed()
            else -> signed().let { Value(it.now.negate(), it.percent) }
        }

        private fun power(): Value {
            val base = after()
            // 2^3^2 is 2^9, and 2^−1 is a half.
            return if (take('^') == null) base else Value(check(power(base.now, signed().now)))
        }

        private fun after(): Value {
            var value = one()
            var percent = false
            while (true) {
                if (take('!') != null) value = factorial(value)
                else if (take('²') != null) value = check(value.multiply(value, context))
                else if (take('%') != null) {
                    value = value.movePointLeft(2)
                    percent = true
                } else return Value(value, percent)
            }
        }

        private fun one(): BigDecimal {
            val sign = text.getOrNull(at) ?: throw Wrong(Why.SYNTAX)
            if (sign.isDigit() || sign == '.') return number()
            if (take('(') != null) {
                val value = sum().now
                // The last brackets may be left open, as people do.
                if (take(')') == null && !end()) throw Wrong(Why.SYNTAX)
                return value
            }
            if (take('√') != null) return root(after().now)
            if (take('π') != null) return PI_LONG
            val from = at
            while (at < text.length && text[at].isLetter() && text[at] != 'π') at++
            val word = text.substring(from, at).lowercase()
            if (word == "e") return E_LONG
            if (word == "ans") return answer
            if (word.isEmpty() || text.getOrNull(at) != '(') throw Wrong(Why.SYNTAX)
            return check(call(word, one()))
        }

        private fun number(): BigDecimal {
            val from = at
            while (at < text.length && (text[at].isDigit() || text[at] == '.')) at++
            // 1E−7 comes from results of this app.
            if (text.getOrNull(at) == 'E') {
                val back = at++
                take('-', '−', '+')
                val digits = at
                while (at < text.length && text[at].isDigit()) at++
                if (digits == at || at - digits > 5) at = back
            }
            return text.substring(from, at).replace('−', '-').toBigDecimalOrNull() ?: throw Wrong(Why.SYNTAX)
        }

        private fun angle(value: BigDecimal) = if (degrees) Math.toRadians(value.remainder(BigDecimal(360)).toDouble()) else value.toDouble()
        private fun back(value: Double) = if (degrees) Math.toDegrees(value) else value

        private fun call(word: String, value: BigDecimal): BigDecimal {
            val x = value.toDouble()
            // Well known angles give round numbers, and the tangent of 90 degrees does not exist.
            if (degrees && word == "tan" && value.remainder(BigDecimal(180)).abs().compareTo(BigDecimal(90)) == 0) throw Wrong(Why.NOT_REAL)
            return when (word) {
                "sin" -> fine(Math.sin(angle(value)))
                "cos" -> fine(Math.cos(angle(value)))
                "tan" -> fine(Math.tan(angle(value)))
                "asin" -> fine(back(Math.asin(x)))
                "acos" -> fine(back(Math.acos(x)))
                "atan" -> fine(back(Math.atan(x)))
                "ln" -> if (value.signum() <= 0) throw Wrong(Why.NOT_REAL) else fine(ln(value))
                "log", "lg" -> if (value.signum() <= 0) throw Wrong(Why.NOT_REAL) else tens(value) ?: fine(ln(value) / Math.log(10.0))
                "abs" -> value.abs()
                "sqrt" -> root(value)
                else -> throw Wrong(Why.SYNTAX)
            }
        }
    }

    /** A double holds 15 good digits. The rest is noise. */
    private fun fine(value: Double): BigDecimal {
        if (value.isNaN()) throw Wrong(Why.NOT_REAL)
        if (value.isInfinite()) throw Wrong(Why.TOO_LARGE)
        return if (Math.abs(value) < 1e-15) BigDecimal.ZERO else BigDecimal(value).round(MathContext(14))
    }

    /** Also for numbers that do not fit into a double. */
    private fun ln(value: BigDecimal): Double {
        val shift = value.precision() - value.scale() - 1
        return Math.log(value.movePointLeft(shift).toDouble()) + shift * Math.log(10.0)
    }

    private fun tens(value: BigDecimal): BigDecimal? {
        val bare = value.stripTrailingZeros()
        return if (bare.unscaledValue() == BigInteger.ONE) BigDecimal(-bare.scale()) else null
    }

    private fun check(value: BigDecimal): BigDecimal {
        if (value.signum() != 0 && Math.abs(value.precision().toLong() - value.scale()) > MOST) throw Wrong(Why.TOO_LARGE)
        return value
    }

    private fun divide(a: BigDecimal, b: BigDecimal): BigDecimal = if (b.signum() == 0) throw Wrong(Why.BY_ZERO) else a.divide(b, context)

    private fun root(value: BigDecimal): BigDecimal = if (value.signum() < 0) throw Wrong(Why.NOT_REAL) else value.sqrt(context)

    private fun power(base: BigDecimal, power: BigDecimal): BigDecimal {
        if (base.signum() == 0) return if (power.signum() > 0) BigDecimal.ZERO else if (power.signum() == 0) BigDecimal.ONE else throw Wrong(Why.BY_ZERO)
        val whole = runCatching { power.intValueExact() }.getOrNull()
        if (whole != null) {
            // 9^9^9 would take the phone hours and all its memory.
            val size = Math.abs(ln(base.abs()) / Math.log(10.0) * whole)
            if (size > MOST || Math.abs(whole.toLong()) > 999_999_999) throw Wrong(Why.TOO_LARGE)
            val value = base.pow(Math.abs(whole), context)
            return if (whole < 0) divide(BigDecimal.ONE, value) else value
        }
        if (power.compareTo(BigDecimal("0.5")) == 0) return root(base)
        if (base.signum() < 0) throw Wrong(Why.NOT_REAL)
        val tens = ln(base) / Math.log(10.0) * power.toDouble()
        if (tens.isNaN() || Math.abs(tens) > MOST) throw Wrong(Why.TOO_LARGE)
        val shift = Math.floor(tens).toInt()
        return fine(Math.pow(10.0, tens - shift)).scaleByPowerOfTen(shift).round(MathContext(13))
    }

    private fun factorial(value: BigDecimal): BigDecimal {
        val n = runCatching { value.intValueExact() }.getOrNull() ?: throw Wrong(Why.NOT_REAL)
        if (n < 0) throw Wrong(Why.NOT_REAL)
        if (n > 3000) throw Wrong(Why.TOO_LARGE)
        var out = BigDecimal.ONE
        for (i in 2..n) out = out.multiply(BigDecimal(i), MathContext(40))
        return out.round(context)
    }

    val PI_LONG = BigDecimal("3.141592653589793238462643383279503")
    val E_LONG = BigDecimal("2.718281828459045235360287471352662")

    /** As a person reads it: groups of three, at most [digits] digits, and powers of ten only when nothing else fits. */
    fun show(value: BigDecimal, digits: Int = 12, point: Char = ',', gap: String = "\u00A0"): String {
        // A long whole number keeps all its digits as long as they fit on the screen.
        val whole0 = value.precision() - value.scale()
        var short = value.round(MathContext(if (whole0 in digits..15) whole0 else digits, RoundingMode.HALF_UP)).stripTrailingZeros()
        if (short.signum() == 0) return "0"
        val size = short.precision() - short.scale()
        val minus = if (short.signum() < 0) "−" else ""
        short = short.abs()
        if (size > 15 || size < -6) {
            val power = size - 1
            val head = short.movePointLeft(power).stripTrailingZeros().toPlainString().replace('.', point)
            return "$minus${head}E${if (power < 0) "−" else ""}${Math.abs(power)}"
        }
        val plain = short.toPlainString()
        val whole = plain.substringBefore('.')
        val rest = plain.substringAfter('.', "")
        return minus + group(whole, gap) + if (rest.isEmpty()) "" else point + rest
    }

    fun group(whole: String, gap: String = "\u00A0"): String = if (whole.length < 5) whole else whole.reversed().chunked(3).joinToString(gap.reversed()).reversed()

    /** As a fraction when there is a simple one: 0.375 is 3/8. */
    fun fraction(value: BigDecimal): Pair<BigInteger, BigInteger>? {
        if (value.stripTrailingZeros().scale() <= 0 || value.abs() > BigDecimal(100_000)) return null
        // The next best fraction again and again, after Euclid.
        var rest = value.abs()
        var (h0, h1) = BigInteger.ZERO to BigInteger.ONE
        var (k0, k1) = BigInteger.ONE to BigInteger.ZERO
        for (i in 0 until 12) {
            val whole = rest.toBigInteger()
            val h = whole * h1 + h0
            val k = whole * k1 + k0
            if (k > BigInteger.valueOf(1000)) return null
            h0 = h1; h1 = h; k0 = k1; k1 = k
            val close = BigDecimal(h).divide(BigDecimal(k), context).subtract(value.abs()).abs()
            if (close < BigDecimal("1E-13")) return (if (value.signum() < 0) h.negate() else h) to k
            val left = rest.subtract(BigDecimal(whole))
            if (left.signum() == 0) return null
            rest = BigDecimal.ONE.divide(left, context)
        }
        return null
    }
}
