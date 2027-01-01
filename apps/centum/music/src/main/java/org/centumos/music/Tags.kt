package org.centumos.music

import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What Android does not read from a file: the words of a song, and how loud it was mastered. */
data class Tags(val words: String? = null, /** In decibels. */ val gain: Float? = null) {
    companion object {
        private const val MOST = 4 * 1024 * 1024

        fun read(input: InputStream): Tags = try {
            BufferedInputStream(input).use { stream ->
                val head = stream.readNBytes(4)
                when {
                    head.size < 4 -> Tags()
                    head.decodeToString(0, 3) == "ID3" -> id3(stream, head[3].toInt())
                    head.decodeToString() == "fLaC" -> flac(stream)
                    else -> Tags()
                }
            }
        } catch (_: Exception) {
            // A strange file plays without words.
            Tags()
        }

        private fun number(bytes: ByteArray, at: Int, bits: Int) = (0 until 4).fold(0) { sum, i -> (sum shl bits) or (bytes[at + i].toInt() and ((1 shl bits) - 1)) }

        private fun id3(stream: InputStream, version: Int): Tags {
            if (version !in 3..4) return Tags()
            val head = stream.readNBytes(6)
            val size = number(head, 2, 7)
            if (size !in 1..MOST) return Tags()
            val body = stream.readNBytes(size)
            var at = 0
            // An extended head has no use here.
            if (head[1].toInt() and 0x40 != 0) at = if (version == 4) number(body, 0, 7) else number(body, 0, 8) + 4
            var words: String? = null
            var gain: Float? = null
            while (at + 10 < body.size && body[at] != 0.toByte()) {
                val name = body.decodeToString(at, at + 4)
                val long = number(body, at + 4, if (version == 4) 7 else 8)
                val from = at + 10
                if (long <= 0 || from + long > body.size) break
                if (name == "USLT") words = text(body, from, from + long, skip = 3)?.second
                if (name == "TXXX") text(body, from, from + long, skip = 0)?.let { (title, value) -> 
                    if (title.equals("REPLAYGAIN_TRACK_GAIN", true)) gain = gain(value)
                    // Some programs put the words here, for example "lyrics-eng".
                    if (words == null && (title.startsWith("lyrics", true) || title.equals("UNSYNCEDLYRICS", true))) words = value
                }
                at = from + long
            }
            return Tags(words?.trim()?.ifEmpty { null }, gain)
        }

        /** A frame holds the kind of letters, maybe a language, a title that ends with zero, and the text. */
        private fun text(body: ByteArray, from: Int, to: Int, skip: Int): Pair<String, String>? {
            val kind = body[from].toInt()
            val wide = kind == 1 || kind == 2
            val letters = when (kind) { 0 -> Charsets.ISO_8859_1; 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> return null }
            val start = from + 1 + skip
            var end = start
            val step = if (wide) 2 else 1
            while (end + step <= to && !(body[end] == 0.toByte() && (!wide || body[end + 1] == 0.toByte()))) end += step
            if (end + step > to) return null
            return String(body, start, end - start, letters) to String(body, end + step, to - end - step, letters).trimEnd('\u0000')
        }

        private fun flac(stream: InputStream): Tags {
            while (true) {
                val head = stream.readNBytes(4)
                if (head.size < 4) return Tags()
                val size = number(byteArrayOf(0, head[1], head[2], head[3]), 0, 8)
                if (head[0].toInt() and 0x7F == 4 && size <= MOST) return vorbis(stream.readNBytes(size))
                if (head[0].toInt() and 0x80 != 0) return Tags()
                stream.skipNBytes(size.toLong())
            }
        }

        private fun vorbis(bytes: ByteArray): Tags {
            val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            fun next(): String {
                val size = data.getInt()
                require(size in 0..data.remaining())
                return ByteArray(size).also(data::get).decodeToString()
            }
            next()
            var tags = Tags()
            repeat(data.getInt()) {
                val line = next()
                val value = line.substringAfter('=')
                when (line.substringBefore('=').uppercase()) {
                    "LYRICS", "UNSYNCEDLYRICS" -> tags = tags.copy(words = value.trim().ifEmpty { null })
                    "REPLAYGAIN_TRACK_GAIN" -> tags = tags.copy(gain = gain(value))
                }
            }
            return tags
        }

        private fun gain(value: String) = Regex("""[-+]?\d+(\.\d+)?""").find(value)?.value?.toFloatOrNull()?.takeIf { it in -40f..40f }

        /** Songs can only get quieter here, so everything is measured against 6 dB of room. */
        fun volume(gain: Float?): Float = if (gain == null) volume(-6f) else Math.pow(10.0, ((gain - 2).coerceIn(-30f, 0f)) / 20.0).toFloat()

        private val stamp = Regex("""\[(\d+):(\d\d)(?:[.:](\d{1,3}))?]""")

        /** Words with times, as LRC files have them: pairs of milliseconds and a line. Null when there are no times. */
        fun timed(words: String): List<Pair<Long, String>>? {
            val out = words.lineSequence().flatMap { line ->
                val stamps = stamp.findAll(line).toList()
                val bare = line.replace(stamp, "").trim()
                stamps.map { found ->
                    val (minute, second, part) = found.destructured
                    minute.toLong() * 60_000 + second.toLong() * 1000 + (if (part.isEmpty()) 0 else part.padEnd(3, '0').toLong()) to bare
                }
            }.sortedBy { it.first }.toList()
            return out.ifEmpty { null }
        }
    }
}
