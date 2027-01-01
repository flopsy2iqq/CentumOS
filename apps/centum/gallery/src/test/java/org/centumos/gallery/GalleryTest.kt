package org.centumos.gallery

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class GalleryTest {
    private fun item(id: Long, date: Long = 0, loved: Boolean = false, size: Long = 100, width: Int = 10, folder: String = "DCIM/Camera/") = Item(id, false, "$id.jpg", 1, "Camera", folder, date, width, 10, size, 0, loved, "image/jpeg")

    @Test fun daysAndRows() {
        val day = 24L * 3600 * 1000
        val items = listOf(item(1, 2 * day + 5), item(2, 2 * day + 4), item(3, 2 * day + 3), item(4, 2 * day + 2), item(5, 1))
        val lines = Days.lines(items, 3, ZoneOffset.UTC)
        assertEquals(listOf("Day", "Row", "Row", "Day", "Row"), lines.map { it.javaClass.simpleName })
        assertEquals(Line.Day(LocalDate.of(1970, 1, 3), 4), lines[0])
        assertEquals(listOf(4L), (lines[2] as Line.Row).items.map { it.id })
        assertEquals(2, Days.plain(items, 4, ZoneOffset.UTC).size)
    }

    @Test fun theCameraStandsFirst() {
        val albums = Library.albums(listOf(item(1, 9, folder = "Pictures/New/").copy(album = 2), item(2, 5)))
        assertEquals("DCIM/Camera/", albums[0].folder)
    }

    private fun scene(shift: Int, noise: Int = 0) = IntArray(72) { i -> (i * 37 + shift * (i % 9) * 91) % 2550 + if (noise > 0) i * 7 % noise else 0 }

    @Test fun likeness() {
        assertEquals(Likeness.print(scene(1)), Likeness.print(scene(1).map { it / 2 + 30 }.toIntArray()))
        assertTrue(Likeness.distance(Likeness.print(scene(1)), Likeness.print(scene(1, 12))) < 10)
        assertTrue(Likeness.plain(IntArray(72) { 1000 + it }))
        val (a, b) = 0b1111L to 0b1110L
        val groups = Likeness.groups(listOf(item(1, 2_000_000) to a, item(2, 1_900_000) to b, item(3, 1_000_000) to b.inv(), item(4, 0) to a))
        // 1 and 4 are the same, 2 was taken at the time of 1.
        assertEquals(listOf(setOf(1L, 2L, 4L)), groups.map { group -> group.map { it.id }.toSet() })
        assertTrue(Likeness.groups(listOf(item(1, 9_000_000) to a, item(2, 0) to b)).isEmpty())
    }

    @Test fun theBestOneStays() {
        assertEquals(2L, Likeness.best(listOf(item(1, width = 20), item(2, width = 20, size = 200), item(3, width = 10, size = 900))).id)
        assertEquals(3L, Likeness.best(listOf(item(1, width = 20), item(3, loved = true))).id)
    }

    @Test fun nothingChangesNothing() {
        assertArrayEquals(IntArray(256) { it }, Tone().curve())
        val grey = intArrayOf(0xFF808080.toInt(), 0x7F102030)
        assertArrayEquals(grey, grey.copyOf().also { Tone().apply(it) })
        // A value that is nearly nothing changes nearly nothing.
        val near = grey.copyOf().also { Tone(light = 0.001f).apply(it) }
        for (i in grey.indices) for (k in 0..16 step 8) assertTrue(abs((near[i] shr k and 255) - (grey[i] shr k and 255)) <= 1)
    }

    @Test fun everyKnobGoesItsWay() {
        fun y(tone: Tone, old: Int) = tone.curve()[old]
        assertTrue(y(Tone(light = 0.5f), 100) > 120)
        assertTrue(y(Tone(light = -0.5f), 100) < 80)
        assertTrue(y(Tone(shadows = 1f), 30) > 45)
        assertEquals(230, y(Tone(shadows = 1f), 230))
        assertTrue(y(Tone(highlights = -1f), 230) < 215)
        assertTrue(y(Tone(contrast = 1f), 60) < 50 && y(Tone(contrast = 1f), 200) > 210)
        // A brighter point never gets darker than its neighbour.
        for (tone in listOf(Tone(1f, 1f, 1f, 1f), Tone(-1f, -1f, -1f, -1f), Tone(0f, 1f, 1f, -1f))) tone.curve().toList().zipWithNext { a, b -> assertTrue("$tone: $a $b", b >= a - 2) }
        val one = intArrayOf(0xFF8C7864.toInt())
        Tone(colour = -1f).apply(one)
        assertTrue(abs((one[0] shr 16 and 255) - (one[0] and 255)) <= 1)
        val warm = intArrayOf(0xFF808080.toInt()).also { Tone(warmth = 1f).apply(it) }[0]
        assertTrue((warm shr 16 and 255) > (warm and 255) + 20)
    }

    @Test fun byItself() {
        val dark = IntArray(1000) { val v = 10 + it % 60; 0xFF shl 24 or (v shl 16) or (v shl 8) or v }
        val tone = Tone.auto(dark)
        assertTrue(tone.light > 0.1f && tone.contrast > 0.1f)
        val good = IntArray(1000) { val v = it * 255 / 1000; 0xFF shl 24 or (v shl 16) or (v shl 8) or v }
        assertTrue(abs(Tone.auto(good).light) < 0.1f)
    }

    @Test fun fourTurnsAreNone() {
        val cut = Cut(left = 0.1f, top = 0.2f, right = 0.5f, bottom = 0.9f)
        val back = cut.turned().turned().turned().turned()
        assertEquals(cut.left, back.left, 1e-5f)
        assertEquals(cut.bottom, back.bottom, 1e-5f)
        assertEquals(0, back.turns)
        assertEquals(30 to 40, cut.turned().sides(40, 30))
        assertEquals(cut.left, cut.mirrored().mirrored().left, 1e-5f)
    }

    @Test fun noEmptyCorners() {
        for (angle in listOf(-45f, -10f, 3f, 30f, 45f)) for (frame in listOf(Cut(), Cut(left = 0.5f, top = 0.1f, right = 0.95f, bottom = 0.3f))) {
            val (w, h) = 400f to 300f
            val cut = frame.copy(angle = angle)
            val scale = cut.scale(w, h)
            val (x, y) = (cut.left + cut.right) / 2 * w to (cut.top + cut.bottom) / 2 * h
            val turn = Math.toRadians(-angle.toDouble())
            for (cx in listOf(cut.left * w, cut.right * w)) for (cy in listOf(cut.top * h, cut.bottom * h)) {
                // Back from the result to the picture: every corner must lie inside.
                val (dx, dy) = (cx - x) / scale to (cy - y) / scale
                val px = x + dx * cos(turn) - dy * sin(turn)
                val py = y + dx * sin(turn) + dy * cos(turn)
                assertTrue("$angle $px $py", px > -0.01 && px < w + 0.01 && py > -0.01 && py < h + 0.01)
            }
        }
        assertEquals(1f, Cut().scale(400f, 300f), 1e-5f)
    }

    @Test fun shapes() {
        val cut = Cut().shaped(1f, 400f, 300f)
        assertEquals(300f, (cut.right - cut.left) * 400, 0.01f)
        assertEquals(300f, (cut.bottom - cut.top) * 300, 0.01f)
        assertEquals(Cut(), Cut().shaped(null, 400f, 300f))
    }

    @Test fun theNotesOfTheCameraAreTakenOut() {
        fun part(kind: Int, text: String) = byteArrayOf(-1, kind.toByte(), 0, (text.length + 2).toByte()) + text.toByteArray()
        val picture = byteArrayOf(-1, 0xDA.toByte(), 1, 2, 3, -1, 0xE1.toByte(), 9, -1, 0xD9.toByte())
        val file = byteArrayOf(-1, 0xD8.toByte()) + part(0xE0, "JFIF") + part(0xE1, "Exif place") + part(0xE2, "colours") + part(0xFE, "words") + part(0xDB, "table") + picture
        val bare = Bare.strip(file)
        assertArrayEquals(byteArrayOf(-1, 0xD8.toByte()) + part(0xE0, "JFIF") + part(0xE2, "colours") + part(0xDB, "table") + picture, bare)
        assertFalse(String(bare, Charsets.ISO_8859_1).contains("place"))
    }

    @Test fun oldScreenshots() {
        val now = 100L * 24 * 3600 * 1000
        val items = listOf(item(1, now, folder = "Pictures/Screenshots/"), item(2, 0, folder = "Pictures/Screenshots/"), item(3, 0, loved = true, folder = "DCIM/Screenshots/"), item(4, 0))
        assertEquals(listOf(2L), PileActivity.oldScreens(items, now).map { it.id })
    }
}
