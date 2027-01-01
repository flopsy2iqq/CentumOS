package org.centumos.notes

/** A note is plain text. Its first line is the title, and a few signs at the start of a line make it a task or a point. */
object Marks {
    const val OPEN = '☐'
    const val DONE = '☑'
    const val DOT = '•'

    fun start(text: CharSequence, at: Int): Int {
        var i = at.coerceIn(0, text.length)
        while (i > 0 && text[i - 1] != '\n') i--
        return i
    }

    fun end(text: CharSequence, at: Int): Int {
        var i = at.coerceIn(0, text.length)
        while (i < text.length && text[i] != '\n') i++
        return i
    }

    /** The sign of a line, when it has one with a space after it. */
    fun sign(text: CharSequence, start: Int): Char? {
        if (start + 1 >= text.length || text[start + 1] != ' ') return null
        return text[start].takeIf { it == OPEN || it == DONE || it == DOT }
    }

    /** What to write instead of a part of the text. */
    data class Change(val from: Int, val to: Int, val with: String)

    /** The button for tasks or points: puts the sign at the lines of the selection, or takes it away when all have it. */
    fun press(text: CharSequence, from: Int, to: Int, sign: Char): Change {
        val (first, last) = start(text, from) to end(text, to)
        val lines = text.substring(first, last).split('\n')
        fun has(line: String) = sign(line, 0).let { it == sign || sign == OPEN && it == DONE }
        val all = lines.all { has(it) || it.isBlank() && lines.size > 1 }
        val new = lines.joinToString("\n") { line ->
            val bare = if (sign(line, 0) != null) line.drop(2) else line
            if (all) bare else if (line.isBlank() && lines.size > 1) line else "$sign $bare"
        }
        return Change(first, last, new)
    }

    /** A tap on the box of a task. */
    fun tick(text: CharSequence, start: Int): Change? = when (sign(text, start)) {
        OPEN -> Change(start, start + 1, DONE.toString())
        DONE -> Change(start, start + 1, OPEN.toString())
        else -> null
    }

    /** After a new line: a list goes on, and an empty item ends it. [at] is the place after the new line. */
    fun next(text: CharSequence, at: Int): Change? {
        val before = start(text, at - 1)
        val sign = sign(text, before) ?: return null
        if (at - 1 - before <= 2) return Change(before, at, "")
        return Change(at, at, (if (sign == DONE) OPEN else sign) + " ")
    }

    /** What fingers type faster than signs. [at] is the place after the space. */
    fun typed(text: CharSequence, at: Int): Change? {
        val start = start(text, at)
        return when (text.substring(start, at)) {
            "- ", "* " -> Change(start, at, "$DOT ")
            "[] ", "[ ] " -> Change(start, at, "$OPEN ")
            "[x] ", "[х] " -> Change(start, at, "$DONE ")
            else -> null
        }
    }

    /** Every list by itself: what is open comes first, and the order stays. */
    fun sorted(text: String): String {
        val out = ArrayList<String>()
        val list = ArrayList<String>()
        fun close() {
            out += list.sortedBy { sign(it, 0) == DONE }
            list.clear()
        }
        for (line in text.split('\n')) if (sign(line, 0).let { it == OPEN || it == DONE }) list += line else {
            close()
            out += line
        }
        close()
        return out.joinToString("\n")
    }

    fun cleared(text: String): String = text.split('\n').filter { sign(it, 0) != DONE }.joinToString("\n")

    private fun bare(line: String) = (if (sign(line, 0) != null) line.drop(2) else line).removePrefix("# ").removePrefix("## ").trim()

    fun title(text: String): String = text.lineSequence().map(::bare).firstOrNull { it.isNotEmpty() }.orEmpty().take(200)

    /** What follows the title, in one piece. Done tasks say nothing new and are left out. */
    fun preview(text: String): String =
        text.lineSequence().filter { it.isNotBlank() }.drop(1).filter { sign(it, 0) != DONE }.map(::bare).filter { it.isNotEmpty() }.take(6).joinToString("  ").take(300)

    /** How many tasks are done, and how many there are. */
    fun tasks(text: String): Pair<Int, Int> {
        val signs = text.lineSequence().map { sign(it, 0) }.toList()
        val done = signs.count { it == DONE }
        return done to done + signs.count { it == OPEN }
    }

    private val tag = Regex("""(?<![\p{L}\p{N}_#&/])#([\p{L}\p{N}_][\p{L}\p{N}_-]*)""")

    fun tags(text: String): List<String> = tag.findAll(text).map { it.groupValues[1].lowercase() }.filter { word -> word.any(Char::isLetter) }.distinct().toList()

    fun toMarkdown(text: String): String = text.lineSequence().mapIndexed { i, line ->
        when (sign(line, 0)) {
            OPEN -> "- [ ] " + line.drop(2)
            DONE -> "- [x] " + line.drop(2)
            DOT -> "- " + line.drop(2)
            else -> if (i == 0 && line.isNotBlank()) "# $line" else line
        }
    }.joinToString("\n")

    fun fromMarkdown(text: String): String = text.replace("\r\n", "\n").removePrefix("\uFEFF").lineSequence().mapIndexed { i, line ->
        val bare = line.trimStart()
        when {
            i == 0 && line.startsWith("# ") -> line.drop(2)
            bare.startsWith("- [ ] ") || bare.startsWith("* [ ] ") -> "$OPEN " + bare.drop(6)
            bare.startsWith("- [x] ", true) || bare.startsWith("* [x] ", true) -> "$DONE " + bare.drop(6)
            bare.startsWith("- ") || bare.startsWith("* ") -> "$DOT " + bare.drop(2)
            else -> line
        }
    }.joinToString("\n")

    /** All words of the question stand somewhere in the text. */
    fun matches(text: String, question: String): Boolean = question.split(' ').filter { it.isNotBlank() }.all { text.contains(it, ignoreCase = true) }
}
