package org.centumos.centum.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Catalog
import org.centumos.centum.core.Section
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

/** The list of sections, the search and the backup file. */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var warning: View
    private lateinit var search: EditText
    private val rows by lazy { SettingRows(this) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column()
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
        page.addView(text(getString(R.string.app_name), 28f, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(64)
        }, wide())
        search = EditText(this).apply {
            id = R.id.search
            hint = getString(R.string.search)
            textSize = 16f
            isSingleLine = true
            minHeight = dp(48)
            setTextColor(getColor(R.color.text))
            setHintTextColor(getColor(R.color.muted))
            setPadding(dp(16), 0, dp(16), 0)
            background = shape(getColor(R.color.card), 16)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable) = fill(s.trim().toString())
            })
        }
        page.addView(search, wide())
        warning = text(getString(R.string.no_root), 14f, R.color.warning).apply {
            setPadding(dp(16), dp(12), dp(16), 0)
            visibility = View.GONE
        }
        page.addView(warning, wide())
        list = column()
        page.addView(list, wide(top = dp(12)))
        root.addView(ScrollView(this).apply { addView(page) }, wide(0).apply { weight = 1f })

        val bottom = line().apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        bottom.addView(button(R.string.save, ::save), share())
        bottom.addView(button(R.string.load, ::load), share(dp(12)))
        root.addView(bottom, wide())
        show(root)
        fill("")
    }

    override fun onResume() {
        super.onResume()
        centum.change({}) {
            warning.visibility = if (centum.snapshot?.root == false) View.VISIBLE else View.GONE
            rows.bind()
        }
    }

    private fun fill(query: String) {
        list.removeAllViews()
        rows.clear()
        if (query.isEmpty()) {
            list.addView(sections())
            return
        }
        val found = Catalog.sections.map { section ->
            section to section.groups.flatMap { group ->
                group.items.filter { item ->
                    listOfNotNull(item.title, item.summary, group.title).any { getString(it).contains(query, ignoreCase = true) }
                }
            }
        }.filter { it.second.isNotEmpty() }
        if (found.isEmpty()) list.addView(text(getString(R.string.search_empty), 16f, R.color.muted).apply { setPadding(dp(16), dp(16), 0, 0) })
        found.forEach { (section, items) ->
            list.addView(text(getString(section.title), 13f, R.color.muted, bold = true).apply { setPadding(dp(16), dp(12), 0, dp(8)) })
            list.addView(rows.card(items), wide())
        }
        rows.bind()
    }

    private fun sections() = column().apply {
        background = shape(getColor(R.color.card), 20)
        Catalog.sections.forEach { addView(entry(it), wide()) }
    }

    private fun entry(section: Section) = column().apply {
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(54)
        setPadding(dp(16), dp(6), dp(16), dp(6))
        background = pressable(0, 20)
        accessibilityDelegate = ButtonRole
        addView(text(getString(section.title), 16f))
        addView(text(getString(section.summary), 13f, R.color.muted).apply { isSingleLine = true })
        setOnClickListener { startActivity(SectionActivity.intent(this@MainActivity, section.id)) }
    }

    private fun save() = startActivityForResult(
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "centum.json"), SAVE,
    )

    private fun load() = startActivityForResult(
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), LOAD,
    )

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (result != RESULT_OK) return
        centum.change({ engine ->
            runCatching {
                if (request == SAVE) {
                    contentResolver.openOutputStream(uri, "wt")!!.use { it.write(engine.export().toByteArray()) }
                    getString(R.string.saved)
                } else {
                    val text = contentResolver.openInputStream(uri)!!.use { it.readNBytes(MAX_FILE).decodeToString() }
                    getString(R.string.loaded, engine.import(text))
                }
            }.getOrElse { if (request == LOAD) getString(R.string.load_failed) else getString(R.string.failed, it.message) }
        }) { message ->
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            rows.bind()
        }
    }

    private companion object {
        const val SAVE = 1
        const val LOAD = 2
        const val MAX_FILE = 256 * 1024
    }
}
