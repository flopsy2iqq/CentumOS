package org.centumos.notes

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import java.io.File
import java.io.IOException

/** What a file of a note is, told by its name. */
object Kind {
    fun voice(name: String) = name.endsWith(".m4a")
    fun drawing(name: String) = name.startsWith("drawing-")
    fun picture(name: String) = name.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "avif")

    /** Not much larger than needed, because a photo of 13 megapixels takes 50 MB. */
    fun decode(file: File, wide: Int): Bitmap? = try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            val small = minOf(info.size.width, info.size.height)
            decoder.setTargetSampleSize((small / wide.coerceAtLeast(1)).coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    } catch (_: IOException) {
        null
    }
}
