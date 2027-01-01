package org.centumos.gallery

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.IOException
import java.nio.ByteBuffer

/** Takes a part out of a film without making the picture anew. So it takes seconds and loses nothing. */
object Cutter {
    /** [from] and [to] are milliseconds. The start moves back to the nearest full picture, which is a second away at most in films of a phone. */
    fun cut(context: Context, film: Uri, out: ParcelFileDescriptor, from: Long, to: Long, silent: Boolean = false) {
        val extractor = MediaExtractor()
        val muxer = MediaMuxer(out.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            extractor.setDataSource(context, film, null)
            val tracks = HashMap<Int, Int>()
            var size = 1 shl 20
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val kind = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (!kind.startsWith("video/") && (silent || !kind.startsWith("audio/"))) continue
                tracks[i] = muxer.addTrack(format)
                extractor.selectTrack(i)
                if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) size = maxOf(size, format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE))
            }
            if (tracks.isEmpty()) throw IOException("There is nothing in this film")
            MediaMetadataRetriever().use { about ->
                about.setDataSource(context, film)
                about.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull()?.let(muxer::setOrientationHint)
            }
            muxer.start()
            extractor.seekTo(from * 1000, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buffer = ByteBuffer.allocateDirect(size)
            val info = MediaCodec.BufferInfo()
            val start = extractor.sampleTime.coerceAtLeast(0)
            var written = 0
            while (true) {
                val track = extractor.sampleTrackIndex
                if (track < 0 || extractor.sampleTime > to * 1000) break
                info.size = extractor.readSampleData(buffer, 0)
                if (info.size < 0) break
                // Sound that lies before the first picture would come too early.
                if (extractor.sampleTime >= start) {
                    info.offset = 0
                    info.presentationTimeUs = extractor.sampleTime - start
                    info.flags = if (extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                    muxer.writeSampleData(tracks.getValue(track), buffer, info)
                    written++
                }
                extractor.advance()
            }
            if (written == 0) throw IOException("The part is empty")
            muxer.stop()
        } finally {
            extractor.release()
            muxer.release()
        }
    }
}
