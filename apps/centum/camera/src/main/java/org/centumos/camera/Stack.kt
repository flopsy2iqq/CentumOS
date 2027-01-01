package org.centumos.camera

import android.media.Image
import java.nio.ByteBuffer

/** Adds pictures of one series. See stack.h. */
class Stack(width: Int, height: Int) : AutoCloseable {
    private var handle = create(width, height).also { if (it == 0L) throw OutOfMemoryError("pictures do not fit into memory") }

    fun add(image: Image) {
        val (y, u, v) = image.planes
        add(handle, y.buffer, y.rowStride, y.pixelStride, u.buffer, u.rowStride, u.pixelStride, v.buffer, v.rowStride, v.pixelStride)
    }

    /** NV21, as [android.graphics.YuvImage] takes it. */
    fun finish(plan: Plan, detail: Float, sharpen: Float, out: ByteArray) = finish(handle, plan.minGain, plan.maxGain, detail, sharpen, out)

    override fun close() {
        destroy(handle)
        handle = 0
    }

    companion object {
        init {
            System.loadLibrary("stack")
        }

        fun sharpness(image: Image): Double {
            val y = image.planes[0]
            return sharpness(y.buffer, y.rowStride, y.pixelStride, image.width, image.height)
        }

        @JvmStatic private external fun create(width: Int, height: Int): Long
        @JvmStatic private external fun destroy(handle: Long)
        @JvmStatic private external fun add(
            handle: Long, y: ByteBuffer, yStride: Int, yStep: Int,
            u: ByteBuffer, uStride: Int, uStep: Int, v: ByteBuffer, vStride: Int, vStep: Int,
        )
        @JvmStatic private external fun finish(handle: Long, minGain: Float, maxGain: Float, detail: Float, sharpen: Float, out: ByteArray)
        @JvmStatic private external fun sharpness(y: ByteBuffer, stride: Int, step: Int, width: Int, height: Int): Double
    }
}
