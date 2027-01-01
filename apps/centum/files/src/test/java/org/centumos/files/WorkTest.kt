package org.centumos.files

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WorkTest {
    @get:Rule val place = TemporaryFolder()
    private lateinit var from: File
    private lateinit var to: File

    @Before fun fill() {
        from = place.newFolder("from")
        to = place.newFolder("to")
        File(from, "a.txt").writeText("first")
        File(from, "deep/er").mkdirs()
        File(from, "deep/er/b.bin").writeBytes(ByteArray(300_000) { it.toByte() })
        File(from, "deep/empty").mkdir()
    }

    private fun tree(file: File): Map<String, String> = file.walkTopDown().filter { it != file }.associate { it.relativeTo(file).invariantSeparatorsPath to if (it.isDirectory) "folder" else Work.hash(it) }

    @Test fun nothingIsOverwritten() {
        File(to, "a.txt").writeText("other")
        val new = Work.copy(listOf(File(from, "a.txt")), to)
        assertEquals("a (2).txt", new[0].name)
        assertEquals("other", File(to, "a.txt").readText())
        File(to, "x.tar.gz").createNewFile()
        assertEquals("x (2).tar.gz", Work.free(to, "x.tar.gz").name)
        File(to, "Version 1.5").mkdir()
        assertEquals("Version 1.5 (2)", Work.free(to, "Version 1.5").name)
        assertEquals(".hidden", Work.free(to, ".hidden").name)
    }

    @Test fun foldersAreCopiedWhole() {
        File(from, "a.txt").setLastModified(1_600_000_000_000)
        var last = 0L
        var all = 0L
        Work.copy(listOf(from), to, Progress { done, whole, _ -> assertTrue(done >= last); last = done; all = whole })
        assertEquals(tree(from), tree(File(to, "from")))
        assertEquals(1_600_000_000_000, File(to, "from/a.txt").lastModified())
        assertEquals(300_005L, last)
        assertEquals(last, all)
    }

    @Test fun aFolderDoesNotGoIntoItself() {
        assertThrows(IOException::class.java) { Work.copy(listOf(from), File(from, "deep")) }
        assertThrows(IOException::class.java) { Work.move(listOf(from), from) }
        assertTrue(File(from, "a.txt").exists())
    }

    @Test fun aStoppedCopyLeavesNoHalfFile() {
        assertThrows(Stopped::class.java) { Work.copy(listOf(File(from, "deep/er/b.bin")), to, Progress { done, _, _ -> if (done > 100_000) throw Stopped() }) }
        assertEquals(emptyList<String>(), to.list()!!.toList())
        assertEquals(300_000L, File(from, "deep/er/b.bin").length())
    }

    @Test fun moves() {
        val before = tree(from)
        Work.move(listOf(File(from, "a.txt"), File(from, "deep")), to)
        assertEquals(before, tree(to))
        assertEquals(0, from.list()!!.size)
        // To the place where it lies already: nothing happens.
        Work.move(listOf(File(to, "a.txt")), to)
        assertEquals(before, tree(to))
    }

    @Test fun names() {
        assertEquals("b.txt", Work.rename(File(from, "a.txt"), " b.txt ").name)
        assertThrows(IOException::class.java) { Work.rename(File(from, "b.txt"), "deep") }
        assertThrows(IOException::class.java) { Work.rename(File(from, "b.txt"), "///") }
        assertEquals("ab", Work.clean("a/b:?"))
        val files = listOf("2.jpg", "1.jpg", "Trip 01.jpg").map { File(to, it).apply { writeText(it) } }
        val new = Work.number(files, "Trip")
        assertEquals(listOf("Trip 01.jpg", "Trip 02.jpg", "Trip 03.jpg"), new.map { it.name })
        assertEquals(listOf("2.jpg", "1.jpg", "Trip 01.jpg"), new.map { it.readText() })
    }

    @Test fun packsAndUnpacks() {
        val zip = Work.pack(listOf(File(from, "a.txt"), File(from, "deep")), File(to, "all.zip"))
        assertEquals(setOf("a.txt", "deep/", "deep/er/", "deep/er/b.bin", "deep/empty/"), Work.list(zip).map { it.path }.toSet())
        val out = place.newFolder("out")
        Work.unpack(zip, out)
        assertEquals(tree(from), tree(out))
        val one = place.newFolder("one")
        Work.unpack(zip, one) { it == "deep/er/b.bin" }
        assertEquals(setOf("deep", "deep/er", "deep/er/b.bin"), tree(one).keys)
    }

    @Test fun anArchiveCannotWriteOutside() {
        for (bad in listOf("../evil.txt", "a/../../evil.txt", "..\\evil.txt")) {
            val zip = File(to, "bad.zip")
            ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry(bad)); it.write(1); it.closeEntry() }
            assertThrows(bad, IOException::class.java) { Work.unpack(zip, place.newFolder()) }
            assertFalse(File(place.root, "evil.txt").exists())
        }
    }

    private fun tar(vararg files: Pair<String, ByteArray>): ByteArray = files.fold(ByteArray(0)) { all, (name, body) ->
        val head = ByteArray(512)
        fun put(at: Int, text: String) = text.toByteArray().copyInto(head, at)
        put(0, name); put(100, "0000644"); put(124, "%011o".format(body.size)); put(136, "%011o".format(1_600_000_000)); put(257, "ustar"); put(263, "00")
        head[156] = (if (name.endsWith("/")) '5' else '0').code.toByte()
        head.fill(32, 148, 156)
        put(148, "%06o".format(head.sumOf { it.toInt() and 255 }))
        all + head + body + ByteArray((512 - body.size % 512) % 512)
    } + ByteArray(1024)

    @Test fun unpacksTar() {
        val bytes = tar("folder/" to ByteArray(0), "folder/x.txt" to "hello".toByteArray(), "y.bin" to ByteArray(1024) { 7 })
        for (packed in listOf(false, true)) {
            val file = File(to, if (packed) "t.tar.gz" else "t.tar")
            if (packed) GZIPOutputStream(file.outputStream()).use { it.write(bytes) } else file.writeBytes(bytes)
            assertEquals(listOf("folder/", "folder/x.txt", "y.bin"), Work.list(file).map { it.path })
            val out = place.newFolder()
            Work.unpack(file, out)
            assertEquals("hello", File(out, "folder/x.txt").readText())
            assertArrayEquals(ByteArray(1024) { 7 }, File(out, "y.bin").readBytes())
        }
        File(to, "no.tar").writeText("x".repeat(2000))
        assertThrows(IOException::class.java) { Work.list(File(to, "no.tar")) }
    }

    @Test fun theBinGivesBack() {
        val bin = Bin(place.root)
        val before = tree(from)
        bin.put(File(from, "deep"), now = 1000)
        bin.put(File(from, "a.txt"), now = 2000)
        assertEquals(listOf("a.txt", "deep"), bin.things().map { it.file.name })
        // Something else took the name meanwhile.
        File(from, "a.txt").writeText("new")
        assertEquals("a (2).txt", bin.back(bin.things()[0]).name)
        bin.back(bin.things()[0])
        assertEquals(before["deep/er/b.bin"], tree(from)["deep/er/b.bin"])
        assertEquals(0, bin.things().size)
        bin.put(File(from, "a.txt"), now = 0)
        bin.eraseOld(now = 29L * 24 * 3600_000)
        assertEquals(1, bin.things().size)
        bin.eraseOld(now = 31L * 24 * 3600_000)
        assertEquals(0, bin.things().size)
    }

    @Test fun order() {
        assertEquals(listOf("1.txt", "2.txt", "10.txt", "a.txt", "B.txt"), listOf("10.txt", "B.txt", "2.txt", "a.txt", "1.txt").sortedWith(Sort::names))
        assertEquals(listOf("deep", "a.txt"), Sort.NAME.order(from.listFiles()!!.toList(), true).map { it.name })
        File(from, "z.txt").writeText("longer than a")
        assertEquals(listOf("deep", "z.txt", "a.txt"), Sort.SIZE.order(from.listFiles()!!.toList(), false).map { it.name })
    }

    @Test fun finds() {
        File(from, ".secret b").createNewFile()
        val found = ArrayList<String>()
        Work.search(from, "b", false, { false }) { found += it.name }
        assertEquals(listOf("b.bin"), found)
        Work.search(from, "b SECRET", true, { false }) { found += it.name }
        assertEquals(listOf("b.bin", ".secret b"), found)
        assertEquals(300_005L, Space.of(from).size)
    }

    @Test fun letters() {
        assertEquals(Charsets.UTF_8, Letters.of("Привет, мир".toByteArray()))
        assertEquals("windows-1251", Letters.of("Привет, мир. Это старый файл.".toByteArray(charset("windows-1251"))).name())
        assertEquals("IBM866", Letters.of("Привет, мир. Это старый файл.".toByteArray(charset("IBM866"))).name())
        assertEquals(Charsets.UTF_8, Letters.of("plain".toByteArray()))
        assertEquals(Charsets.UTF_16LE, Letters.of(byteArrayOf(-1, -2, 65, 0)))
        // A letter that is cut in two at the end of the part is no reason to doubt.
        assertEquals(Charsets.UTF_8, Letters.of("Привет".toByteArray().dropLast(1).toByteArray()))
    }
}
