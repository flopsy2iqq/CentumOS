package org.centumos.gallery

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import android.widget.TextView
import org.centumos.kit.Pictures
import org.centumos.kit.Ring
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.heading
import org.centumos.kit.line
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.concurrent.Executors

/** What takes room without a need: pictures that look the same, large films, old screenshots, and the bin. */
class PileActivity : Activity() {
    private val library by lazy { Library(this) }
    private val actions by lazy { Actions(this, library) }
    private val pictures = Pictures(24, 2)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val kind by lazy { intent.getStringExtra("kind") ?: LARGE }
    private lateinit var grid: Grid
    private lateinit var note: TextView
    private lateinit var ring: Ring
    private lateinit var first: TextView
    private var second: TextView? = null
    @Volatile private var closed = false

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column()
        root.addView(heading(getString(when (kind) { ALIKE -> R.string.alike; SCREENS -> R.string.screens; TRASH -> R.string.trash; else -> R.string.large })), wide())
        note = text("", 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(dp(24), 0, dp(24), dp(8)) }
        root.addView(note, wide())
        val middle = FrameLayout(this)
        grid = Grid(this, library, pictures, { item -> Shown.items = grid.everything(); if (kind != TRASH) startActivity(Intent(this, ViewActivity::class.java).putExtra("id", item.id)) }, ::bar)
        grid.always = true
        middle.addView(grid, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        ring = Ring(this).apply { visibility = View.GONE; isClickable = false; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        middle.addView(ring, FrameLayout.LayoutParams(dp(132), dp(132), Gravity.CENTER))
        root.addView(middle, wide(0).apply { weight = 1f })
        val buttons = line().apply { setPadding(dp(16), dp(10), dp(16), dp(12)) }
        first = button(if (kind == TRASH) R.string.erase else R.string.delete) {
            val chosen = grid.chosen.values.toList()
            if (kind == TRASH) actions.erase(chosen, ::load) else actions.trash(chosen, done = ::load)
        }
        if (kind == TRASH) second = button(R.string.restore) { actions.trash(grid.chosen.values.toList(), false, ::load) }.also { buttons.addView(it, share()) }
        buttons.addView(first, share(if (kind == TRASH) dp(10) else 0))
        root.addView(buttons, wide())
        show(root)
        load()
    }

    private fun load() {
        worker.execute {
            val items = runCatching { library.items(kind == TRASH) }.getOrDefault(emptyList())
            if (kind == ALIKE) {
                val groups = Likeness.groups(prints(items.filter { !it.film }))
                main.post { if (!closed) show(groups) }
            } else main.post {
                if (closed) return@post
                val pile = when (kind) { LARGE -> large(items); SCREENS -> oldScreens(items); else -> items }
                grid.build = { Days.plain(pile, it) }
                grid.fill()
                // The bin and old screenshots usually go as a whole.
                if (kind == SCREENS) grid.chooseAll() else bar()
                note.text = if (pile.isEmpty()) getString(R.string.nothing_here) else getString(if (kind == TRASH) R.string.trash_note else if (kind == SCREENS) R.string.screens_note else R.string.large_note)
            }
        }
    }

    private fun show(groups: List<List<Item>>) {
        ring.visibility = View.GONE
        val best = groups.map(Likeness::best)
        grid.build = { columns ->
            groups.flatMapIndexed { i, group ->
                // The one to keep stands first.
                val sorted = listOf(best[i]) + (group - best[i])
                listOf(Line.Title(getString(R.string.group, group.size), actions.size(group - best[i]), group - best[i])) + Days.plain(sorted, columns)
            }
        }
        grid.chosen.clear()
        groups.forEachIndexed { i, group -> group.forEach { if (it.id != best[i].id) grid.chosen[it.id] = it } }
        grid.fill()
        bar()
        note.text = getString(if (groups.isEmpty()) R.string.nothing_here else R.string.alike_hint)
    }

    private fun bar() {
        val chosen = grid.chosen.values
        first.text = if (chosen.isEmpty()) getString(if (kind == TRASH) R.string.erase else R.string.delete) else getString(if (kind == TRASH) R.string.erase_these else R.string.delete_these, chosen.size, actions.size(chosen))
        for (one in listOfNotNull(first, second)) { one.isEnabled = chosen.isNotEmpty(); one.alpha = if (one.isEnabled) 1f else 0.4f }
    }

    /** Looks at every picture once. The results stay, so the next time takes a moment only. */
    private fun prints(items: List<Item>): List<Pair<Item, Long>> {
        val file = File(cacheDir, "prints")
        val known = HashMap<Long, Pair<Long, Long>>()
        runCatching { DataInputStream(file.inputStream().buffered()).use { data -> repeat(data.readInt()) { known[data.readLong()] = data.readLong() to data.readLong() } } }
        val unknown = items.count { known[it.id]?.first != it.size }
        if (unknown > 0) main.post { ring.visibility = View.VISIBLE; note.text = getString(R.string.looking, unknown) }
        var done = 0
        val out = ArrayList<Pair<Item, Long>>()
        for (item in items) {
            if (closed) break
            val old = known[item.id]?.takeIf { it.first == item.size }?.second
            val print = old ?: runCatching { Likeness.grey(library.small(item, 96)).let { if (Likeness.plain(it)) PLAIN else Likeness.print(it) } }.getOrDefault(PLAIN)
            if (old == null) {
                known[item.id] = item.size to print
                if (++done % 8 == 0) { val part = done.toFloat() / unknown; main.post { ring.progress = part } }
            }
            if (print != PLAIN) out += item to print
        }
        runCatching { DataOutputStream(file.outputStream().buffered()).use { data -> data.writeInt(known.size); for ((id, value) in known) { data.writeLong(id); data.writeLong(value.first); data.writeLong(value.second) } } }
        return out
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) = actions.result(code, result)

    override fun onDestroy() {
        closed = true
        pictures.close()
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        const val ALIKE = "alike"
        const val LARGE = "large"
        const val SCREENS = "screens"
        const val TRASH = "trash"
        private const val PLAIN = 0L

        fun large(items: List<Item>) = items.filter { it.size > 20_000_000 }.sortedByDescending { it.size }
        fun oldScreens(items: List<Item>, now: Long = System.currentTimeMillis()) = items.filter { it.folder.contains("Screenshots", true) && !it.loved && now - it.date > 30L * 24 * 3600 * 1000 }
    }
}
