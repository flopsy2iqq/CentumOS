package org.centumos.music

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.Pictures
import org.centumos.kit.Tabs
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.searchField
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide
import java.util.concurrent.Executors

class MusicActivity : Activity() {
    private val player by lazy { Player.of(this) }
    private val library get() = player.library
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val pictures = Pictures(12)
    private var songs: List<Song> = emptyList()
    private lateinit var tabs: Tabs
    private lateinit var bar: LinearLayout
    private lateinit var barCover: ImageView
    private lateinit var barTitle: TextView
    private lateinit var barArtist: TextView
    private lateinit var barPlay: ImageView
    private lateinit var barPlace: View
    private val pages = ArrayList<ListPage?>(listOf(null, null, null, null, null))

    private val watcher = object : ContentObserver(main) {
        override fun onChange(self: Boolean) {
            main.removeCallbacks(again)
            main.postDelayed(again, 800)
        }
    }
    private val again = Runnable { load() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        tabs = Tabs(this, listOf(
            Tabs.Page(R.string.songs, R.drawable.ic_note) { page(0) }, Tabs.Page(R.string.albums, R.drawable.ic_album) { page(1) }, Tabs.Page(R.string.artists, R.drawable.ic_artist) { page(2) },
            Tabs.Page(R.string.folders, R.drawable.ic_folder) { page(3) }, Tabs.Page(R.string.lists, R.drawable.ic_list) { page(4) },
        ))
        tabs.root.addView(miniBar(), 1, wide().apply { setMargins(dp(12), dp(4), dp(12), 0) })
        show(tabs.root)
        tabs.go(state?.getInt("tab") ?: library.settings.getInt("tab", 0))
        if (checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.POST_NOTIFICATIONS), 1)
        contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, watcher)
        load()
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) = load()

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", tabs.now)
    }

    private fun page(i: Int): View = ListPage(i).also { pages[i] = it; it.fill() }.view

    private fun load() {
        if (isDestroyed) return
        worker.execute {
            val found = runCatching { library.songs() }.getOrDefault(emptyList())
            main.post {
                songs = found
                player.restore(found)
                pages.forEach { it?.fill() }
            }
        }
    }

    // The bar with the song that plays

    private fun miniBar(): View {
        bar = column().apply { background = pressable(getColor(R.color.card), 22); clipToOutline = true; accessibilityDelegate = ButtonRole; setOnClickListener { startActivity(Intent(this@MusicActivity, PlayerActivity::class.java)) } }
        val row = line().apply { setPadding(dp(10), dp(8), dp(6), dp(8)) }
        barCover = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(getColor(R.color.track), 12); clipToOutline = true }
        row.addView(barCover, LinearLayout.LayoutParams(dp(44), dp(44)))
        val words = column().apply { setPadding(dp(12), 0, dp(8), 0) }
        barTitle = text("", 15f, bold = true).one()
        barArtist = text("", 13f, R.color.muted).one()
        words.addView(barTitle)
        words.addView(barArtist)
        row.addView(words, share())
        barPlay = icon(R.drawable.ic_play, R.string.play) { player.toggle() }
        row.addView(barPlay)
        row.addView(icon(R.drawable.ic_next, R.string.next) { player.forward() })
        bar.addView(row, wide())
        barPlace = View(this).apply { setBackgroundColor(getColor(R.color.text)); pivotX = 0f; scaleX = 0f }
        bar.addView(barPlace, wide(dp(2)).apply { setMargins(dp(22), 0, dp(22), 0) })
        return bar
    }

    private val changed: () -> Unit = { bind() }

    private fun bind() {
        val song = player.queue.now
        bar.visibility = if (song == null) View.GONE else View.VISIBLE
        if (song == null) return
        barTitle.text = song.title
        barArtist.text = song.artist
        barPlay.setImageResource(if (player.playing) R.drawable.ic_pause else R.drawable.ic_play)
        barPlay.contentDescription = getString(if (player.playing) R.string.pause else R.string.play)
        pictures.into(barCover, "s${song.id}", R.drawable.ic_note) { library.cover(song, 160) }
        pages.forEach { it?.mark() }
        follow.run()
    }

    private val follow = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            if (player.length > 0) barPlace.scaleX = (player.position.toFloat() / player.length).coerceIn(0f, 1f)
            if (player.playing) main.postDelayed(this, 1000)
        }
    }

    override fun onStart() {
        super.onStart()
        player.listen(changed)
        bind()
        pages.forEach { it?.fill() }
    }

    override fun onStop() {
        player.leave(changed)
        main.removeCallbacks(follow)
        library.settings.edit().putInt("tab", tabs.now).apply()
        super.onStop()
    }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(watcher)
        pictures.close()
        worker.shutdown()
        super.onDestroy()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (pages[tabs.now]?.back() != true) super.onBackPressed()
    }

    // The five pages

    /** One list. Groups open in the same place, and "back" closes them. */
    private inner class ListPage(private val kind: Int) : BaseAdapter() {
        private var group: String? = null
        private var groups: List<Group> = emptyList()
        private var shown: List<Any> = emptyList()
        private var question = ""
        private val title = text("", 28f, bold = true).one().apply { gravity = Gravity.CENTER; isAccessibilityHeading = true; setPadding(dp(56), 0, dp(56), 0) }
        private val note = text("", 13f, R.color.muted).one().apply { gravity = Gravity.CENTER; setPadding(dp(20), 0, dp(20), dp(10)) }
        private val buttons = line().apply { setPadding(dp(16), 0, dp(16), dp(10)) }
        private val empty = text("", 16f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(dp(40), 0, dp(40), 0) }
        private val list = ListView(this@MusicActivity).apply {
            divider = null
            selector = getDrawable(android.R.color.transparent)
            setPadding(dp(12), 0, dp(12), dp(8))
            clipToPadding = false
            isFastScrollEnabled = kind == 0
        }
        val view: View

        init {
            val page = column()
            val head = FrameLayout(this@MusicActivity)
            head.addView(title, FrameLayout.LayoutParams(MATCH_PARENT, dp(60)))
            head.addView(icon(R.drawable.ic_gear, R.string.settings, R.color.muted) { startActivity(Intent(this@MusicActivity, SettingsActivity::class.java)) },
                FrameLayout.LayoutParams(dp(48), dp(48), Gravity.END or Gravity.CENTER_VERTICAL).apply { marginEnd = dp(8) })
            page.addView(head, wide())
            page.addView(note, wide())
            page.addView(buttons, wide())
            buttons.addView(button(R.string.play) { start(0, mix = false) }, share())
            buttons.addView(button(R.string.mix) { start(0, mix = true) }, share(dp(10)))
            val middle = FrameLayout(this@MusicActivity)
            middle.addView(list)
            middle.addView(empty, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            page.addView(middle, wide(0).apply { weight = 1f })
            page.addView(searchField(R.string.search) { question = it; filter() }, wide().apply { setMargins(dp(12), dp(4), dp(12), dp(2)) })
            view = page
            list.adapter = this
        }

        private val here: Group? get() = groups.find { it.key == group }

        fun fill() {
            groups = when (kind) {
                1 -> Library.albums(songs)
                2 -> Library.artists(songs)
                3 -> Library.folders(songs)
                4 -> {
                    val known = songs.associateBy { it.id }
                    val loved = library.loved
                    listOf(
                        Group("loved", getString(R.string.loved), "", loved.mapNotNull(known::get).asReversed()),
                        Group("new", getString(R.string.fresh), "", songs.sortedByDescending { it.added }.take(100)),
                    ) + library.lists().map { (name, ids) -> Group("list:$name", name, "", ids.mapNotNull(known::get)) }
                }
                else -> emptyList()
            }
            if (group != null && here == null) group = null
            filter()
        }

        private fun filter() {
            val words = question.split(' ').filter { it.isNotBlank() }
            fun good(text: String) = words.all { text.contains(it, true) }
            val inside = if (kind == 0) songs else here?.songs
            shown = inside?.filter { good("${it.title} ${it.artist} ${it.album} ${it.name}") } ?: groups.filter { good("${it.title} ${it.note}") }
            title.text = here?.title ?: getString(listOf(R.string.songs, R.string.albums, R.string.artists, R.string.folders, R.string.lists)[kind])
            note.text = if (inside != null) resources.getQuantityString(R.plurals.songs_long, shown.size, shown.size, long(shown.sumOf { (it as Song).length })) else ""
            note.visibility = if (inside != null && shown.isNotEmpty()) View.VISIBLE else View.GONE
            buttons.visibility = note.visibility
            empty.text = getString(if (checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) R.string.no_permission else if (words.isNotEmpty()) R.string.nothing_found else R.string.empty)
            empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
            notifyDataSetChanged()
        }

        private var marked: Long? = null

        /** Only another song changes the list. A list that is drawn again forgets the finger that is on it. */
        fun mark() {
            val now = player.queue.now?.id
            if (now == marked) return
            marked = now
            notifyDataSetChanged()
        }

        private fun long(time: Long): String {
            val minutes = time / 60_000
            return if (minutes >= 60) getString(R.string.hours_minutes, minutes / 60, minutes % 60) else getString(R.string.minutes, minutes)
        }

        fun back(): Boolean {
            if (group == null) return false
            group = null
            filter()
            return true
        }

        private fun start(at: Int, mix: Boolean?) {
            val all = shown.filterIsInstance<Song>()
            if (all.isEmpty()) return
            if (mix != null && mix != player.queue.shuffle) player.shuffle()
            player.start(all, if (mix == true) all.indices.random() else at)
        }

        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()

        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? LinearLayout ?: line().apply {
                setPadding(dp(8), dp(7), dp(12), dp(7))
                accessibilityDelegate = ButtonRole
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(getColor(R.color.card), 12); clipToOutline = true; imageTintList = null }, LinearLayout.LayoutParams(dp(48), dp(48)))
                addView(column().apply { addView(text("", 16f).one()); addView(text("", 13f, R.color.muted).one()) }, share(dp(14)))
                addView(text("", 13f, R.color.muted).apply { fontFeatureSettings = "tnum"; setPadding(dp(10), 0, 0, 0) })
            }
            val picture = row.getChildAt(0) as ImageView
            val words = row.getChildAt(1) as LinearLayout
            val (first, second) = words.getChildAt(0) as TextView to words.getChildAt(1) as TextView
            val end = row.getChildAt(2) as TextView
            when (val one = shown[i]) {
                is Song -> {
                    val now = player.queue.now?.id == one.id
                    row.background = pressable(if (now) getColor(R.color.card) else Color.TRANSPARENT, 16)
                    first.text = one.title
                    second.text = listOf(one.artist, one.album).filter { it.isNotEmpty() }.joinToString("  ·  ")
                    end.text = PlayerActivity.clock(one.length)
                    pictures.into(picture, "s${one.id}", R.drawable.ic_note) { library.cover(one, 160) }
                    // A song that plays shows its page, one that waits goes on.
                    row.setOnClickListener {
                        if (player.queue.now?.id != one.id) start(i, null)
                        else if (player.playing) startActivity(Intent(this@MusicActivity, PlayerActivity::class.java))
                        else player.play()
                    }
                    row.setOnLongClickListener { options(one); true }
                }
                is Group -> {
                    row.background = pressable(Color.TRANSPARENT, 16)
                    first.text = one.title.ifEmpty { getString(R.string.unknown) }
                    second.text = if (kind == 2 || kind == 4) resources.getQuantityString(R.plurals.songs_count, one.songs.size, one.songs.size) else one.note
                    end.text = if (kind == 1 || kind == 3) one.songs.size.toString() else ""
                    val song = one.songs.firstOrNull()
                    pictures.into(picture, song?.let { "s${it.id}" } ?: "none", R.drawable.ic_list) { song?.let { library.cover(it, 160) } }
                    row.setOnClickListener {
                        group = one.key
                        filter()
                        list.setSelection(0)
                    }
                    row.setOnLongClickListener { options(one); true }
                }
            }
            return row
        }

        private fun options(one: Song) {
            val loved = one.id in library.loved
            val own = group?.takeIf { it.startsWith("list:") }?.removePrefix("list:")
            val names = listOfNotNull(R.string.play_next, R.string.play_last, R.string.to_list, if (loved) R.string.not_love else R.string.love, R.string.send, R.string.from_list.takeIf { own != null }, R.string.delete)
            choose(one.title, names) { name ->
                when (name) {
                    R.string.play_next -> player.change(player.queue.then(listOf(one)))
                    R.string.play_last -> player.change(player.queue.add(listOf(one)))
                    R.string.to_list -> toList(listOf(one))
                    R.string.love, R.string.not_love -> { library.love(one, !loved); fill() }
                    R.string.send -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, one.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
                    R.string.from_list -> { library.saveList(own!!, library.list(own) - one.id); fill() }
                    R.string.delete -> startIntentSenderForResult(MediaStore.createTrashRequest(contentResolver, listOf(one.uri), true).intentSender, 2, null, 0, 0, 0)
                }
            }
        }

        private fun options(one: Group) {
            val own = one.key.startsWith("list:")
            val names = listOfNotNull(R.string.play, R.string.play_next, R.string.play_last, R.string.to_list, R.string.hide.takeIf { kind == 3 }, R.string.delete_list.takeIf { own })
            choose(one.title, names) { name ->
                when (name) {
                    R.string.play -> player.start(one.songs, 0)
                    R.string.play_next -> player.change(player.queue.then(one.songs))
                    R.string.play_last -> player.change(player.queue.add(one.songs))
                    R.string.to_list -> toList(one.songs)
                    R.string.hide -> {
                        library.hide(one.note, true)
                        Toast.makeText(this@MusicActivity, R.string.hidden, Toast.LENGTH_LONG).show()
                        load()
                    }
                    R.string.delete_list -> { library.dropList(one.title); fill() }
                }
            }
        }
    }

    private fun choose(title: String, names: List<Int>, act: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(names.map(::getString).toTypedArray()) { _, i -> act(names[i]) }.show()
    }

    private fun toList(new: List<Song>) {
        val names = library.lists().map { it.first }
        AlertDialog.Builder(this).setTitle(R.string.to_list).setItems((listOf(getString(R.string.new_list)) + names).toTypedArray()) { _, i ->
            if (i > 0) return@setItems put(names[i - 1], new)
            val field = EditText(this).apply { hint = getString(R.string.name); isSingleLine = true }
            val frame = column().apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field, wide()) }
            AlertDialog.Builder(this).setTitle(R.string.new_list).setView(frame).setPositiveButton(R.string.save) { _, _ ->
                field.text.trim().take(60).toString().takeIf { it.isNotEmpty() }?.let { put(it, new) }
            }.show()
        }.show()
    }

    private fun put(name: String, new: List<Song>) {
        library.saveList(name, (library.list(name) + new.map { it.id }).distinct())
        pages[4]?.fill()
    }

    private fun TextView.one() = apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
}
