package org.centumos.files

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.FileTime
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** The person pressed "Stop". */
class Stopped : IOException("Stopped")

/** What is done so far. [tell] may throw [Stopped]. */
class Progress(private val tell: (done: Long, all: Long, name: String) -> Unit = { _, _, _ -> }) {
    var all = 0L
    var done = 0L
    fun step(bytes: Long, name: String) {
        done += bytes
        tell(done, all, name)
    }
}

/** Copies, moves, packs and deletes. Nothing is ever overwritten: a second file with the same name gets a number. */
object Work {
    fun free(folder: File, name: String): File {
        var file = File(folder, name)
        // "photo.tar.gz" becomes "photo (2).tar.gz".
        val end = Regex("""(\.tar)?\.[^.\s]{1,8}$""").find(name)?.value?.takeIf { it.length < name.length && !File(folder, name).isDirectory }.orEmpty()
        val start = name.removeSuffix(end)
        var number = 2
        while (Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) file = File(folder, "$start (${number++})$end")
        return file
    }

    fun size(file: File): Long = if (file.isDirectory) file.listFiles().orEmpty().sumOf(::size) else file.length()
    fun count(file: File): Int = if (file.isDirectory) file.listFiles().orEmpty().sumOf(::count) else 1

    private fun inside(file: File, folder: File) = folder.canonicalFile.toPath().startsWith(file.canonicalFile.toPath())

    private fun room(files: List<File>, folder: File): Long {
        val all = files.sumOf(::size)
        if (all > folder.usableSpace) throw IOException("Not enough room")
        return all
    }

    fun copy(files: List<File>, folder: File, progress: Progress = Progress()): List<File> {
        for (file in files) if (file.isDirectory && inside(file, folder)) throw IOException("A folder does not fit into itself")
        progress.all += room(files, folder)
        return files.map { copy(it, free(folder, it.name), progress) }
    }

    private fun copy(file: File, to: File, progress: Progress): File {
        if (file.isDirectory) {
            if (!to.mkdir()) throw IOException("The folder ${to.name} cannot be made")
            file.listFiles().orEmpty().forEach { copy(it, File(to, it.name), progress) }
            to.setLastModified(file.lastModified())
            return to
        }
        // A copy that was broken off is not left behind as if it were whole.
        try {
            file.inputStream().use { input -> to.outputStream().use { output -> pump(input, file.name, progress) { bytes, n -> output.write(bytes, 0, n) } } }
            if (to.length() != file.length()) throw IOException("${file.name} changed while it was copied")
        } catch (e: Exception) {
            to.delete()
            throw e
        }
        to.setLastModified(file.lastModified())
        return to
    }

    private fun pump(input: InputStream, name: String, progress: Progress, write: (ByteArray, Int) -> Unit): Long {
        val bytes = ByteArray(1 shl 17)
        var sum = 0L
        while (true) {
            val n = input.read(bytes)
            if (n < 0) return sum
            write(bytes, n)
            sum += n
            progress.step(n.toLong(), name)
        }
    }

    /** On the same memory only the names change, which takes no time. Otherwise the old files go after all copies are complete. */
    fun move(files: List<File>, folder: File, progress: Progress = Progress()): List<File> {
        for (file in files) if (file.isDirectory && inside(file, folder)) throw IOException("A folder does not fit into itself")
        val left = ArrayList<File>()
        val out = ArrayList<File>()
        for (file in files) {
            if (file.parentFile?.canonicalFile == folder.canonicalFile) continue
            val to = free(folder, file.name)
            if (file.renameTo(to)) out += to else left += file
        }
        if (left.isNotEmpty()) {
            out += copy(left, folder, progress)
            left.forEach(::delete)
        }
        return out
    }

    fun delete(file: File) {
        // A link goes, what it points to stays.
        if (file.isDirectory && !Files.isSymbolicLink(file.toPath())) file.listFiles().orEmpty().forEach(::delete)
        if (!file.delete() && Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) throw IOException("${file.name} cannot be deleted")
    }

    fun rename(file: File, name: String): File {
        val good = clean(name)
        if (good.isEmpty()) throw IOException("A file needs a name")
        val to = File(file.parentFile, good)
        if (to == file) return file
        // The same name in other letters is the same file for the memory of a phone.
        if (to.exists() && !to.name.equals(file.name, true)) throw IOException("There is a $good already")
        if (!file.renameTo(to)) throw IOException("${file.name} cannot be renamed")
        return to
    }

    /** Memory cards do not take these signs. */
    fun clean(name: String) = name.replace(Regex("""[\\/:*?"<>|\u0000-\u001F]"""), "").trim().take(200)

    /** "Trip 01.jpg", "Trip 02.jpg" and so on, in the order of the list. */
    fun number(files: List<File>, name: String): List<File> {
        val digits = files.size.toString().length.coerceAtLeast(2)
        // In two steps, because a new name may be the old name of the next file.
        val mark = ".centum-" + System.nanoTime() + "-"
        val between = files.mapIndexed { i, file -> File(file.parentFile, mark + i).also { if (!file.renameTo(it)) throw IOException("${file.name} cannot be renamed") } }
        return between.mapIndexed { i, file ->
            val end = files[i].extension.let { if (it.isEmpty() || files[i].isDirectory) "" else ".$it" }
            free(file.parentFile!!, clean(name) + " " + (i + 1).toString().padStart(digits, '0') + end).also { if (!file.renameTo(it)) throw IOException("${files[i].name} cannot be renamed") }
        }
    }

    // Archives

    fun pack(files: List<File>, to: File, progress: Progress = Progress()): File {
        progress.all += files.sumOf(::size)
        try {
            ZipOutputStream(to.outputStream().buffered(1 shl 16)).use { zip ->
                fun add(file: File, path: String) {
                    val entry = ZipEntry(if (file.isDirectory) "$path/" else path).apply { lastModifiedTime = FileTime.fromMillis(file.lastModified()) }
                    zip.putNextEntry(entry)
                    if (!file.isDirectory) file.inputStream().use { input -> pump(input, file.name, progress) { bytes, n -> zip.write(bytes, 0, n) } }
                    zip.closeEntry()
                    if (file.isDirectory) file.listFiles().orEmpty().sortedBy { it.name }.forEach { add(it, path + "/" + it.name) }
                }
                files.forEach { add(it, it.name) }
            }
        } catch (e: Exception) {
            to.delete()
            throw e
        }
        return to
    }

    data class Entry(val path: String, val folder: Boolean, val size: Long, val time: Long) {
        val name get() = path.trimEnd('/').substringAfterLast('/')
    }

    /** Old archives of Windows have names in the letters of DOS. */
    fun zip(file: File): ZipFile = try {
        ZipFile(file)
    } catch (e: ZipException) {
        throw e
    } catch (_: IllegalArgumentException) {
        ZipFile(file, java.nio.charset.Charset.forName("IBM866"))
    }

    fun list(file: File): List<Entry> = when {
        isZip(file) -> zip(file).use { zip -> zip.entries().asSequence().map { Entry(it.name.replace('\\', '/'), it.isDirectory, it.size.coerceAtLeast(0), it.time) }.toList() }
        else -> ArrayList<Entry>().also { out -> tar(file) { entry, _ -> out += entry } }
    }

    fun isZip(file: File) = file.inputStream().use { it.readNBytes(4) }.let { it.size == 4 && it[0] == 'P'.code.toByte() && it[1] == 'K'.code.toByte() }
    fun isArchive(name: String) = Regex("""\.(zip|apk|apks|xapk|jar|epub|cbz|docx|xlsx|pptx|odt|tar|tgz|tar\.gz)$""", RegexOption.IGNORE_CASE).containsMatchIn(name)

    /**
     * Unpacks into [folder], everything or only what [wanted] accepts. A name that leads out of the folder is refused,
     * and so is an archive that grows larger than the free room.
     */
    fun unpack(file: File, folder: File, progress: Progress = Progress(), wanted: (String) -> Boolean = { true }): List<File> {
        val out = ArrayList<File>()
        val root = folder.canonicalFile
        var room = folder.usableSpace - 50_000_000
        fun put(entry: Entry, input: () -> InputStream) {
            if (!wanted(entry.path)) return
            val to = File(root, entry.path).canonicalFile
            if (!to.path.startsWith(root.path + File.separator)) throw IOException("This archive wants to write outside of its folder: ${entry.path}")
            if (entry.folder) { to.mkdirs(); return }
            to.parentFile!!.mkdirs()
            try {
                input().let { stream ->
                    to.outputStream().use { output ->
                        pump(stream, entry.name, progress) { bytes, n ->
                            room -= n
                            if (room < 0) throw IOException("Not enough room")
                            output.write(bytes, 0, n)
                        }
                    }
                }
            } catch (e: Exception) {
                to.delete()
                throw e
            }
            if (entry.time > 0) to.setLastModified(entry.time)
            out += to
        }
        if (isZip(file)) zip(file).use { zip ->
            val entries = zip.entries().toList()
            progress.all += entries.filter { wanted(it.name.replace('\\', '/')) }.sumOf { it.size.coerceAtLeast(0) }
            for (one in entries) put(Entry(one.name.replace('\\', '/'), one.isDirectory, one.size, one.time)) { zip.getInputStream(one) }
        } else {
            progress.all += file.length()
            tar(file) { entry, input -> put(entry) { input } }
        }
        return out
    }

    private fun tar(file: File, each: (Entry, InputStream) -> Unit) {
        val raw = file.inputStream().buffered(1 shl 16)
        raw.use {
            raw.mark(4)
            val packed = raw.read() == 0x1F && raw.read() == 0x8B
            raw.reset()
            val input = if (packed) GZIPInputStream(raw, 1 shl 16) else raw
            var long: String? = null
            while (true) {
                val head = input.readNBytes(512)
                if (head.size < 512 || head.all { it == 0.toByte() }) break
                fun word(at: Int, size: Int) = String(head, at, size, Charsets.UTF_8).substringBefore('\u0000')
                if (!word(257, 5).startsWith("ustar") && head.withIndex().sumOf { (i, b) -> if (i in 148..155) 32 else b.toInt() and 255 } != word(148, 8).trim().toIntOrNull(8)) throw IOException("This is not an archive")
                val size = word(124, 12).trim().toLongOrNull(8) ?: throw IOException("This is not an archive")
                val kind = head[156].toInt().toChar()
                val rest = object : InputStream() {
                    var left = size
                    override fun read() = ByteArray(1).let { if (read(it, 0, 1) < 1) -1 else it[0].toInt() and 255 }
                    override fun read(bytes: ByteArray, from: Int, most: Int): Int {
                        if (left <= 0) return -1
                        val n = input.read(bytes, from, minOf(most.toLong(), left).toInt())
                        if (n < 0) throw IOException("The archive ends too early")
                        left -= n
                        return n
                    }
                }
                when (kind) {
                    'L' -> long = String(rest.readAllBytes(), Charsets.UTF_8).trimEnd('\u0000')
                    'x' -> Regex("""\d+ path=(.*)\n""").find(String(rest.readAllBytes(), Charsets.UTF_8))?.let { long = it.groupValues[1] }
                    '0', '\u0000', '5' -> {
                        val front = if (word(257, 5) == "ustar") word(345, 155) else ""
                        val path = long ?: if (front.isEmpty()) word(0, 100) else front + "/" + word(0, 100)
                        long = null
                        each(Entry(path.removePrefix("./"), kind == '5' || path.endsWith('/'), if (kind == '5') 0 else size, (word(136, 12).trim().toLongOrNull(8) ?: 0) * 1000), rest)
                    }
                    // Links and devices have no meaning on a phone.
                    else -> long = null
                }
                input.skipNBytes(rest.left + (512 - size % 512) % 512)
            }
        }
    }

    // Looking

    /** Everything below [folder] whose name has all [words]. [found] gets the results as they come. */
    fun search(folder: File, words: String, hidden: Boolean, stop: () -> Boolean, found: (File) -> Unit) {
        val all = words.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (all.isEmpty()) return
        fun look(here: File) {
            for (file in here.listFiles().orEmpty()) {
                if (stop()) return
                if (!hidden && file.name.startsWith(".")) continue
                if (all.all { file.name.contains(it, true) }) found(file)
                if (file.isDirectory) look(file)
            }
        }
        look(folder)
    }

    fun hash(file: File, stop: () -> Boolean = { false }): String {
        val sum = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> pump(input, file.name, Progress { _, _, _ -> if (stop()) throw Stopped() }) { bytes, n -> sum.update(bytes, 0, n) } }
        return sum.digest().joinToString("") { "%02x".format(it) }
    }
}

enum class Sort { NAME, DATE, SIZE, KIND;

    fun order(files: List<File>, backwards: Boolean): List<File> {
        // Every size and date is asked for once, because the answer comes from the slow memory.
        val known = files.map { Triple(it, it.isDirectory, when (this) { DATE -> it.lastModified(); SIZE -> if (it.isDirectory) 0 else it.length(); else -> 0 }) }
        val byName = Comparator<Triple<File, Boolean, Long>> { a, b -> names(a.first.name, b.first.name) }
        val order = when (this) {
            NAME -> if (backwards) byName.reversed() else byName
            DATE, SIZE -> (if (backwards) compareBy<Triple<File, Boolean, Long>> { it.third } else compareByDescending { it.third }).then(byName)
            KIND -> (if (backwards) compareByDescending<Triple<File, Boolean, Long>> { it.first.extension.lowercase() } else compareBy { it.first.extension.lowercase() }).then(byName)
        }
        return known.sortedWith(compareByDescending<Triple<File, Boolean, Long>> { it.second }.then(order)).map { it.first }
    }

    companion object {
        /** "2.txt" stands before "10.txt". */
        fun names(a: String, b: String): Int {
            var (i, k) = 0 to 0
            while (i < a.length && k < b.length) {
                if (a[i].isDigit() && b[k].isDigit()) {
                    val x = a.substring(i).takeWhile(Char::isDigit)
                    val y = b.substring(k).takeWhile(Char::isDigit)
                    val (p, q) = x.trimStart('0') to y.trimStart('0')
                    val order = if (p.length != q.length) p.length - q.length else p.compareTo(q)
                    if (order != 0) return order
                    i += x.length
                    k += y.length
                } else {
                    val order = a[i].lowercaseChar().compareTo(b[k].lowercaseChar())
                    if (order != 0) return order
                    i++
                    k++
                }
            }
            return (a.length - i) - (b.length - k)
        }
    }
}

/** Deleted things wait here for thirty days, on the memory where they lay. So nothing has to be copied. */
class Bin(volume: File) {
    private val folder = File(volume, ".CentumBin")

    data class Thing(val place: File, val file: File, val from: File, val time: Long)

    fun put(file: File, now: Long = System.currentTimeMillis()): Thing {
        if (!folder.isDirectory && !folder.mkdirs()) throw IOException("There is no room for a bin")
        // Pictures in the bin must not show up in a gallery.
        File(folder, ".nomedia").createNewFile()
        val place = Work.free(folder, now.toString())
        if (!place.mkdir()) throw IOException("There is no room for a bin")
        File(place, "from").writeText(file.path)
        val to = File(place, "thing").also { it.mkdir() }.let { File(it, file.name) }
        if (!file.renameTo(to)) {
            Work.delete(place)
            throw IOException("${file.name} cannot be deleted")
        }
        return Thing(place, to, file, now)
    }

    fun things(): List<Thing> = folder.listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { place ->
        val file = File(place, "thing").listFiles()?.firstOrNull() ?: return@mapNotNull null
        val from = runCatching { File(File(place, "from").readText()) }.getOrDefault(File(folder.parentFile, file.name))
        Thing(place, file, from, place.name.substringBefore(' ').toLongOrNull() ?: 0)
    }.sortedByDescending { it.time }

    fun back(thing: Thing): File {
        val home = thing.from.parentFile!!
        if (!home.isDirectory && !home.mkdirs()) throw IOException("The folder ${home.name} cannot be made")
        val to = Work.free(home, thing.from.name)
        if (!thing.file.renameTo(to)) throw IOException("${thing.file.name} cannot be put back")
        Work.delete(thing.place)
        return to
    }

    fun erase(thing: Thing) = Work.delete(thing.place)

    fun eraseOld(now: Long = System.currentTimeMillis()) = things().filter { now - it.time > DAYS * 24 * 3600_000L }.forEach { runCatching { erase(it) } }

    companion object { const val DAYS = 30 }
}

/** What takes the room: folders with their sizes, the largest first. */
class Space(val file: File, val size: Long, val parts: List<Space>) {
    companion object {
        fun of(file: File, stop: () -> Boolean = { false }, deep: Int = 0): Space {
            if (!file.isDirectory) return Space(file, file.length(), emptyList())
            if (stop()) throw Stopped()
            val parts = file.listFiles().orEmpty().map { of(it, stop, deep + 1) }.sortedByDescending { it.size }
            // Ten thousand tiny files are not worth the memory.
            return Space(file, parts.sumOf { it.size }, parts.filter { it.size > 1_000_000 }.take(200))
        }
    }
}
