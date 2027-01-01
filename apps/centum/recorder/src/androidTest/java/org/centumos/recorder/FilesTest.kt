package org.centumos.recorder

import android.media.MediaMetadataRetriever
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

/** Writes ten seconds in every format, reads them back and cuts a part out. */
class FilesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val library = Library(context)
    private val rate = 48000

    private fun length(uri: android.net.Uri) = MediaMetadataRetriever().run {
        setDataSource(context, uri)
        extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong().also { release() }
    }

    /** Silence, but a loud tone from the fourth to the sixth second. */
    private fun write(format: Format, name: String) = library.create(format, name).also { uri ->
        library.open(uri).use { file ->
            val sink = Sink.open(format, file, rate, 1, 128)
            val block = ShortArray(rate / 20)
            for (i in 0 until 200) {
                for (k in block.indices) {
                    val at = i * block.size + k
                    block[k] = if (at / rate in 4..5) (12000 * sin(2 * PI * 440 * at / rate)).toInt().toShort() else 0
                }
                sink.write(block, block.size)
            }
            sink.finish()
        }
        library.publish(uri)
    }

    @Test fun everyFormatSurvivesWritingReadingAndCutting() {
        for (format in Format.entries) {
            val uri = write(format, "Test ${format.label}")
            val found = library.find(uri)
            assertNotNull("${format.label} is in the list", found)
            assertEquals("${format.label} length", 10_000.0, length(uri).toDouble(), 120.0)

            val shape = Cutter(context).shape(uri)
            assertEquals("${format.label} shape", 200.0, shape.size.toDouble(), 4.0)
            assertTrue("${format.label} tone", shape[100] > 90)
            assertTrue("${format.label} silence", shape[40] < 30)

            val part = Cutter(context).cut(found!!, 4_000, 6_000, "Part ${format.label}", library)
            assertEquals("${format.label} part", 2_000.0, length(part).toDouble(), 100.0)
            val tone = Cutter(context).shape(part)
            assertTrue("${format.label} part is the tone", tone.drop(2).dropLast(3).all { it > 90 })
            library.trash(part)
            assertTrue("the trash", library.find(part) == null)
            library.drop(part)
        }
    }

    @Test fun aSuddenEndLeavesAWholeFile() {
        val uri = library.create(Format.WAV, "Sudden end")
        library.open(uri).use { file ->
            val sink = Sink.open(Format.WAV, file, rate, 1, 128)
            sink.write(ShortArray(rate) { 1000 }, rate)
            // Nobody calls finish().
        }
        assertEquals(1, library.rescue(null))
        assertEquals(1000.0, length(uri).toDouble(), 20.0)
        library.drop(uri)
    }

    @Test fun marksAndShapesAreKept() {
        val uri = write(Format.AAC, "Marks")
        library.save(uri, Notes(byteArrayOf(1, 2, 127), listOf(100L, 5000L)))
        val back = library.notes(uri)!!
        assertEquals(listOf(100L, 5000L), back.marks)
        assertEquals(listOf<Byte>(1, 2, 127), back.levels.toList())
        library.drop(uri)
        assertEquals(null, library.notes(uri))
    }
}
