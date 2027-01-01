package org.centumos.centum.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.WorkerThread
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Find
import org.centumos.centum.core.Program
import org.centumos.centum.core.Programs
import org.centumos.centum.core.RootOutput
import org.centumos.kit.Chips
import org.centumos.kit.ButtonRole
import org.centumos.kit.Pictures
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.heading
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.searchField
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

/** All apps: what they take, when they were needed last, and what to do with several of them at once. */
class AppsActivity : Activity() {
    private enum class Sight(val title: Int) { ALL(R.string.f_all), HEAVY(R.string.f_heavy), FORGOTTEN(R.string.f_forgotten), FROZEN(R.string.f_frozen), HIDDEN(R.string.f_hidden) }

    private val pictures = Pictures(8)
    private val adapter = Rows()
    private var all: List<Program> = emptyList()
    private var sight = Sight.ALL
    private var words = ""
    private val chosen = LinkedHashSet<String>()
    private val chips by lazy { Chips(this) { sight = Sight.entries[it]; fill() } }
    private lateinit var sum: TextView
    private lateinit var tools: LinearLayout
    private lateinit var search: View

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column()
        root.addView(heading(getString(R.string.l_apps)), wide())
        sum = text("", 13f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(10)) }
        root.addView(sum, wide())
        root.addView(chips.view, wide())
        root.addView(ListView(this).apply {
            divider = null
            selector = getDrawable(android.R.color.transparent)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            clipToPadding = false
            adapter = this@AppsActivity.adapter
        }, wide(0).apply { weight = 1f })
        val foot = FrameLayout(this)
        search = searchField(R.string.search_apps) { words = it.trim(); fill() }
        foot.addView(search, FrameLayout.LayoutParams(-1, -2))
        tools = line().apply { visibility = View.GONE }
        tools.addView(button(R.string.freeze) { several(R.string.freeze_about) { Programs.freeze(it.name, true) } }, share())
        tools.addView(button(R.string.clear_cache) { several(null) { Programs.clearCache(it.name) } }, share(dp(8)))
        tools.addView(button(R.string.remove, ::removeSeveral), share(dp(8)))
        foot.addView(tools, FrameLayout.LayoutParams(-1, -2))
        root.addView(foot, wide().apply { setMargins(dp(16), dp(6), dp(16), dp(10)) })
        show(root)
        fill()
    }

    override fun onResume() {
        super.onResume()
        centum.background({ Programs.read(this) }) { first ->
            // The names come at once, the sizes a moment later.
            all = first.map { new -> all.find { it.name == new.name }?.let { new.copy(size = it.size, data = it.data, cache = it.cache) } ?: new }
            fill()
            centum.background({ measure(first) }) { all = it; fill() }
        }
    }

    @WorkerThread
    private fun measure(first: List<Program>): List<Program> {
        if (first.any { it.last > 0 } && Programs.measured(this, first.first()).size > 0) return first.map { Programs.measured(this, it) }
        Programs.grants(this)
        return Programs.read(this).map { Programs.measured(this, it) }
    }

    private fun fits(one: Program) = when (sight) {
        Sight.ALL, Sight.HEAVY -> one.visible
        // Nobody opened it for a month, and it can be given away.
        Sight.FORGOTTEN -> one.visible && !one.own && !one.frozen && one.last < System.currentTimeMillis() - 30 * DateUtils.DAY_IN_MILLIS
        Sight.FROZEN -> one.frozen
        Sight.HIDDEN -> !one.visible
    }

    private fun fill() {
        chips.show(Sight.entries.map { getString(it.title) }, sight.ordinal)
        val some = all.filter(::fits).filter { words.isEmpty() || Find.score(words, it.label, Find.telling(it.name)) > 0 }
        adapter.show(if (sight == Sight.HEAVY) some.sortedByDescending { it.size } else if (sight == Sight.FORGOTTEN) some.sortedBy { it.last } else some)
        val (size, cache) = some.sumOf { it.size } to some.sumOf { it.cache }
        sum.text = listOf(resources.getQuantityString(R.plurals.apps_count, some.size, some.size), if (size > 0) Formatter.formatShortFileSize(this, size) else "", if (cache > 0) getString(R.string.of_it_cache, Formatter.formatShortFileSize(this, cache)) else "").filter { it.isNotEmpty() }.joinToString("  ·  ")
        tools.visibility = if (chosen.isEmpty()) View.GONE else View.VISIBLE
        search.visibility = if (chosen.isEmpty()) View.VISIBLE else View.INVISIBLE
    }

    private inner class Rows : BaseAdapter() {
        private var items: List<Program> = emptyList()
        fun show(new: List<Program>) { items = new; notifyDataSetChanged() }
        override fun getCount() = items.size
        override fun getItem(i: Int) = items[i]
        override fun getItemId(i: Int) = items[i].name.hashCode().toLong()
        override fun hasStableIds() = true

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val one = items[i]
            val frame = old as? LinearLayout ?: column().apply {
                setPadding(0, 0, 0, dp(6))
                addView(line().apply {
                    setPadding(dp(14), dp(10), dp(16), dp(10))
                    accessibilityDelegate = ButtonRole
                    addView(ImageView(context), LinearLayout.LayoutParams(dp(40), dp(40)))
                    addView(column().apply {
                        addView(text("", 16f).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                        addView(text("", 13f, R.color.muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    }, share(dp(14)))
                    addView(text("", 14f, R.color.muted).apply { setPadding(dp(10), 0, 0, 0) })
                }, wide())
            }
            val row = frame.getChildAt(0) as LinearLayout
            val picture = row.getChildAt(0) as ImageView
            pictures.into(picture, one.name) { icon(one.name) }
            picture.alpha = if (one.frozen) 0.35f else 1f
            val names = row.getChildAt(1) as LinearLayout
            (names.getChildAt(0) as TextView).text = one.label
            (names.getChildAt(1) as TextView).text = if (one.frozen) getString(R.string.is_frozen) else last(this@AppsActivity, one)
            (row.getChildAt(2) as TextView).text = if (one.size > 0) Formatter.formatShortFileSize(this@AppsActivity, one.size) else ""
            row.isSelected = one.name in chosen
            row.background = if (one.name in chosen) pressable(getColor(R.color.track), 18) else pressable(getColor(R.color.card), 18)
            row.setOnClickListener { if (chosen.isEmpty()) startActivity(AppActivity.intent(this@AppsActivity, one.name)) else choose(one) }
            row.setOnLongClickListener { choose(one); true }
            return frame
        }
    }

    private fun icon(name: String) = packageManager.getApplicationIcon(name).let { drawing ->
        android.graphics.Bitmap.createBitmap(dp(40), dp(40), android.graphics.Bitmap.Config.ARGB_8888).also { drawing.setBounds(0, 0, it.width, it.height); drawing.draw(android.graphics.Canvas(it)) }
    }

    private fun choose(one: Program) {
        if (!chosen.remove(one.name)) {
            if (Programs.fixed(one, this)) return Toast.makeText(this, R.string.needed, Toast.LENGTH_SHORT).show()
            chosen += one.name
        }
        fill()
    }

    private fun several(about: Int?, act: (Program) -> RootOutput) {
        val some = all.filter { it.name in chosen }
        val work = {
            chosen.clear()
            centum.background({ some.mapNotNull { one -> act(one).takeIf { !it.ok }?.let { one.label } } }) { failed ->
                Toast.makeText(this, if (failed.isEmpty()) getString(R.string.done) else getString(R.string.failed, failed.joinToString()), Toast.LENGTH_LONG).show()
                onResume()
            }
        }
        if (about == null) return work()
        AlertDialog.Builder(this).setTitle(some.joinToString { it.label }).setMessage(about).setPositiveButton(R.string.freeze) { _, _ -> work() }.setNegativeButton(android.R.string.cancel, null).show()
    }

    /** Android itself asks before every single one, so nothing goes away by mistake. */
    private fun removeSeveral() {
        val some = chosen.toList()
        chosen.clear()
        fill()
        for (name in some.reversed()) open(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", name, null)))
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        if (chosen.isNotEmpty()) { chosen.clear(); fill() } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        pictures.close()
        super.onDestroy()
    }

    companion object {
        fun last(activity: Activity, one: Program): String =
            if (one.last == 0L) activity.getString(R.string.never_open) else activity.getString(R.string.was_open, DateUtils.getRelativeTimeSpanString(one.last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
    }
}
