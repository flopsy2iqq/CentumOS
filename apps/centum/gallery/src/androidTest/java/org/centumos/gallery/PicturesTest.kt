package org.centumos.gallery

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class PicturesTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Red, green on top, blue, white below. */
    private fun four(w: Int = 400, h: Int = 200) = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
        val canvas = Canvas(this)
        for ((i, color) in listOf(Color.RED, Color.GREEN, Color.BLUE, Color.WHITE).withIndex())
            canvas.drawRect(i % 2 * w / 2f, i / 2 * h / 2f, (i % 2 + 1) * w / 2f, (i / 2 + 1) * h / 2f, Paint().apply { this.color = color })
    }

    private fun Bitmap.corners() = listOf(getPixel(5, 5), getPixel(width - 6, 5), getPixel(5, height - 6), getPixel(width - 6, height - 6))

    @Test fun turnsAndMirrors() {
        val turned = Edit(Cut().turned()).draw(four())
        assertEquals(200 to 400, turned.width to turned.height)
        assertEquals(listOf(Color.BLUE, Color.RED, Color.WHITE, Color.GREEN), turned.corners())
        assertEquals(listOf(Color.GREEN, Color.RED, Color.WHITE, Color.BLUE), Edit(Cut().mirrored()).draw(four()).corners())
        // What a person sees is mirrored, whichever way the picture was turned before.
        assertEquals(listOf(Color.RED, Color.BLUE, Color.GREEN, Color.WHITE), Edit(Cut().turned().mirrored()).draw(four()).corners())
    }

    @Test fun cuts() {
        val part = Edit(Cut(left = 0.5f, top = 0f, right = 1f, bottom = 0.5f)).draw(four())
        assertEquals(200 to 100, part.width to part.height)
        assertEquals(List(4) { Color.GREEN }, part.corners())
        for (one in Edit(Cut(angle = 20f)).draw(four()).corners()) assertEquals(255, Color.alpha(one))
    }

    @Test fun smallAndLargeLookAlike() {
        val edit = Edit(Cut(angle = 5f, left = 0.1f), Tone(0.3f, 0.2f, 0.4f, -0.3f, 0.2f, 0.3f))
        val small = edit.draw(four(200, 100))
        val large = edit.draw(four(2000, 1000))
        for ((x, y) in listOf(0.2f to 0.2f, 0.8f to 0.2f, 0.2f to 0.8f, 0.8f to 0.8f)) {
            val (a, b) = small.getPixel((x * small.width).toInt(), (y * small.height).toInt()) to large.getPixel((x * large.width).toInt(), (y * large.height).toInt())
            for (k in 0..16 step 8) assertTrue(abs((a shr k and 255) - (b shr k and 255)) <= 3)
        }
    }

    @Test fun hiddenLettersCannotBeRead() {
        val page = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(-1); Canvas(this).drawText("SECRET 1234", 40f, 170f, Paint().apply { textSize = 60f }) }
        val stroke = Stroke(true, 0, 0.2f).apply { points += listOf(0.02f, 0.5f, 0.95f, 0.5f) }
        val out = Edit(strokes = listOf(stroke)).draw(page)
        // Inside one square all points are the same.
        val square = 600 / 26
        var edges = 0
        for (x in 60 until 540) if (out.getPixel(x, 150) != out.getPixel(x + 1, 150)) edges++
        assertTrue("$edges changes", edges <= 480 / square + 2)
        assertNotEquals(page.getPixel(60, 150), 0)
        assertEquals(page.getPixel(300, 20), out.getPixel(300, 20))
    }

    @Test fun savesAndReadsItsOwn() {
        EditActivity.save(context, four(), "centum test", 1_600_000_000_000, null)
        val found = Library(context).items().first { it.name.startsWith("centum test") }
        assertEquals(400 to 200, found.width to found.height)
        assertEquals(1_600_000_000_000, found.date)
        assertTrue(abs(Color.red(Actions.decode(context, found.uri, 400).getPixel(20, 20)) - 255) < 12)
        context.contentResolver.delete(found.uri, null, null)
    }

    /** The film comes from the test script. */
    @Test fun cutsFilms() {
        val film = Library(context).items().first { it.film }
        val out = File(context.cacheDir, "part.mp4")
        for ((from, to, silent) in listOf(Triple(3000L, 6000L, false), Triple(0L, 4000L, true))) {
            ParcelFileDescriptor.open(out, ParcelFileDescriptor.parseMode("rwt")).use { Cutter.cut(context, film.uri, it, from, to, silent, 1_600_000_000_000) }
            MediaMetadataRetriever().use { about ->
                about.setDataSource(out.path)
                val length = about.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
                assertTrue("$length", length in (to - from - 200)..(to - from + 1300))
                assertEquals(if (silent) null else "yes", about.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
                assertTrue(about.getFrameAtTime(1_000_000) != null)
                assertEquals("20200913T122640", about.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)?.take(15))
            }
        }
    }

    @Test fun manyPicturesAreListedFast() {
        val start = System.nanoTime()
        Library(context).items()
        val time = (System.nanoTime() - start) / 1_000_000
        android.util.Log.i("CentumGallery", "The list took $time ms")
        assertTrue("$time ms", time < 3000)
    }
}
