package org.centumos.gallery

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.centumos.kit.ButtonRole
import org.centumos.kit.Pictures
import org.centumos.kit.Rows
import org.centumos.kit.Tabs
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.heading
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.util.concurrent.Executors

/** The list that the large view pages through. Both pages live in one process. */
object Shown { var items: List<Item> = emptyList() }

class GalleryActivity : Activity() {
    private val library by lazy { Library(this) }
    private val actions by lazy { Actions(this, library) }
    private val pictures = Pictures(40, 3)
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var items: List<Item> = emptyList()
    private var albums: List<Album> = emptyList()
    private var album: Long? = null
    private lateinit var tabs: Tabs
    private lateinit var feed: Grid
    private lateinit var inside: Grid
    private lateinit var picked: LinearLayout
    private lateinit var count: TextView
    private lateinit var albumGrid: GridView
    private lateinit var albumPage: View
    private lateinit var albumTitle: TextView
    private lateinit var empty: TextView
    private var tidy: LinearLayout? = null

    private val watcher = object : ContentObserver(main) {
        override fun onChange(self: Boolean) {
            main.removeCallbacks(again)
            main.postDelayed(again, 400)
        }
    }
    private val again = Runnable { load() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        tabs = Tabs(this, listOf(
            Tabs.Page(R.string.pictures, R.drawable.ic_picture) { feedPage() }, Tabs.Page(R.string.albums, R.drawable.ic_albums) { albumsPage() }, Tabs.Page(R.string.tidy, R.drawable.ic_broom) { tidyPage() },
        )) { bar() }
        tabs.root.addView(pickedBar(), 1, wide().apply { setMargins(dp(12), dp(4), dp(12), 0) })
        show(tabs.root)
        tabs.go(0)
        tabs.go(state?.getInt("tab") ?: 0)
        if (!allowed()) requestPermissions(arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.ACCESS_MEDIA_LOCATION), 1)
        contentResolver.registerContentObserver(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), true, watcher)
        load()
    }

    private fun allowed() = checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) = load()

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tabs.now)
    }

    private fun load() {
        if (isDestroyed) return
        worker.execute {
            val found = runCatching { library.items() }.getOrDefault(emptyList())
            main.post {
                items = found
                albums = Library.albums(found)
                fill()
            }
        }
    }

    private fun fill() {
        feed.fill()
        empty.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        empty.setText(if (allowed()) R.string.empty else R.string.no_permission)
        if (tabs.page(1) != null) {
            (albumGrid.adapter as BaseAdapter).notifyDataSetChanged()
            if (album != null && albums.none { it.id == album }) openAlbum(null) else inside.fill()
        }
        tidy?.let(::fillTidy)
        bar()
    }

    private fun open(list: List<Item>, item: Item) {
        Shown.items = list
        startActivity(Intent(this, ViewActivity::class.java).putExtra("id", item.id))
    }

    // The pages

    private fun feedPage(): View {
        val page = FrameLayout(this)
        feed = Grid(this, library, pictures, { open(feed.everything(), it) }, ::bar)
        feed.build = { columns -> library.hidden().let { hidden -> Days.lines(items.filter { it.folder !in hidden }, columns) } }
        page.addView(feed, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        empty = text("", 16f, R.color.muted).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(dp(40), 0, dp(40), 0) }
        page.addView(empty, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        return page
    }

    private fun albumsPage(): View {
        val page = FrameLayout(this)
        albumGrid = GridView(this).apply {
            numColumns = 2
            horizontalSpacing = dp(12)
            verticalSpacing = dp(14)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            clipToPadding = false
            setSelector(android.R.color.transparent)
            isVerticalScrollBarEnabled = false
            adapter = albumAdapter
        }
        page.addView(albumGrid)
        val inner = column().apply { visibility = View.GONE }
        albumTitle = heading("").apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(56), 0, dp(56), 0) }
        inner.addView(albumTitle, wide())
        inside = Grid(this, library, pictures, { open(inside.everything(), it) }, ::bar)
        inside.build = { columns -> Days.plain(albums.find { it.id == album }?.items.orEmpty(), columns) }
        inner.addView(inside, wide(0).apply { weight = 1f })
        albumPage = inner
        page.addView(inner)
        return page
    }

    private val albumAdapter = object : BaseAdapter() {
        override fun getCount() = albums.size
        override fun getItem(i: Int) = albums[i]
        override fun getItemId(i: Int) = albums[i].id
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val cell = old as? LinearLayout ?: column().apply {
                background = pressable(getColor(R.color.page), 22)
                accessibilityDelegate = ButtonRole
                val picture = object : ImageView(this@GalleryActivity) { override fun onMeasure(w: Int, h: Int) = MeasureSpec.getSize(w).let { setMeasuredDimension(it, it * 4 / 5) } }
                addView(picture.apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(getColor(R.color.track), 22); clipToOutline = true }, wide())
                addView(text("", 15f, bold = true).apply { isSingleLine = true; ellipsize = android.text.TextUtils.TruncateAt.END; setPadding(dp(6), dp(8), dp(6), 0) })
                addView(text("", 13f, R.color.muted).apply { setPadding(dp(6), 0, dp(6), dp(4)) })
            }
            val one = albums[i]
            val hidden = one.folder in library.hidden()
            pictures.into(cell.getChildAt(0) as ImageView, "320/${one.items[0].id}/${one.items[0].date}") { library.small(one.items[0], 320) }
            (cell.getChildAt(1) as TextView).text = one.name
            (cell.getChildAt(2) as TextView).text = if (hidden) getString(R.string.not_in_feed, one.items.size) else one.items.size.toString()
            cell.setOnClickListener { openAlbum(one.id) }
            cell.setOnLongClickListener {
                AlertDialog.Builder(this@GalleryActivity).setTitle(one.name).setItems(arrayOf(getString(if (hidden) R.string.into_feed else R.string.out_of_feed), getString(R.string.send_all))) { _, k ->
                    if (k == 0) { library.hide(one.folder, !hidden); fill() } else actions.send(one.items)
                }.show()
                true
            }
            return cell
        }
    }

    private fun openAlbum(id: Long?) {
        album = id
        inside.chosen.clear()
        albumTitle.text = albums.find { it.id == id }?.name.orEmpty()
        albumPage.visibility = if (id == null) View.GONE else View.VISIBLE
        albumGrid.visibility = if (id == null) View.VISIBLE else View.GONE
        inside.fill()
        inside.setSelection(0)
        bar()
    }

    private fun tidyPage(): View {
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(20)) }
        tidy = page
        fillTidy(page)
        return ScrollView(this).apply { addView(page) }
    }

    private fun fillTidy(page: LinearLayout) {
        page.removeAllViews()
        page.addView(heading(getString(R.string.tidy)), wide())
        val films = items.filter { it.film }
        page.addView(text(getString(R.string.library_size, items.size - films.size, films.size, actions.size(items)), 14f, R.color.muted).apply { gravity = Gravity.CENTER }, wide())
        fun pile(kind: String) = startActivity(Intent(this, PileActivity::class.java).putExtra("kind", kind))
        Rows(this, library.settings) { fill() }.apply {
            card {
                action(getString(R.string.alike), getString(R.string.alike_note)) { pile(PileActivity.ALIKE) }
                val large = PileActivity.large(items)
                action(getString(R.string.large), getString(R.string.pile_size, large.size, actions.size(large))) { pile(PileActivity.LARGE) }
                val old = PileActivity.oldScreens(items)
                action(getString(R.string.screens), getString(R.string.pile_size, old.size, actions.size(old))) { pile(PileActivity.SCREENS) }
                action(getString(R.string.trash), getString(R.string.trash_note)) { pile(PileActivity.TRASH) }
            }
            if (!MediaStore.canManageMedia(this@GalleryActivity)) card {
                action(getString(R.string.without_asking), getString(R.string.without_asking_note)) {
                    startActivity(Intent(android.provider.Settings.ACTION_REQUEST_MANAGE_MEDIA, android.net.Uri.parse("package:$packageName")))
                }
            }
            into(page)
        }
    }

    // What can be done with the chosen ones

    private val grid: Grid? get() = if (tabs.now == 0) feed else if (tabs.now == 1 && album != null) inside else null

    private fun pickedBar(): View {
        picked = column().apply { background = shape(getColor(R.color.card), 24); visibility = View.GONE }
        count = text("", 14f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
        picked.addView(count, wide())
        val row = line()
        fun add(picture: Int, title: Int, act: (List<Item>) -> Unit) = row.addView(icon(picture, title) { grid?.chosen?.values?.toList()?.takeIf { it.isNotEmpty() }?.let(act) }, LinearLayout.LayoutParams(0, dp(52), 1f))
        add(R.drawable.ic_send, R.string.send) { actions.send(it) }
        add(R.drawable.ic_heart, R.string.love) { all -> actions.love(all, all.any { !it.loved }) { grid?.clear() } }
        add(R.drawable.ic_trash, R.string.delete) { actions.trash(it) { grid?.clear() } }
        add(R.drawable.ic_more, R.string.more, ::more)
        add(R.drawable.ic_close, R.string.cancel) { grid?.clear() }
        picked.addView(row, wide())
        return picked
    }

    private fun more(all: List<Item>) {
        val names = listOf(R.string.choose_all, R.string.move, R.string.send_bare, R.string.pdf)
        AlertDialog.Builder(this).setItems(names.map(::getString).toTypedArray()) { _, i ->
            when (names[i]) {
                R.string.choose_all -> grid?.chooseAll()
                R.string.move -> actions.chooseAlbum(albums) { folder -> actions.move(all, folder) { grid?.clear(); load() } }
                R.string.send_bare -> actions.sendBare(all)
                R.string.pdf -> actions.pdf(all)
            }
        }.show()
    }

    private fun bar() {
        if (!::picked.isInitialized) return
        val chosen = grid?.chosen.orEmpty()
        picked.visibility = if (chosen.isEmpty()) View.GONE else View.VISIBLE
        count.text = getString(R.string.chosen, chosen.size, actions.size(chosen.values))
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        when {
            !grid?.chosen.isNullOrEmpty() -> grid!!.clear()
            tabs.now == 1 && album != null -> openAlbum(null)
            tabs.now != 0 -> tabs.go(0)
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        actions.result(code, result)
        load()
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(watcher)
        pictures.close()
        worker.shutdown()
        super.onDestroy()
    }
}
