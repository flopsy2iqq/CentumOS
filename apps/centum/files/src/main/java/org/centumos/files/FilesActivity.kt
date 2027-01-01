package org.centumos.files

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.FileObserver
import android.os.Handler
import android.os.Looper
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.TextUtils
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.Pictures
import org.centumos.kit.Rows
import org.centumos.kit.Tabs
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.heading
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.onText
import org.centumos.kit.pressable
import org.centumos.kit.searchField
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors

class FilesActivity : Activity() {
    private class Volume(val name: String, val root: File)

    private val store by lazy { getSharedPreferences("files", MODE_PRIVATE)!! }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val pictures = Pictures(12, 2)
    private var volumes: List<Volume> = emptyList()
    private lateinit var tabs: Tabs
    private lateinit var bar: LinearLayout
    private var home: LinearLayout? = null
    private var space: LinearLayout? = null

    // The open folder
    private var folder: File = Environment.getExternalStorageDirectory()
    private var shown: List<File> = emptyList()
    private val chosen = LinkedHashSet<File>()
    private val places = HashMap<String, Int>()
    private var question = ""
    @Volatile private var turn = 0
    private var list: ListView? = null
    private lateinit var path: LinearLayout
    private lateinit var empty: TextView
    private lateinit var search: EditText
    private var observer: FileObserver? = null

    /** What was taken and waits for its new place. It survives the way through many folders. */
    private val basket = LinkedHashSet<File>()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        state?.getString("folder")?.let { folder = File(it) }
        state?.getStringArrayList("basket")?.mapTo(basket, ::File)
        findVolumes()
        tabs = Tabs(this, listOf(
            Tabs.Page(R.string.home, R.drawable.ic_home) { homePage() }, Tabs.Page(R.string.folders, R.drawable.ic_folder) { folderPage() }, Tabs.Page(R.string.space, R.drawable.ic_space) { spacePage() },
        )) { i -> if (i == 1) enter(folder) else if (i == 0) fillHome(); bind() }
        bar = column().apply { background = shape(getColor(R.color.card), 24); visibility = View.GONE }
        tabs.root.addView(bar, 1, wide().apply { setMargins(dp(12), dp(4), dp(12), 0) })
        show(tabs.root)
        tabs.go(state?.getInt("tab") ?: 0)
        intent.data?.path?.takeIf { intent.action == Intent.ACTION_VIEW }?.let { path -> File(path).takeIf { it.isDirectory }?.let { folder = it; tabs.go(1) } }
        worker.execute { volumes.forEach { runCatching { Bin(it.root).eraseOld() } } }
    }

    private fun findVolumes() {
        volumes = getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { one -> one.directory?.let { Volume(if (one.isPrimary) getString(R.string.this_phone) else one.getDescription(this), it) } }
    }

    private fun volume(file: File) = volumes.filter { file.path == it.root.path || file.path.startsWith(it.root.path + "/") }.maxByOrNull { it.root.path.length }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tabs.now)
        out.putString("folder", folder.path)
        out.putStringArrayList("basket", ArrayList(basket.map { it.path }))
    }

    private fun size(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)
    private fun say(text: CharSequence) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    // The first page

    private fun homePage(): View {
        home = column().apply { setPadding(dp(16), 0, dp(16), dp(20)) }
        return ScrollView(this).apply { addView(home); isVerticalScrollBarEnabled = false }
    }

    private fun fillHome() {
        val page = home ?: return
        page.removeAllViews()
        page.addView(heading(getString(R.string.app_name)), wide())
        if (!Environment.isExternalStorageManager()) {
            page.addView(text(getString(R.string.no_permission), 16f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(dp(16), dp(24), dp(16), dp(20)) }, wide())
            page.addView(button(R.string.allow) { startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))) }, wide())
            return
        }
        for (one in volumes) page.addView(Room(this, one.name, one.root.totalSpace, one.root.usableSpace).apply { setOnClickListener { go(one.root) } }, wide(top = dp(8)))
        val root = volumes.firstOrNull()?.root ?: return
        val pinned = pinned()
        Rows(this, store) { fillHome() }.apply {
            card(R.string.pinned) {
                for (one in pinned) action(one.name.ifEmpty { one.path }, one.relativeToOrNull(root)?.path ?: one.path) { go(one) }
            }
            into(page)
        }
        page.addView(text(getString(R.string.recent), 13f, R.color.muted, bold = true).apply { setPadding(dp(16), dp(18), dp(16), dp(6)); isAccessibilityHeading = true })
        val recent = column()
        page.addView(recent, wide())
        worker.execute {
            val files = listOf("Download", "Documents", "Music", "Movies").flatMap { File(root, it).listFiles().orEmpty().toList() }.filter { it.isFile && !it.name.startsWith(".") }.map { it to it.lastModified() }.sortedByDescending { it.second }.take(8).map { it.first }
            main.post {
                recent.removeAllViews()
                if (files.isEmpty()) recent.addView(text(getString(R.string.nothing_new), 14f, R.color.muted).apply { setPadding(dp(16), dp(4), dp(16), 0) })
                for (file in files) recent.addView(row(null).also { bindRow(it, file, false) { openFile(file) } }, wide())
            }
        }
    }

    private fun pinned(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        val names = store.getString("pinned", null)?.split('\n') ?: listOf("Download", "Documents", "DCIM/Camera").map { File(root, it).path }
        return names.map(::File).filter { it.isDirectory }
    }

    private fun pin(file: File, on: Boolean) {
        store.edit().putString("pinned", (if (on) pinned() + file else pinned() - file).joinToString("\n") { it.path }).apply()
        say(getString(if (on) R.string.now_pinned else R.string.not_pinned, file.name))
    }

    private fun go(to: File) {
        question = ""
        folder = to
        if (tabs.now == 1) enter(to) else tabs.go(1)
    }

    // The folder

    private fun folderPage(): View {
        val page = column()
        val head = line().apply { setPadding(dp(8), dp(6), dp(4), dp(2)) }
        path = line().apply { setPadding(dp(8), 0, dp(8), 0) }
        head.addView(HorizontalScrollView(this).apply { addView(path); isHorizontalScrollBarEnabled = false; isHorizontalFadingEdgeEnabled = true; setFadingEdgeLength(dp(28)) }, share())
        head.addView(icon(R.drawable.ic_plus, R.string.new_one) { create() })
        head.addView(icon(R.drawable.ic_sort, R.string.order) { order() })
        page.addView(head, wide())
        val middle = FrameLayout(this)
        list = ListView(this).apply {
            divider = null
            selector = getDrawable(android.R.color.transparent)
            setPadding(dp(8), 0, dp(8), dp(8))
            clipToPadding = false
            isFastScrollEnabled = true
            adapter = files
        }
        middle.addView(list)
        empty = text("", 16f, R.color.muted).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(dp(40), 0, dp(40), 0) }
        middle.addView(empty, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        page.addView(middle, wide(0).apply { weight = 1f })
        search = searchField(R.string.search) { new -> if (new != question) { question = new; load() } }
        page.addView(search, wide().apply { setMargins(dp(12), dp(4), dp(12), dp(2)) })
        return page
    }

    private fun enter(to: File) {
        list?.let { if (shown.isNotEmpty()) places[folder.path] = it.firstVisiblePosition }
        if (to.path != folder.path) chosen.clear()
        folder = to
        if (search.text.toString() != question) search.setText(question)
        observer?.stopWatching()
        observer = object : FileObserver(to, CREATE or DELETE or MOVED_FROM or MOVED_TO or CLOSE_WRITE) {
            override fun onEvent(event: Int, name: String?) { main.removeCallbacks(again); main.postDelayed(again, 400) }
        }.apply { startWatching() }
        steps()
        load(places[to.path] ?: 0)
        bind()
    }

    private val again = Runnable { if (!isDestroyed) load() }

    /** The way to the folder. Every step of it is a button. */
    private fun steps() {
        path.removeAllViews()
        val top = volume(folder)
        val way = generateSequence(folder) { it.parentFile }.takeWhile { top == null || it.path.length >= top.root.path.length }.toList().asReversed()
        way.forEachIndexed { i, step ->
            val last = i == way.size - 1
            path.addView(text(if (step.path == top?.root?.path) top.name else step.name, if (last) 18f else 15f, if (last) R.color.text else R.color.muted, bold = last).apply {
                gravity = Gravity.CENTER
                minHeight = dp(48)
                setPadding(dp(6), 0, dp(6), 0)
                background = pressable(Color.TRANSPARENT, 12)
                accessibilityDelegate = ButtonRole
                setOnClickListener { if (!last) { question = ""; enter(step) } }
            })
            if (!last) path.addView(text("/", 15f, R.color.muted))
        }
        (path.parent as HorizontalScrollView).let { it.post { it.fullScroll(View.FOCUS_RIGHT) } }
    }

    private val sort get() = Sort.entries.getOrElse(store.getInt("sort", 0)) { Sort.NAME }
    private val backwards get() = store.getBoolean("backwards", false)
    private val hidden get() = store.getBoolean("hidden", false)

    private fun load(place: Int = -1) {
        val mine = ++turn
        val (here, words) = folder to question
        worker.execute {
            if (mine != turn) return@execute
            if (words.isBlank()) {
                val all = here.listFiles()
                val files = sort.order(all.orEmpty().filter { hidden || !it.name.startsWith(".") }, backwards)
                main.post { if (mine == turn) fill(files, if (all == null) R.string.closed else R.string.empty, place) }
            } else {
                // Results come while the search goes on.
                val found = ArrayList<File>()
                var told = 0L
                Work.search(here, words, hidden, { mine != turn || found.size > 2000 }) {
                    found += it
                    if (System.nanoTime() - told > 400_000_000) { told = System.nanoTime(); val part = found.toList(); main.post { if (mine == turn) fill(part, R.string.looking, -1) } }
                }
                val files = sort.order(found, backwards)
                main.post { if (mine == turn) fill(files, R.string.nothing_found, -1) }
            }
        }
    }

    private fun fill(new: List<File>, nothing: Int, place: Int) {
        shown = new
        chosen.retainAll(new.toSet())
        empty.setText(nothing)
        empty.visibility = if (new.isEmpty()) View.VISIBLE else View.GONE
        files.notifyDataSetChanged()
        if (place >= 0) list?.setSelection(place)
        bind()
    }

    private val files = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View = row(old).also { view ->
            val file = shown[i]
            bindRow(view, file, file in chosen) { if (chosen.isEmpty()) open(file) else choose(file) }
            view.setOnLongClickListener { choose(file); true }
        }
    }

    private fun row(old: View?): LinearLayout = old as? LinearLayout ?: line().apply {
        setPadding(dp(8), dp(6), dp(12), dp(6))
        accessibilityDelegate = ButtonRole
        addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER; background = shape(getColor(R.color.card), 12); clipToOutline = true }, LinearLayout.LayoutParams(dp(46), dp(46)))
        addView(column().apply {
            addView(text("", 16f).apply { maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE })
            addView(text("", 13f, R.color.muted).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.START })
        }, share(dp(14)))
    }

    private fun bindRow(view: LinearLayout, file: File, on: Boolean, tap: () -> Unit) {
        val isFolder = file.isDirectory
        view.background = pressable(if (on) getColor(R.color.track) else Color.TRANSPARENT, 16)
        view.isSelected = on
        val words = view.getChildAt(1) as LinearLayout
        (words.getChildAt(0) as TextView).text = file.name
        val date = DateUtils.getRelativeDateTimeString(this, file.lastModified(), DateUtils.DAY_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL)
        (words.getChildAt(1) as TextView).text = if (question.isNotBlank() && tabs.now == 1) file.parentFile?.relativeToOrNull(folder)?.path?.ifEmpty { null } ?: date else if (isFolder) date else size(file.length()) + "  ·  " + date
        val picture = view.getChildAt(0) as ImageView
        val type = Lend.type(file.name)
        val empty = when {
            on -> R.drawable.ic_check
            isFolder -> R.drawable.ic_folder
            type.startsWith("image/") -> R.drawable.ic_picture
            type.startsWith("video/") -> R.drawable.ic_play
            type.startsWith("audio/") -> R.drawable.ic_note
            file.name.endsWith(".apk", true) -> R.drawable.ic_app
            Work.isArchive(file.name) -> R.drawable.ic_pack
            else -> R.drawable.ic_file
        }
        if (on || isFolder) pictures.into(picture, (if (on) "on" else "folder"), empty) { null } else pictures.into(picture, file.path + file.lastModified(), empty) { small(file, type) }
        view.setOnClickListener { tap() }
    }

    private fun small(file: File, type: String): Bitmap? = when {
        type.startsWith("image/") -> ThumbnailUtils.createImageThumbnail(file, Size(140, 140), null)
        type.startsWith("video/") -> ThumbnailUtils.createVideoThumbnail(file, Size(140, 140), null)
        file.name.endsWith(".apk", true) -> packageManager.getPackageArchiveInfo(file.path, 0)?.applicationInfo?.let { info ->
            info.sourceDir = file.path
            info.publicSourceDir = file.path
            val icon = info.loadIcon(packageManager)
            Bitmap.createBitmap(dp(46), dp(46), Bitmap.Config.ARGB_8888).also { icon.setBounds(0, 0, it.width, it.height); icon.draw(android.graphics.Canvas(it)) }
        }
        else -> null
    }

    private fun choose(file: File) {
        if (!chosen.add(file)) chosen.remove(file)
        files.notifyDataSetChanged()
        bind()
    }

    private fun open(file: File) {
        if (file.isDirectory) { question = ""; enter(file) } else openFile(file)
    }

    private fun openFile(file: File, chooser: Boolean = false) {
        val type = Lend.type(file.name)
        val own = when {
            chooser -> null
            Regex("""\.(zip|tar|tgz|tar\.gz|jar)$""", RegexOption.IGNORE_CASE).containsMatchIn(file.name) -> PackActivity::class.java
            type == "application/pdf" -> PdfActivity::class.java
            type.startsWith("text/") && type != "text/html" || type == "application/json" || type == "application/xml" -> TextActivity::class.java
            else -> null
        }
        if (own != null) return startActivity(Intent(this, own).setData(Uri.fromFile(file)))
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(Lend.uri(this, file), if (chooser && type == "application/octet-stream") "*/*" else type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        try {
            startActivity(if (chooser) Intent.createChooser(intent, null) else intent)
        } catch (_: ActivityNotFoundException) {
            say(getString(R.string.no_app))
        }
    }

    // What can be done

    private fun bind() {
        if (!::bar.isInitialized) return
        bar.removeAllViews()
        val job = Jobs.now
        val here = tabs.now == 1
        when {
            job != null -> {
                val row = line().apply { setPadding(dp(18), dp(8), dp(6), dp(8)) }
                row.addView(column().apply {
                    addView(text(getString(job.title) + "  " + (job.part * 100).toInt() + " %", 15f, bold = true))
                    addView(text(job.name, 13f, R.color.muted).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.MIDDLE })
                }, share())
                row.addView(icon(R.drawable.ic_close, R.string.stop) { Jobs.stop() })
                bar.addView(row, wide())
                bar.addView(View(this).apply { setBackgroundColor(getColor(R.color.text)); pivotX = 0f; scaleX = job.part }, wide(dp(2)).apply { setMargins(dp(22), 0, dp(22), dp(2)) })
            }
            here && chosen.isNotEmpty() -> {
                val files = chosen.toList()
                bar.addView(text(getString(R.string.chosen, files.size), 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }, wide())
                val row = line()
                fun add(picture: Int, title: Int, act: () -> Unit) = row.addView(icon(picture, title, onClick = act), LinearLayout.LayoutParams(0, dp(52), 1f))
                add(R.drawable.ic_take, R.string.take) { basket += files; chosen.clear(); this.files.notifyDataSetChanged(); bind() }
                add(R.drawable.ic_send, R.string.send) { send(files) }
                add(R.drawable.ic_trash, R.string.delete) { delete(files) }
                add(R.drawable.ic_more, R.string.more) { more(files) }
                add(R.drawable.ic_close, R.string.cancel) { chosen.clear(); this.files.notifyDataSetChanged(); bind() }
                bar.addView(row, wide())
            }
            basket.isNotEmpty() -> {
                basket.retainAll { it.exists() }
                bar.addView(text(getString(R.string.in_basket, basket.size), 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(2)) }, wide())
                val row = line().apply { setPadding(dp(8), dp(4), dp(8), dp(8)) }
                if (here) {
                    row.addView(small(R.string.copy_here) { put(false) }, share())
                    row.addView(small(R.string.move_here) { put(true) }, share(dp(8)))
                }
                row.addView(small(R.string.empty_basket) { basket.clear(); bind() }, share(if (here) dp(8) else 0))
                bar.addView(row, wide())
            }
        }
        bar.visibility = if (bar.childCount == 0) View.GONE else View.VISIBLE
    }

    private fun small(title: Int, act: () -> Unit) = button(title, act).apply { background = pressable(getColor(R.color.track), 16); textSize = 14f; setPadding(dp(6), 0, dp(6), 0) }

    private fun work(title: Int, work: (Progress) -> List<File>) = Jobs.start(this, title, work) { problem ->
        if (problem != null) say(problem)
        if (isDestroyed) return@start
        if (tabs.now == 1) load()
        if (tabs.now == 0) fillHome()
        bind()
    }

    private fun put(away: Boolean) {
        val (files, to) = basket.toList() to folder
        basket.clear()
        work(if (away) R.string.moving else R.string.copying) { progress -> (if (away) files else emptyList()) + if (away) Work.move(files, to, progress) else Work.copy(files, to, progress) }
    }

    private fun delete(files: List<File>) {
        chosen.clear()
        // No question: the bin gives everything back.
        work(R.string.deleting) { files.onEach { file -> Bin(volume(file)?.root ?: throw IOException(getString(R.string.closed))).put(file) } }
        say(getString(R.string.in_bin))
    }

    private fun send(files: List<File>) {
        val all = files.flatMap { if (it.isDirectory) it.listFiles().orEmpty().filter(File::isFile) else listOf(it) }.take(500)
        if (all.isEmpty()) return
        val uris = all.map { Lend.uri(this, it) }
        val types = all.map { Lend.type(it.name) }.distinct()
        val type = types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
        val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        intent.setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        startActivity(Intent.createChooser(intent, null))
    }

    private fun more(files: List<File>) {
        val one = files.singleOrNull()
        val names = listOfNotNull(R.string.choose_all, R.string.rename, R.string.pack, R.string.unpack.takeIf { one != null && one.isFile && Work.isArchive(one.name) }, R.string.open_with.takeIf { one?.isFile == true },
            (if (one in pinned()) R.string.unpin else R.string.pin).takeIf { one?.isDirectory == true }, R.string.about.takeIf { one != null })
        AlertDialog.Builder(this).setItems(names.map(::getString).toTypedArray()) { _, i ->
            when (names[i]) {
                R.string.choose_all -> { chosen += shown; this.files.notifyDataSetChanged(); bind() }
                R.string.rename -> ask(R.string.rename, one?.name ?: folder.name, if (one == null) R.string.rename_many else null) { name ->
                    attempt { if (one != null) Work.rename(one, name) else Work.number(sort.order(files, backwards), name) }
                }
                R.string.pack -> ask(R.string.pack, (one?.nameWithoutExtension ?: folder.name) + ".zip") { name ->
                    val to = Work.free(folder, Work.clean(name).ifEmpty { "archive.zip" })
                    chosen.clear()
                    work(R.string.packing) { listOf(Work.pack(files, to, it)) }
                }
                R.string.unpack -> { chosen.clear(); unpack(one!!) }
                R.string.open_with -> openFile(one!!, chooser = true)
                R.string.pin -> pin(one!!, true)
                R.string.unpin -> pin(one!!, false)
                R.string.about -> about(one!!)
            }
        }.show()
    }

    private fun unpack(file: File) {
        val to = Work.free(file.parentFile!!, file.name.replace(Regex("""(\.tar)?\.[^.]+$"""), ""))
        work(R.string.unpacking) { progress -> if (!to.mkdir()) throw IOException(getString(R.string.closed)); Work.unpack(file, to, progress); listOf(to) }
    }

    private fun attempt(act: () -> Unit) {
        try {
            act()
            chosen.clear()
        } catch (e: IOException) {
            say(e.message.orEmpty())
        }
        load()
    }

    private fun ask(title: Int, start: String, note: Int? = null, done: (String) -> Unit) {
        val field = EditText(this).apply {
            setText(start)
            isSingleLine = true
            // The end of the name usually stays.
            setSelection(0, start.lastIndexOf('.').takeIf { it > 0 } ?: start.length)
        }
        val frame = column().apply { setPadding(dp(22), dp(8), dp(22), 0); if (note != null) addView(text(getString(note), 14f, R.color.muted)); addView(field, wide()) }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(frame).setPositiveButton(R.string.ready) { _, _ -> done(field.text.toString()) }.setNegativeButton(R.string.cancel, null).create()
        dialog.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        field.onText { dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.isEnabled = Work.clean(it).isNotEmpty() }
        dialog.show()
        field.requestFocus()
    }

    private fun create() {
        AlertDialog.Builder(this).setItems(arrayOf(getString(R.string.new_folder), getString(R.string.new_text))) { _, i ->
            if (i == 0) ask(R.string.new_folder, "") { name -> attempt { if (!Work.free(folder, Work.clean(name)).mkdir()) throw IOException(getString(R.string.closed)) } }
            else ask(R.string.new_text, getString(R.string.note) + ".txt") { name ->
                attempt { Work.free(folder, Work.clean(name)).let { it.createNewFile(); openFile(it) } }
            }
        }.show()
    }

    private fun order() {
        val names = listOf(R.string.by_name, R.string.by_date, R.string.by_size, R.string.by_kind).map(::getString) + getString(if (backwards) R.string.forwards else R.string.backwards) + getString(if (hidden) R.string.hide_hidden else R.string.show_hidden)
        AlertDialog.Builder(this).setTitle(R.string.order).setItems(names.mapIndexed { i, name -> if (i == sort.ordinal) "$name  ✓" else name }.toTypedArray()) { _, i ->
            store.edit().apply { if (i < 4) putInt("sort", i) else if (i == 4) putBoolean("backwards", !backwards) else putBoolean("hidden", !hidden) }.apply()
            load(0)
        }.show()
    }

    private fun about(file: File) {
        val view = text("", 15f).apply { setPadding(dp(24), dp(12), dp(24), 0); setTextIsSelectable(true); setLineSpacing(0f, 1.25f) }
        var open = true
        fun fill(size: String, sum: String?) { view.text = listOfNotNull(file.path, DateUtils.formatDateTime(this, file.lastModified(), DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_SHOW_TIME), size, sum?.let { "SHA-256\n$it" }).joinToString("\n\n") }
        fill(if (file.isDirectory) getString(R.string.counting) else exact(file.length()), null)
        val dialog = AlertDialog.Builder(this).setTitle(file.name).setView(ScrollView(this).apply { addView(view) })
        if (file.isFile) dialog.setNeutralButton("SHA-256", null)
        dialog.setOnDismissListener { open = false }
        val shown = dialog.show()
        if (file.isDirectory) worker.execute { val (all, count) = Work.size(file) to Work.count(file); main.post { if (open) fill(exact(all) + "\n" + resources.getQuantityString(R.plurals.files_inside, count, count), null) } }
        else shown.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            fill(exact(file.length()), getString(R.string.counting))
            worker.execute { val sum = runCatching { Work.hash(file) { !open } }.getOrNull() ?: return@execute; main.post { if (open) fill(exact(file.length()), sum) } }
        }
    }

    private fun exact(bytes: Long) = size(bytes) + "  (" + getString(R.string.bytes, "%,d".format(bytes)) + ")"

    // What takes the room

    private var tree: Space? = null
    private val way = ArrayList<Space>()

    private fun spacePage(): View {
        space = column().apply { setPadding(dp(16), 0, dp(16), dp(20)) }
        fillSpace()
        return ScrollView(this).apply { addView(space); isVerticalScrollBarEnabled = false }
    }

    private fun fillSpace() {
        val page = space ?: return
        page.removeAllViews()
        page.addView(heading(way.lastOrNull()?.file?.name ?: getString(R.string.space)), wide())
        val root = volumes.firstOrNull()?.root ?: return
        val here = way.lastOrNull() ?: tree
        if (here == null) {
            page.addView(text(getString(R.string.counting), 15f, R.color.muted).apply { gravity = Gravity.CENTER }, wide())
            worker.execute {
                val new = runCatching { Space.of(root, { isDestroyed }) }.getOrNull() ?: return@execute
                main.post { tree = new; fillSpace() }
            }
        } else {
            page.addView(text(size(here.size), 15f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(10)) }, wide())
            val most = here.parts.firstOrNull()?.size ?: 1
            for (part in here.parts.take(60)) page.addView(Bar(this, if (part.file.name == ".CentumBin") getString(R.string.bin) else part.file.name, size(part.size), part.size.toFloat() / most).apply {
                setOnClickListener { if (part.parts.isNotEmpty()) { way += part; fillSpace() } else if (part.file.isDirectory) go(part.file) else go(part.file.parentFile!!) }
                setOnLongClickListener { go(if (part.file.isDirectory) part.file else part.file.parentFile!!); true }
            }, wide(dp(58), dp(6)))
            if (way.isEmpty()) {
                val rest = root.totalSpace - root.usableSpace - here.size
                page.addView(text(getString(R.string.apps_take, size(rest)), 14f, R.color.muted).apply { setPadding(dp(16), dp(16), dp(16), dp(4)) }, wide())
                Rows(this, store).apply {
                    card {
                        action(getString(R.string.bin), getString(R.string.bin_note, Bin.DAYS)) { bin() }
                        action(getString(R.string.count_again)) { tree = null; fillSpace() }
                    }
                    into(page)
                }
            }
        }
    }

    private fun bin() {
        val all = volumes.flatMap { Bin(it.root).things() }
        if (all.isEmpty()) return say(getString(R.string.bin_empty))
        AlertDialog.Builder(this).setTitle(getString(R.string.bin) + "  " + size(all.sumOf { Work.size(it.file) })).setItems(all.map { it.file.name + "\n" + it.from.parent }.toTypedArray()) { _, i ->
            AlertDialog.Builder(this).setTitle(all[i].file.name).setMessage(all[i].from.path).setPositiveButton(R.string.put_back) { _, _ -> attempt { Bin(volume(all[i].from)!!.root).back(all[i]); say(getString(R.string.is_back)); tree = null; fillSpace() } }
                .setNegativeButton(R.string.erase) { _, _ -> tree = null; work(R.string.deleting) { Work.delete(all[i].place); emptyList() } }.show()
        }.setNegativeButton(R.string.erase_all) { _, _ ->
            AlertDialog.Builder(this).setMessage(getString(R.string.erase_really, all.size)).setPositiveButton(R.string.erase) { _, _ -> tree = null; work(R.string.deleting) { all.forEach { Work.delete(it.place) }; emptyList() } }.setNegativeButton(R.string.cancel, null).show()
        }.show()
    }

    // Life

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        when {
            tabs.now == 1 && chosen.isNotEmpty() -> { chosen.clear(); files.notifyDataSetChanged(); bind() }
            tabs.now == 1 && question.isNotEmpty() -> { question = ""; enter(folder) }
            tabs.now == 1 && volume(folder)?.let { it.root.path != folder.path } == true -> enter(folder.parentFile!!)
            tabs.now == 2 && way.isNotEmpty() -> { way.removeAt(way.size - 1); fillSpace() }
            tabs.now != 0 -> tabs.go(0)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    override fun onStart() {
        super.onStart()
        Jobs.listener = { bind() }
        findVolumes()
        if (tabs.now == 0) fillHome()
        if (tabs.now == 1) load()
        bind()
    }

    override fun onStop() {
        Jobs.listener = null
        super.onStop()
    }

    override fun onDestroy() {
        observer?.stopWatching()
        pictures.close()
        worker.shutdownNow()
        super.onDestroy()
    }
}
