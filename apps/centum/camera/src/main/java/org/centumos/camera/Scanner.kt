package org.centumos.camera

import android.media.Image
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer

/** What a code says, and what it is good for. */
data class Code(val text: String, val kind: Kind, val title: String) {
    enum class Kind { LINK, WIFI, PHONE, MAIL, PLACE, TEXT }

    /** The name and the password of a Wi-Fi network. */
    val wifi: Pair<String, String>? get() = if (kind == Kind.WIFI) (field("S") ?: "") to (field("P") ?: "") else null

    private fun field(name: String): String? {
        val body = text.drop(5)
        var at = 0
        while (at < body.length) {
            val value = StringBuilder()
            val key = body.substring(at).substringBefore(':', "")
            at += key.length + 1
            while (at < body.length && body[at] != ';') {
                // A backslash protects the signs that mean something.
                if (body[at] == '\\' && at + 1 < body.length) at++
                value.append(body[at++])
            }
            at++
            if (key.equals(name, ignoreCase = true)) return value.toString()
        }
        return null
    }

    companion object {
        fun of(text: String): Code {
            val low = text.lowercase()
            return when {
                low.startsWith("http://") || low.startsWith("https://") -> Code(text, Kind.LINK, host(text))
                low.startsWith("wifi:") -> Code(text, Kind.WIFI, "").let { it.copy(title = it.wifi!!.first) }
                low.startsWith("tel:") -> Code(text, Kind.PHONE, text.drop(4))
                low.startsWith("mailto:") -> Code(text, Kind.MAIL, text.drop(7).substringBefore('?'))
                low.startsWith("geo:") -> Code(text, Kind.PLACE, text.drop(4).substringBefore('?'))
                else -> Code(text, Kind.TEXT, text)
            }
        }

        /** The part of a link that tells where it leads. What stands before an @ is a trick to hide it. */
        fun host(link: String): String = link.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfterLast('@')
    }
}

/** Looks for a QR code or a bar code in a picture of the camera. */
class Scanner {
    private val reader = MultiFormatReader().apply { setHints(mapOf(DecodeHintType.TRY_HARDER to true)) }
    private var turned = false
    private var bytes = ByteArray(0)

    fun read(image: Image): Code? {
        val plane = image.planes[0]
        val size = plane.buffer.remaining()
        if (bytes.size != size) bytes = ByteArray(size)
        plane.buffer.get(bytes)
        val flat = PlanarYUVLuminanceSource(bytes, plane.rowStride, image.height, 0, 0, image.width, image.height, false)
        // Bar codes are only found along the rows, so every second picture lies on its side.
        turned = !turned
        return read(if (turned) Turned(flat) else flat)
    }

    fun read(source: LuminanceSource): Code? = try {
        Code.of(reader.decodeWithState(BinaryBitmap(HybridBinarizer(source))).text)
    } catch (_: NotFoundException) {
        null
    } finally {
        reader.reset()
    }

    private class Turned(source: LuminanceSource) : LuminanceSource(source.height, source.width) {
        private val pixels = ByteArray(width * height).also { out ->
            val from = source.matrix
            for (y in 0 until height) for (x in 0 until width) out[y * width + x] = from[(source.height - 1 - x) * source.width + y]
        }

        override fun getRow(y: Int, row: ByteArray?): ByteArray {
            val out = row?.takeIf { it.size >= width } ?: ByteArray(width)
            System.arraycopy(pixels, y * width, out, 0, width)
            return out
        }

        override fun getMatrix() = pixels
    }
}
