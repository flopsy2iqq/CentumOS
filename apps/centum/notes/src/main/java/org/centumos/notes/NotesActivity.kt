package org.centumos.notes

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.time.LocalDate
import java.util.concurrent.Executors

class NotesActivity : Activity() {
    private val store by lazy { Store.of(this) }
    private val settings by lazy { getSharedPreferences("notes", MODE_PRIVATE) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var all: List<Note> = emptyList()
    private var shown: List<Note> = emptyList()
    private var word: String? = null
    private var inTrash = false
    private lateinit var grid: GridView
    private lateinit var heading: TextView
    private lateinit var empty: TextView
    private lateinit var tags: LinearLayout
    private lateinit var search: EditText
    private lateinit var add: ImageView
    private val pictures = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column()
        val head = FrameLayout(this)
        heading = text(getString(R.string.app_name), 28f, bold = true).apply {
            gravity = Gravity.CENTER
            isAccessibilityHeading = true
        }
        head.addView(heading, FrameLayout.LayoutParams(MATCH_PARENT, dp(64)))
        head.addView(icon(R.drawable.ic_more, R.string.more, R.color.muted) { menu(head.getChildAt(1)) },
            FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(8) })
        root.addView(head, wide())
        tags = line().apply { setPadding(dp(16), 0, dp(16), dp(10)) }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tags)
        }, wide())

        val middle = FrameLayout(this)
        grid = GridView(this).apply {
            horizontalSpacing = dp(10)
            verticalSpacing = dp(10)
            setPadding(dp(16), 0, dp(16), dp(12))
            clipToPadding = false
            selector = getDrawable(android.R.color.transparent)
            isVerticalScrollBarEnabled = false
            adapter = items
            numColumns = settings.getInt("columns", 1)
        }
        middle.addView(grid)
        empty = text("", 16f, R.color.muted).apply {
            gravity = Gravity.CENTER
            setPadding(dp(40), 0, dp(40), 0)
        }
        middle.addView(empty, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(middle, wide(0).apply { weight = 1f })

        val bottom = line().apply { setPadding(dp(16), dp(8), dp(16), dp(12)) }
        search = EditText(this).apply {
            hint = getString(R.string.search)
            setHintTextColor(getColor(R.color.muted))
            setTextColor(getColor(R.color.text))
            textSize = 16f
            isSingleLine = true
            background = shape(getColor(R.color.card), 28)
            setPadding(dp(20), 0, dp(20), 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(text: Editable) = filter()
            })
        }
        bottom.addView(search, LinearLayout.LayoutParams(0, dp(56), 1f))
        add = ImageView(this).apply {
            setImageResource(R.drawable.ic_plus)
            imageTintList = getColorStateList(R.color.page)
            scaleType = ImageView.ScaleType.CENTER
            background = pressable(getColor(R.color.text), 28)
            contentDescription = getString(R.string.new_note)
            accessibilityDelegate = ButtonRole
            setOnClickListener { startActivity(Intent(this@NotesActivity, EditActivity::class.java)) }
        }
        bottom.addView(add, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginStart = dp(12) })
        root.addView(bottom, wide())
        show(root)
        // The keyboard waits until a finger asks for it.
        root.isFocusableInTouchMode = true
        root.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    private fun load() {
        val trash = inTrash
        worker.execute {
            store.sweep()
            val found = if (trash) store.trash() else store.all()
            main.post {
                all = found
                filter()
            }
        }
    }

    private fun filter() {
        val question = search.text.toString()
        val known = all.filter { !it.locked }.flatMap { Marks.tags(it.text) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }.take(20)
        if (word !in known) word = null
        tags.removeAllViews()
        for (name in known) tags.addView(text("#$name", 14f, if (name == word) R.color.page else R.color.text).apply {
            gravity = Gravity.CENTER
            minHeight = dp(40)
            setPadding(dp(14), 0, dp(14), 0)
            background = pressable(getColor(if (name == word) R.color.text else R.color.card), 20)
            accessibilityDelegate = ButtonRole
            isSelected = name == word
            setOnClickListener {
                word = if (word == name) null else name
                filter()
            }
        }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = dp(8) })
        (tags.parent as View).visibility = if (known.isEmpty() || inTrash) View.GONE else View.VISIBLE
        shown = all.filter { note ->
            val open = if (note.locked) Marks.title(note.text) else note.text
            Marks.matches(open, question) && (word == null || word in Marks.tags(open))
        }
        heading.text = getString(if (inTrash) R.string.trash else R.string.app_name)
        add.visibility = if (inTrash) View.GONE else View.VISIBLE
        empty.text = getString(if (question.isNotBlank()) R.string.nothing_found else if (inTrash) R.string.trash_empty else R.string.empty)
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        items.notifyDataSetChanged()
    }

    // The list

    private class Cell(val title: TextView, val preview: TextView, val foot: TextView, val picture: ImageView, val marks: LinearLayout)

    private val items = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = shown[i].id.hashCode().toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View = (old ?: make()).also { fill(it, shown[i]) }
    }

    private fun make(): View {
        val two = grid.numColumns == 2
        val row = line().apply {
            background = pressable(getColor(R.color.card), 20)
            setPadding(dp(16), dp(14), dp(16), dp(12))
            gravity = Gravity.TOP
            layoutParams = AbsListView.LayoutParams(MATCH_PARENT, if (two) dp(168) else WRAP_CONTENT)
            accessibilityDelegate = ButtonRole
        }
        val words = column()
        val head = line()
        val title = text("", 16f, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        head.addView(title, share())
        val marks = line()
        head.addView(marks)
        words.addView(head, wide())
        val preview = text("", 14f, R.color.muted).apply {
            maxLines = if (two) 4 else 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(3), 0, 0)
        }
        words.addView(preview, if (two) wide(0).apply { weight = 1f } else wide())
        val picture = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = shape(getColor(R.color.track), 12)
            clipToOutline = true
        }
        if (two) words.addView(picture, wide(dp(64)).apply { bottomMargin = dp(8) })
        val foot = text("", 12f, R.color.muted).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        words.addView(foot, wide(top = if (two) 0 else dp(8)))
        row.addView(words, LinearLayout.LayoutParams(0, if (two) MATCH_PARENT else WRAP_CONTENT, 1f))
        if (!two) row.addView(picture, LinearLayout.LayoutParams(dp(76), dp(76)).apply { marginStart = dp(12); gravity = Gravity.CENTER_VERTICAL })
        row.tag = Cell(title, preview, foot, picture, marks)
        return row
    }

    private fun fill(view: View, note: Note) {
        val cell = view.tag as Cell
        val heads = Marks.title(note.text)
        cell.title.text = heads.ifEmpty { getString(if (note.files.any(Kind::voice)) R.string.voice_note else R.string.no_title) }
        cell.preview.text = if (note.locked) getString(R.string.locked_note) else Marks.preview(note.text)
        cell.preview.visibility = if (grid.numColumns != 2 && cell.preview.text.isBlank()) View.GONE else View.VISIBLE
        val (done, tasks) = Marks.tasks(note.text)
        cell.foot.text = listOfNotNull(
            EditActivity.date(this, if (inTrash) note.trashed else note.changed),
            if (tasks > 0 && !note.locked) getString(R.string.tasks, done, tasks) else null,
            if (note.remind > 0) getString(R.string.remind_at, EditActivity.date(this, note.remind)) else null,
        ).joinToString("  ·  ")
        cell.marks.removeAllViews()
        for ((on, picture) in listOf(note.pinned to R.drawable.ic_pin, note.locked to R.drawable.ic_lock, (note.remind > 0) to R.drawable.ic_bell)) if (on) {
            cell.marks.addView(ImageView(this).apply {
                setImageResource(picture)
                imageTintList = getColorStateList(R.color.muted)
            }, LinearLayout.LayoutParams(dp(18), dp(18)).apply { marginStart = dp(6) })
        }
        val file = if (note.locked) null else note.files.firstOrNull(Kind::picture)
        cell.picture.visibility = if (file == null) View.GONE else View.VISIBLE
        if (grid.numColumns == 2) cell.preview.maxLines = if (file == null) 4 else 1
        val key = note.id + file + note.changed
        cell.picture.tag = key
        cell.picture.setImageBitmap(pictures.get(key))
        if (file != null && pictures.get(key) == null) worker.execute {
            val small = Kind.decode(store.file(note, file), dp(76)) ?: return@execute
            main.post {
                pictures.put(key, small)
                if (cell.picture.tag == key) cell.picture.setImageBitmap(small)
            }
        }
        view.setOnClickListener {
            if (inTrash) ask(note) else startActivity(Intent(this, EditActivity::class.java).setData(Uri.fromParts("note", note.id, null)))
        }
        view.setOnLongClickListener {
            if (inTrash) ask(note) else quick(note)
            true
        }
    }

    private fun quick(note: Note) {
        val names = arrayOf(getString(if (note.pinned) R.string.unpin else R.string.pin), getString(R.string.delete))
        AlertDialog.Builder(this).setTitle(Marks.title(note.text)).setItems(names) { _, i ->
            if (i == 0) store.put(note.copy(pinned = !note.pinned)) else bin(this, store, note)
            NotesWidget.update(this)
            load()
        }.show()
    }

    private fun ask(note: Note) {
        AlertDialog.Builder(this).setTitle(Marks.title(note.text).ifEmpty { getString(R.string.no_title) }).setMessage(R.string.trash_note)
            .setPositiveButton(R.string.bring_back) { _, _ ->
                store.put(note.copy(trashed = 0))
                load()
            }
            .setNegativeButton(R.string.delete_for_good) { _, _ ->
                store.drop(note)
                load()
            }.show()
    }

    // The menu

    private fun menu(anchor: View) {
        PopupMenu(this, anchor, Gravity.END).apply {
            val names = if (inTrash) listOf(R.string.back_to_notes, R.string.empty_trash)
            else listOf(if (grid.numColumns == 2) R.string.one_column else R.string.two_columns, R.string.trash, R.string.write_all, R.string.read_all)
            names.forEach { menu.add(0, it, 0, it) }
            setOnMenuItemClickListener { item -> choose(item.itemId); true }
        }.show()
    }

    private fun choose(name: Int) {
        when (name) {
            R.string.one_column, R.string.two_columns -> {
                val columns = if (name == R.string.two_columns) 2 else 1
                settings.edit().putInt("columns", columns).apply()
                grid.numColumns = columns
                // The cells of both looks differ, so the old ones cannot be used again.
                grid.adapter = items
            }
            R.string.trash, R.string.back_to_notes -> trash(name == R.string.trash)
            R.string.empty_trash -> AlertDialog.Builder(this).setMessage(R.string.empty_trash_sure).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete_for_good) { _, _ ->
                    store.trash().forEach(store::drop)
                    load()
                }.show()
            R.string.write_all -> startActivityForResult(
                Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, "Notes ${LocalDate.now()}.zip"), WRITE,
            )
            R.string.read_all -> startActivityForResult(
                Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/zip", "text/markdown", "text/plain")).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), READ,
            )
        }
    }

    private fun trash(on: Boolean) {
        inTrash = on
        word = null
        search.setText("")
        load()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (inTrash) trash(false) else if (search.text.isNotEmpty()) search.setText("") else super.onBackPressed()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (result != RESULT_OK || data == null) return
        val uris = data.clipData?.let { clip -> (0 until clip.itemCount).map { clip.getItemAt(it).uri } } ?: listOfNotNull(data.data)
        worker.execute {
            val done = runCatching {
                if (request == WRITE) contentResolver.openOutputStream(uris.first(), "wt")!!.use { Archive(store).write(it) }
                else uris.sumOf(::take)
            }
            main.post {
                val count = done.getOrNull()
                Toast.makeText(
                    this, if (count == null) getString(R.string.problem, done.exceptionOrNull()?.message)
                    else resources.getQuantityString(if (request == WRITE) R.plurals.written else R.plurals.taken, count, count), Toast.LENGTH_LONG,
                ).show()
                load()
            }
        }
    }

    private fun take(uri: Uri): Int = contentResolver.openInputStream(uri)!!.buffered().use { input ->
        input.mark(4)
        val zip = input.read() == 'P'.code && input.read() == 'K'.code
        input.reset()
        if (zip) return Archive(store).read(input)
        val words = input.readNBytes(4 * 1024 * 1024).decodeToString()
        if ('\u0000' in words) error(getString(R.string.no_text))
        store.put(Archive.note(words, 0))
        1
    }

    companion object {
        private const val WRITE = 1
        private const val READ = 2

        fun bin(context: Activity, store: Store, note: Note) {
            val gone = note.copy(trashed = System.currentTimeMillis())
            store.put(gone)
            Reminders.set(context, gone)
            Toast.makeText(context, R.string.in_trash, Toast.LENGTH_SHORT).show()
        }
    }
}
