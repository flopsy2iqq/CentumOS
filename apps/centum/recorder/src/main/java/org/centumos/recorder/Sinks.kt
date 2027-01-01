package org.centumos.recorder

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.ParcelFileDescriptor
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

enum class Format(val label: String, val extension: String, val type: String) {
    WAV("WAV", "wav", "audio/x-wav"),
    FLAC("FLAC", "flac", "audio/flac"),
    AAC("AAC", "m4a", "audio/mp4"),
}

/** Takes samples and makes a file of them. */
interface Sink {
    fun write(samples: ShortArray, count: Int)

    /** Completes the file. */
    fun finish()

    companion object {
        fun open(format: Format, file: ParcelFileDescriptor, rate: Int, channels: Int, bitrate: Int): Sink = when (format) {
            Format.WAV -> WavSink(FileOutputStream(file.fileDescriptor).channel, rate, channels)
            Format.FLAC -> FlacSink(file.fileDescriptor, rate, channels)
            Format.AAC -> AacSink(file.fileDescriptor, rate, channels, bitrate)
        }

        private fun bytes(samples: ShortArray, count: Int): ByteBuffer =
            ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN).apply { asShortBuffer().put(samples, 0, count) }

        internal fun pack(samples: ShortArray, count: Int) = bytes(samples, count)
    }
}

/** The sizes in the header are kept up to date, so the file is whole even when the battery falls out. */
class WavSink(private val file: FileChannel, private val rate: Int, private val channels: Int) : Sink {
    private var size = 0L
    private var told = 0L

    init {
        file.position(0)
        file.write(Wav.header(rate, channels, 0))
    }

    override fun write(samples: ShortArray, count: Int) {
        val bytes = Sink.pack(samples, count)
        while (bytes.hasRemaining()) size += file.write(bytes)
        if (size - told > rate * channels * 2L * 3) header()
    }

    private fun header() {
        told = size
        file.write(Wav.header(rate, channels, size), 0)
    }

    override fun finish() {
        header()
        file.force(true)
        file.close()
    }
}

object Wav {
    const val HEADER = 44

    fun header(rate: Int, channels: Int, size: Long): ByteBuffer = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN).apply {
        // A WAV file cannot tell more than 4 GB, that is six hours of stereo.
        val data = size.coerceAtMost(0xFFFFFFFFL - HEADER).toInt()
        put("RIFF".toByteArray())
        putInt(data + HEADER - 8)
        put("WAVEfmt ".toByteArray())
        putInt(16)
        putShort(1)
        putShort(channels.toShort())
        putInt(rate)
        putInt(rate * channels * 2)
        putShort((channels * 2).toShort())
        putShort(16)
        put("data".toByteArray())
        putInt(data)
        flip()
    }

    /** Writes the true length into a file that was cut off. Returns false when this is no WAV file of this app. */
    fun repair(file: FileDescriptor): Boolean {
        val channel = FileInputStream(file).channel
        val size = channel.size()
        if (size <= HEADER) return false
        val old = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
        channel.read(old, 0)
        if (String(old.array(), 0, 4) != "RIFF" || String(old.array(), 36, 4) != "data") return false
        FileOutputStream(file).channel.write(header(old.getInt(24), old.getShort(22).toInt(), size - HEADER), 0)
        return true
    }
}

/** What both encoders of Android have in common. */
abstract class CodecSink(private val rate: Int, private val channels: Int, format: MediaFormat) : Sink {
    protected val codec: MediaCodec = MediaCodec.createEncoderByType(format.getString(MediaFormat.KEY_MIME)!!)
    private val info = MediaCodec.BufferInfo()
    protected var samples = 0L

    init {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
    }

    protected abstract fun format(format: MediaFormat)
    protected abstract fun data(buffer: ByteBuffer, info: MediaCodec.BufferInfo)

    private val time get() = samples / channels * 1_000_000 / rate

    override fun write(samples: ShortArray, count: Int) {
        val bytes = Sink.pack(samples, count)
        while (bytes.hasRemaining()) {
            val index = codec.dequeueInputBuffer(20_000)
            if (index >= 0) {
                val buffer = codec.getInputBuffer(index)!!
                val part = bytes.slice(bytes.position(), minOf(bytes.remaining(), buffer.capacity() / (2 * channels) * (2 * channels)))
                val size = part.remaining()
                buffer.put(part)
                codec.queueInputBuffer(index, 0, size, time, 0)
                bytes.position(bytes.position() + size)
                this.samples += size / 2
            }
            drain(false)
        }
    }

    protected fun drain(end: Boolean) {
        while (true) {
            val index = codec.dequeueOutputBuffer(info, if (end) 20_000 else 0)
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format(codec.outputFormat)
            else if (index >= 0) {
                if (info.size > 0) data(codec.getOutputBuffer(index)!!.apply { position(info.offset); limit(info.offset + info.size) }, info)
                codec.releaseOutputBuffer(index, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            } else if (!end) return
        }
    }

    protected fun end() {
        while (true) {
            val index = codec.dequeueInputBuffer(20_000)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                break
            }
            drain(false)
        }
        drain(true)
        codec.stop()
        codec.release()
    }
}

class FlacSink(file: FileDescriptor, rate: Int, private val channels: Int) : CodecSink(
    rate, channels, MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_FLAC, rate, channels).apply {
        setInteger(MediaFormat.KEY_FLAC_COMPRESSION_LEVEL, 5)
        // The encoder wants a number here, but a lossless format has no use for it.
        setInteger(MediaFormat.KEY_BIT_RATE, rate * channels * 16)
    },
) {
    private val out = FileOutputStream(file).channel
    private var started = false

    override fun format(format: MediaFormat) {
        // The head of the file comes either here or as the first data.
        val head = format.getByteBuffer("csd-0") ?: return
        if (!started) out.write(head.duplicate())
        started = true
    }

    override fun data(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0 && started) return
        started = true
        out.write(buffer)
    }

    override fun finish() {
        end()
        // The encoder did not know the length when it wrote the head. Without it players show no duration.
        Flac.length(samples / channels, out)
        out.force(true)
        out.close()
    }
}

object Flac {
    private const val LENGTH = 21L // "fLaC", 4 bytes for the block, 10 for sizes, then 28 bits before the 36 bits of the length

    fun length(samples: Long, file: FileChannel) {
        if (file.size() < 42) return
        val old = ByteBuffer.allocate(1)
        // A channel that only writes cannot read the other half of this byte back: it holds the lower bits of the sample size.
        val half = BITS_16
        old.put(((half shl 4) or (samples shr 32 and 0xF).toInt()).toByte()).flip()
        file.write(old, LENGTH)
        file.write(ByteBuffer.allocate(4).putInt(samples.toInt()).apply { flip() }, LENGTH + 1)
    }

    /** Sixteen bits are stored as fifteen. Four of the five bits stand in the byte that also starts the length. */
    private const val BITS_16 = 15
}

class AacSink(file: FileDescriptor, rate: Int, channels: Int, bitrate: Int) : CodecSink(
    rate, channels, MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, channels).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, bitrate * 1000)
    },
) {
    private val muxer = MediaMuxer(file, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private var track = -1

    override fun format(format: MediaFormat) {
        track = muxer.addTrack(format)
        muxer.start()
    }

    override fun data(buffer: ByteBuffer, info: MediaCodec.BufferInfo) {
        if (track >= 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) muxer.writeSampleData(track, buffer, info)
    }

    override fun finish() {
        end()
        if (track >= 0) muxer.stop()
        muxer.release()
    }
}
