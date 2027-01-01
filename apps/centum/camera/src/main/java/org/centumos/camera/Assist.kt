package org.centumos.camera

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import kotlin.math.abs
import kotlin.math.sqrt

/** Looks at small copies of the preview and shows what the eye misses. Does nothing while every helper is off. */
class Assist(private val view: SurfaceView, private val overlay: Overlay) {
    data class Wish(val histogram: Boolean = false, val zebra: Boolean = false, val edges: Boolean = false) {
        val any get() = histogram || zebra || edges
    }

    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var copy: Bitmap? = null

    @Volatile private var wish = Wish()

    fun show(new: Wish) {
        if (new == wish) return
        wish = new
        if (!new.any) return stop()
        if (thread == null) {
            thread = HandlerThread("helpers").apply { start() }
            handler = Handler(thread!!.looper)
            next()
        }
    }

    fun stop() {
        wish = Wish()
        thread?.quitSafely()
        thread = null
        handler = null
        main.post {
            if (wish.any) return@post
            overlay.histogram = null
            overlay.marks = null
        }
    }

    private fun next() {
        val worker = handler ?: return
        worker.postDelayed({
            if (!wish.any) return@postDelayed
            val (w, h) = view.width to view.height
            if (w == 0 || !view.holder.surface.isValid) return@postDelayed next()
            val small = copy?.takeIf { it.height == WIDTH * h / w } ?: Bitmap.createBitmap(WIDTH, WIDTH * h / w, Bitmap.Config.ARGB_8888)
            copy = small
            try {
                PixelCopy.request(view, small, { result ->
                    if (result == PixelCopy.SUCCESS && wish.any) look(small)
                    next()
                }, worker)
            } catch (_: IllegalArgumentException) {
                // The surface went away in between.
                next()
            }
        }, 110)
    }

    private fun look(picture: Bitmap) {
        val now = wish
        val (w, h) = picture.width to picture.height
        val pixels = IntArray(w * h)
        picture.getPixels(pixels, 0, w, 0, 0, w, h)
        val light = IntArray(w * h) { pixels[it].run { (Color.red(this) * 77 + Color.green(this) * 151 + Color.blue(this) * 28) shr 8 } }
        val curve = if (now.histogram) histogram(light) else null
        val marks = if (now.zebra || now.edges) Bitmap.createBitmap(marks(light, w, h, now), w, h, Bitmap.Config.ARGB_8888) else null
        main.post {
            if (!wish.any) return@post
            overlay.histogram = curve
            overlay.marks = marks
        }
    }

    companion object {
        private const val WIDTH = 270

        /** Roots make small peaks visible next to a large one. */
        fun histogram(light: IntArray): FloatArray {
            val bins = IntArray(64)
            for (value in light) bins[value shr 2]++
            val most = bins.max().coerceAtLeast(1)
            return FloatArray(64) { sqrt(bins[it].toFloat() / most) }
        }

        /** Stripes over white parts that lost their detail, and dots on sharp edges. */
        fun marks(light: IntArray, w: Int, h: Int, wish: Wish): IntArray {
            val out = IntArray(w * h)
            for (y in 1 until h - 1) for (x in 1 until w - 1) {
                val at = y * w + x
                if (wish.zebra && light[at] >= 250) {
                    if ((x + y) % 8 < 4) out[at] = 0xC0101114.toInt()
                } else if (wish.edges) {
                    val second = abs(4 * light[at] - light[at - 1] - light[at + 1] - light[at - w] - light[at + w])
                    if (second > 72) out[at] = 0xFFE06A5C.toInt()
                }
            }
            return out
        }
    }
}
