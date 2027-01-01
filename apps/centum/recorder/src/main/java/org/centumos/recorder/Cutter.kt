package org.centumos.recorder

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.content.Context
import java.nio.ByteOrder

/** Reads a recording back: for its shape and to cut a part out. */
class Cutter(private val context: Context) {
    /** Gives blocks of samples with the time of the first one in microseconds. Returning false ends the reading. */
    private fun read(uri: Uri, from: Long, block: (ShortArray, Long, Int, Int) -> Boolean) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            if (from > 0) extractor.seekTo(from, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!).apply {
                configure(format, null, null, 0)
                start()
            }
            val info = MediaCodec.BufferInfo()
            var fed = false
            while (true) {
                if (!fed) {
                    val index = codec.dequeueInputBuffer(5000)
                    if (index >= 0) {
                        val size = extractor.readSampleData(codec.getInputBuffer(index)!!, 0)
                        fed = size < 0
                        codec.queueInputBuffer(index, 0, size.coerceAtLeast(0), extractor.sampleTime.coerceAtLeast(0), if (fed) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                        if (!fed) extractor.advance()
                    }
                }
                val index = codec.dequeueOutputBuffer(info, 5000)
                if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    rate = codec.outputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    channels = codec.outputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else if (index >= 0) {
                    val samples = ShortArray(info.size / 2)
                    codec.getOutputBuffer(index)!!.apply { position(info.offset) }.order(ByteOrder.nativeOrder()).asShortBuffer().get(samples)
                    codec.releaseOutputBuffer(index, false)
                    if (samples.isNotEmpty() && !block(samples, info.presentationTimeUs, rate, channels)) return
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        } finally {
            codec?.release()
            extractor.release()
        }
    }

    /** The shape of a file that this app did not record itself. */
    fun shape(uri: Uri): ByteArray {
        val levels = ArrayList<Byte>()
        var peak = 0
        var filled = 0
        read(uri, 0) { samples, _, rate, channels ->
            val size = rate * channels * RecordService.BLOCK / 1000
            for (sample in samples) {
                peak = maxOf(peak, abs(sample))
                if (++filled >= size) {
                    levels += (Pcm.height(peak) * 127).toInt().toByte()
                    peak = 0
                    filled = 0
                }
            }
            true
        }
        return levels.toByteArray()
    }

    private fun abs(sample: Short) = kotlin.math.abs(sample.toInt())

    /** Writes the part into a new recording of the same format. Times are in milliseconds. */
    fun cut(recording: Recording, from: Long, to: Long, name: String, library: Library): Uri {
        val format = recording.format ?: Format.AAC
        val uri = library.create(format, name)
        try {
            library.open(uri).use { file ->
                var sink: Sink? = null
                read(recording.uri, from * 1000) { samples, time, rate, channels ->
                    val out = sink ?: Sink.open(format, file, rate, channels, Settings(context).bitrate).also { sink = it }
                    val part = part(samples, time, rate, channels, from * 1000, to * 1000)
                    if (part.isNotEmpty()) out.write(part, part.size)
                    time < to * 1000
                }
                (sink ?: error("the recording is empty")).finish()
            }
            library.publish(uri)
            return uri
        } catch (e: Exception) {
            library.drop(uri)
            throw e
        }
    }

    companion object {
        /** The samples of a block that lie between two moments. All times are in microseconds. */
        fun part(samples: ShortArray, time: Long, rate: Int, channels: Int, from: Long, to: Long): ShortArray {
            val frames = samples.size / channels
            fun frame(moment: Long) = ((moment - time) * rate / 1_000_000).coerceIn(0, frames.toLong()).toInt()
            val (first, last) = frame(from) to frame(to)
            return if (last <= first) ShortArray(0) else samples.copyOfRange(first * channels, last * channels)
        }
    }
}
