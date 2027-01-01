package org.centumos.notes

import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** All notes as Markdown files in a ZIP archive, which every other program can read, and back. */
class Archive(private val store: Store) {
    fun write(out: OutputStream): Int {
        val notes = store.all()
        val names = HashSet<String>()
        ZipOutputStream(out.buffered()).use { zip ->
            for (note in notes) {
                val name = name(note, names)
                zip.putNextEntry(ZipEntry("$name.md").apply { time = note.changed })
                zip.write((head(note) + Marks.toMarkdown(note.text) + links(note, name)).toByteArray())
                zip.closeEntry()
                for (file in note.files) {
                    val source = store.file(note, file)
                    if (!source.isFile) continue
                    zip.putNextEntry(ZipEntry("$name/$file"))
                    source.inputStream().use { it.copyTo(zip) }
                    zip.closeEntry()
                }
            }
        }
        return notes.size
    }

    /** Returns how many notes came in. Notes that are here already get a new copy only when the archive has a newer one. */
    fun read(input: InputStream): Int {
        val notes = LinkedHashMap<String, Note>()
        val files = ArrayList<Pair<String, ByteArray>>()
        var size = 0L
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                val bytes = zip.readNBytes(MOST_FILE + 1)
                size += bytes.size
                // A crafted archive could unpack to more than the phone holds.
                require(bytes.size <= MOST_FILE && size <= MOST) { "the archive is too large" }
                val path = entry.name.replace('\\', '/')
                if (path.endsWith(".md", true) || path.endsWith(".txt", true)) notes[path.substringBeforeLast('.')] = note(bytes.decodeToString(), entry.time)
                else files += path to bytes
            }
        }
        var count = 0
        for ((name, found) in notes) {
            val old = store.get(found.id)
            if (old != null && old.changed >= found.changed) continue
            val own = files.filter { it.first.substringBeforeLast('/', "") == name }
            val kept = own.map { (path, bytes) -> path.substringAfterLast('/').also { store.file(found, it).writeBytes(bytes) } }
            store.put(found.copy(files = found.files.filter { it in kept } + (kept - found.files.toSet())))
            count++
        }
        return count
    }

    companion object {
        private const val MOST_FILE = 64 * 1024 * 1024
        private const val MOST = 512L * 1024 * 1024

        private fun name(note: Note, taken: MutableSet<String>): String {
            val base = Marks.title(note.text).replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").trim().trim('.').take(60).ifEmpty { "Note" }
            var name = base
            var i = 2
            while (!taken.add(name.lowercase())) name = "$base ${i++}"
            return name
        }

        /** What Markdown cannot say, in the way that many programs for notes use. */
        fun head(note: Note) = buildString {
            append("---\nid: ${note.id}\ncreated: ${note.created}\nchanged: ${note.changed}\n")
            if (note.pinned) append("pinned: true\n")
            if (note.locked) append("locked: true\n")
            append("---\n")
        }

        private fun links(note: Note, name: String) = if (note.files.isEmpty()) "" else note.files.joinToString("") { file ->
            "\n$LINK[$file](<$name/$file>)"
        }

        private const val LINK = "!"

        fun note(markdown: String, time: Long): Note {
            val text = markdown.replace("\r\n", "\n").removePrefix("\uFEFF")
            val values = HashMap<String, String>()
            var body = text
            if (text.startsWith("---\n")) {
                val end = text.indexOf("\n---\n", 3)
                if (end > 0) {
                    text.substring(4, end).lines().forEach { line -> if (':' in line) values[line.substringBefore(':').trim()] = line.substringAfter(':').trim() }
                    body = text.substring(end + 5)
                }
            }
            val links = Regex("""\n!\[([^\]\n]+)]\(<[^>\n]*>\)""")
            val files = links.findAll(body).map { it.groupValues[1] }.toList()
            val when_ = time.takeIf { it > 0 } ?: System.currentTimeMillis()
            val id = values["id"]?.let { runCatching { java.util.UUID.fromString(it).toString() }.getOrNull() } ?: java.util.UUID.randomUUID().toString()
            return Note(
                id, Marks.fromMarkdown(links.replace(body, "")), values["pinned"] == "true", values["locked"] == "true",
                values["created"]?.toLongOrNull() ?: when_, values["changed"]?.toLongOrNull() ?: when_, files = files,
            )
        }
    }
}
