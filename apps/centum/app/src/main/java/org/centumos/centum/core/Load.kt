package org.centumos.centum.core

/** One process or app and how much it uses. [amount] is percent of one core, kilobytes or bytes, see [Load]. */
class User(val name: String, val amount: Long)

/** Who uses the processor and memory now, and who wrote to the storage since the phone started. */
class Load(val processor: List<User>, val memory: List<User>, val writers: List<Pair<Int, Long>>) {
    companion object {
        /** Takes about three seconds: the processor load needs two measurements. */
        fun read(): Load {
            val top = RootShell.run(listOf("top -b -n 2 -d 3 -o %CPU,RSS,NAME"))
            val io = RootShell.run(listOf("cat /proc/uid_io/stats"))
            return parse(top.text, if (io.ok) io.text else "")
        }

        fun parse(top: String, io: String): Load {
            // The first measurement covers the time since start, only the last one is about now.
            val rows = top.substringAfterLast("Tasks:").lines().mapNotNull { line ->
                val cells = line.trim().split(Regex("\\s+"), 3)
                val cpu = cells.getOrNull(0)?.toFloatOrNull()
                val memory = cells.getOrNull(1)?.let(::kilobytes)
                if (cells.size == 3 && cpu != null && memory != null) Triple(cells[2], cpu, memory) else null
            }
            // uid, then foreground and background halves of: rchar wchar read_bytes write_bytes, then fsync counts.
            val writers = io.lines().mapNotNull { line ->
                val cells = line.trim().split(' ').mapNotNull { it.toLongOrNull() }
                if (cells.size >= 9) cells[0].toInt() to cells[4] + cells[8] else null
            }
            return Load(
                processor = rows.sortedByDescending { it.second }.map { User(it.first, it.second.toLong()) }.filter { it.amount > 0 },
                memory = rows.sortedByDescending { it.third }.map { User(it.first, it.third) },
                writers = writers.filter { it.second > 0 }.sortedByDescending { it.second },
            )
        }

        private fun kilobytes(text: String): Long? {
            val factor = when (text.last()) {
                'K' -> 1.0
                'M' -> 1024.0
                'G' -> 1024.0 * 1024
                else -> return text.toLongOrNull()
            }
            return text.dropLast(1).toDoubleOrNull()?.let { (it * factor).toLong() }
        }
    }
}
