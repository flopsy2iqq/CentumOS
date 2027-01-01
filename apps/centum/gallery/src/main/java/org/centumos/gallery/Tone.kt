package org.centumos.gallery

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/** The light and the colours of a picture. Every value runs from -1 to 1, and 0 changes nothing. */
data class Tone(val light: Float = 0f, val contrast: Float = 0f, val shadows: Float = 0f, val highlights: Float = 0f, val warmth: Float = 0f, val colour: Float = 0f) {
    val nothing get() = this == Tone()

    /** The new brightness for every old one. */
    fun curve(): IntArray = IntArray(256) { i ->
        var x = i / 255.0
        x = x.pow(2.0.pow(-light * 1.1))
        // Dark and bright parts are moved without the other ones.
        x += shadows * 0.28 * x.pow(0.5) * exp(-(x * x) / 0.09)
        x = x.coerceIn(0.0, 1.0)
        x += highlights * 0.28 * (1 - x).pow(0.5) * exp(-((1 - x) * (1 - x)) / 0.09)
        if (contrast != 0f) {
            val s = x * x * (3 - 2 * x)
            x = if (contrast > 0) x + (s - x) * contrast * 1.2 else x + (0.5 - x) * -contrast * 0.55
        }
        (x * 255 + 0.5).toInt().coerceIn(0, 255)
    }.also { curve ->
        // With strong values a darker point could overtake a brighter one, and smooth walls would get rings.
        for (i in 1..255) curve[i] = max(curve[i], curve[i - 1])
    }

    /** The same work for the small copy on the screen and for the large file, so both look alike. */
    fun apply(pixels: IntArray, from: Int = 0, to: Int = pixels.size) {
        if (nothing) return
        val curve = curve()
        // How many times brighter a point gets, in 1/4096.
        val gain = IntArray(256) { if (it == 0) 4096 else curve[it] * 4096 / it }
        val lift = curve[0]
        val (red, blue) = (4096 * (1 + warmth * 0.16)).toInt() to (4096 * (1 - warmth * 0.16)).toInt()
        val strong = (4096 * (1 + if (colour > 0) colour * 1.1f else colour)).toInt()
        for (i in from until to) {
            val p = pixels[i]
            var r = p shr 16 and 255
            var g = p shr 8 and 255
            var b = p and 255
            val y = (r * 77 + g * 151 + b * 28) shr 8
            val k = gain[y]
            r = ((r * k) shr 12) + lift
            g = ((g * k) shr 12) + lift
            b = ((b * k) shr 12) + lift
            r = (r * red) shr 12
            b = (b * blue) shr 12
            if (strong != 4096) {
                val n = (r * 77 + g * 151 + b * 28) shr 8
                r = n + (((r - n) * strong) shr 12)
                g = n + (((g - n) * strong) shr 12)
                b = n + (((b - n) * strong) shr 12)
            }
            pixels[i] = (p and -0x1000000) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
        }
    }

    companion object {
        /** Looks at a picture and proposes values, as a careful person would. */
        fun auto(pixels: IntArray): Tone {
            if (pixels.isEmpty()) return Tone()
            val count = IntArray(256)
            var (red, blue, green) = Triple(0L, 0L, 0L)
            for (p in pixels) {
                val (r, g, b) = Triple(p shr 16 and 255, p shr 8 and 255, p and 255)
                count[(r * 77 + g * 151 + b * 28) shr 8]++
                red += r; green += g; blue += b
            }
            fun at(part: Double): Double {
                var left = pixels.size * part
                for (i in 0..255) { left -= count[i]; if (left <= 0) return i / 255.0 }
                return 1.0
            }
            val (low, middle, high) = Triple(at(0.02), at(0.5), at(0.98))
            val light = (((0.44 - middle) * 1.1).coerceIn(-0.25, 0.45)).toFloat()
            val contrast = ((0.85 - (high - low)) * 0.9).coerceIn(0.0, 0.45).toFloat()
            val shadows = if (low < 0.05 && middle < 0.4) ((0.4 - middle) * 1.2).coerceIn(0.0, 0.4).toFloat() else 0f
            val highlights = if (high > 0.97 && middle > 0.45) -0.2f else 0f
            // Only a clear cast of colour is taken back, and only a part of it: a sunset has to stay red.
            val cast = (blue - red).toDouble() / max(1, (red + blue + green) / 3)
            val warmth = if (abs(cast) > 0.12) (cast * 0.35).coerceIn(-0.2, 0.2).toFloat() else 0f
            return Tone(light, contrast, shadows, highlights, warmth, 0.1f)
        }
    }
}

/** How a picture is cut and turned. [left] to [bottom] are parts of the picture after the quarter turns, from 0 to 1. */
data class Cut(val turns: Int = 0, val mirror: Boolean = false, val angle: Float = 0f, val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val nothing get() = this == Cut()

    /** The sides of the picture after the quarter turns. */
    fun sides(w: Int, h: Int) = if (turns % 2 == 0) w to h else h to w

    /** How much larger a slanted picture must be, so that no empty corner shows inside the frame. */
    fun scale(w: Float, h: Float): Float {
        val (a, b) = (right - left) * w / 2 to (bottom - top) * h / 2
        val (x, y) = (left + right) / 2 * w to (top + bottom) / 2 * h
        val (c, s) = abs(cos(Math.toRadians(angle.toDouble()))).toFloat() to abs(sin(Math.toRadians(angle.toDouble()))).toFloat()
        val roomX = min(x, w - x)
        val roomY = min(y, h - y)
        return max(1f, max((a * c + b * s) / roomX, (a * s + b * c) / roomY))
    }

    /** One more quarter to the right. The frame turns along. */
    fun turned() = copy(turns = (turns + 1) % 4, left = 1 - bottom, top = left, right = 1 - top, bottom = right)

    fun mirrored() = copy(mirror = !mirror, left = 1 - right, right = 1 - left, angle = -angle)

    /** The largest frame with these sides in the middle of the present one. [ratio] is width to height in points, null is free. */
    fun shaped(ratio: Float?, w: Float, h: Float): Cut {
        if (ratio == null) return this
        val (wide, high) = w to h
        val (fw, fh) = if (wide / high > ratio) high * ratio / wide to 1f else 1f to wide / ratio / high
        return copy(left = (1 - fw) / 2, right = (1 + fw) / 2, top = (1 - fh) / 2, bottom = (1 + fh) / 2)
    }
}
