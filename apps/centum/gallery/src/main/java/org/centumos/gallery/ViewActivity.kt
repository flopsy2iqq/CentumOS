package org.centumos.gallery

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.text.format.DateUtils
import android.text.format.Formatter
import android.util.Log
import android.view.Gravity
import android.view.Surface
import android.view.TextureView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import org.centumos.kit.ButtonRole
import org.centumos.kit.Lines
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.icon
import org.centumos.kit.line
import org.centumos.kit.pressable
import org.centumos.kit.share
import org.centumos.kit.text
import org.centumos.kit.wide
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** One picture or film on the whole screen. A finger goes to the next one, and a push down goes back. */
class ViewActivity : Activity() {
    private val library by lazy { Library(this) }
    private val actions by lazy { Actions(this, library) }
    private val worker = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private var items: MutableList<Item> = mutableListOf()
    private lateinit var pager: Pager
    private lateinit var head: TextView
    private lateinit var foot: LinearLayout
    private lateinit var heart: ImageView
    private lateinit var tools: LinearLayout
    private var bars = true
    private val item: Item? get() = items.getOrNull(pager.now)

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        val root = FrameLayout(this)
        pager = Pager(this, ::make) { (it.tag as? Film)?.close() }
        pager.setBackgroundColor(Color.BLACK)
        pager.onPage = ::turned
        pager.onDown = ::finish
        pager.busy = { page, way -> ((page as FrameLayout).getChildAt(0) as? Zoomer)?.run { if (way == 0f) zoomed else canMove(way) } ?: false }
        root.addView(pager, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))

        head = text("", 14f).apply { setTextColor(-1); gravity = Gravity.CENTER; setPadding(dp(56), dp(10), dp(56), dp(28)); setBackgroundResource(R.drawable.shade_top) }
        root.addView(head, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP))
        foot = column().apply { setBackgroundResource(R.drawable.shade_bottom); setPadding(dp(12), dp(28), dp(12), dp(8)) }
        tools = line()
        fun add(picture: Int, title: Int, act: (Item) -> Unit) = icon(picture, title, R.color.silver) { item?.let(act) }.also { tools.addView(it, LinearLayout.LayoutParams(0, dp(56), 1f)) }
        add(R.drawable.ic_send, R.string.send) { actions.send(listOf(it)) }
        add(R.drawable.ic_edit, R.string.edit, ::edit)
        heart = add(R.drawable.ic_heart, R.string.love) { one -> actions.love(listOf(one), !one.loved) { items[pager.now] = one.copy(loved = !one.loved); turned(pager.now) } }
        add(R.drawable.ic_info, R.string.about, ::about)
        add(R.drawable.ic_trash, R.string.delete) { one -> actions.trash(listOf(one)) { gone() } }
        add(R.drawable.ic_more, R.string.more, ::more)
        foot.addView(tools, wide())
        root.addView(foot, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        root.setOnApplyWindowInsetsListener { _, insets ->
            val edge = insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            head.setPadding(dp(56) + edge.left, dp(10) + edge.top, dp(56) + edge.right, dp(28))
            foot.setPadding(dp(12) + edge.left, dp(28), dp(12) + edge.right, dp(8) + edge.bottom)
            insets
        }
        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(0, WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        window.insetsController?.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

        val id = state?.getLong("id") ?: intent.getLongExtra("id", -1)
        val uri = intent.data
        if (uri == null && Shown.items.any { it.id == id }) {
            items = Shown.items.toMutableList()
            pager.go(items.indexOfFirst { it.id == id })
        } else worker.execute {
            // Another app shows a picture, or the phone ended this app meanwhile.
            val all = runCatching { library.items() }.getOrDefault(emptyList())
            val wanted = if (uri == null) id else if (uri.authority == MediaStore.AUTHORITY) uri.lastPathSegment?.toLongOrNull() ?: -1 else -1
            val one = all.find { it.id == wanted }
            val list = if (one != null) all.filter { it.album == one.album } else listOfNotNull(uri?.let(::foreign))
            main.post { if (list.isEmpty()) finish() else { items = list.toMutableList(); pager.go(if (one == null) 0 else list.indexOf(one)) } }
        }
    }

    private fun foreign(uri: Uri): Item {
        val type = intent.type ?: contentResolver.getType(uri).orEmpty()
        val (name, size) = runCatching { contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { if (it.moveToFirst()) it.getString(0).orEmpty() to it.getLong(1) else null } }.getOrNull() ?: ("" to 0L)
        return Item(-1, type.startsWith("video/"), name, 0, "", "", 0, 0, 0, size, 0, false, type, uri)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        item?.let { out.putLong("id", it.id) }
    }

    // The pages

    private fun make(i: Int): View? {
        val one = items.getOrNull(i) ?: return null
        val page = FrameLayout(this)
        if (one.film) {
            page.tag = Film(one, page)
            return page
        }
        val picture = Zoomer(this).apply { contentDescription = one.name; onTap = { turn(!bars) } }
        page.addView(picture, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        load(picture, one)
        return page
    }

    private fun load(view: Zoomer, one: Item) {
        val side = resources.displayMetrics.run { maxOf(widthPixels, heightPixels) }
        worker.execute {
            if (isDestroyed) return@execute
            val small = if (one.other == null) runCatching { library.small(one, 320) }.getOrNull() else null
            if (small != null) main.post { view.show(small) }
            val sharp = runCatching { actions.decode(one.uri, side) }.onFailure { Log.w("CentumGallery", "A picture does not open", it) }.getOrNull() ?: return@execute
            main.post { view.show(sharp) }
        }
        var asked = false
        view.onClose = {
            if (!asked) {
                asked = true
                worker.execute { runCatching { actions.decode(one.uri, 8000) }.getOrNull()?.let { full -> main.post { if (view.isAttachedToWindow) view.show(full) } } }
            }
        }
    }

    private fun turned(i: Int) {
        for (k in listOf(i - 1, i + 1)) { (pager.page(k)?.tag as? Film)?.pause(); ((pager.page(k) as? FrameLayout)?.getChildAt(0) as? Zoomer)?.reset() }
        val one = item ?: return
        head.text = if (one.date == 0L) one.name else DateUtils.formatDateTime(this, one.date, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_WEEKDAY)
        heart.setImageResource(if (one.loved) R.drawable.ic_heart_full else R.drawable.ic_heart)
        heart.contentDescription = getString(if (one.loved) R.string.not_love else R.string.love)
        // A picture of another app can only be looked at, sent and edited as a copy.
        for (k in listOf(2, 4)) tools.getChildAt(k).visibility = if (one.other == null) View.VISIBLE else View.GONE
        (pager.page(i)?.tag as? Film)?.bind()
    }

    private fun turn(on: Boolean) {
        bars = on
        for (one in listOf(head, foot)) one.animate().alpha(if (on) 1f else 0f).setDuration(180).withStartAction { if (on) one.visibility = View.VISIBLE }.withEndAction { if (!on) one.visibility = View.GONE }
        window.insetsController?.run { if (on) show(WindowInsets.Type.systemBars()) else hide(WindowInsets.Type.systemBars()) }
        (pager.page()?.tag as? Film)?.bind()
    }

    private fun gone() {
        val at = pager.now
        items.removeAt(at)
        Shown.items = items.toList()
        if (items.isEmpty()) finish() else pager.again(at.coerceAtMost(items.size - 1))
    }

    // What can be done

    private fun edit(one: Item) {
        if (one.film) {
            val film = pager.page()?.tag as? Film ?: return
            val names = listOf(R.string.cut_from, R.string.cut_to, R.string.frame, R.string.without_sound)
            AlertDialog.Builder(this).setTitle(getString(R.string.film_at, Cell.clock(film.at.toLong()))).setItems(names.map(::getString).toTypedArray()) { _, i ->
                when (names[i]) {
                    R.string.cut_from -> cut(one, film.at.toLong(), Long.MAX_VALUE / 2000, false)
                    R.string.cut_to -> cut(one, 0, film.at.toLong(), false)
                    R.string.without_sound -> cut(one, 0, Long.MAX_VALUE / 2000, true)
                    R.string.frame -> frame(one, film.at.toLong())
                }
            }.show()
        } else startActivity(Intent(this, EditActivity::class.java).setData(one.uri).putExtra("name", one.name).putExtra("date", one.date))
    }

    private fun cut(one: Item, from: Long, to: Long, silent: Boolean) {
        actions.say(R.string.cutting)
        thread(name = "cut") {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, one.name.substringBeforeLast('.') + "-" + getString(R.string.part) + ".mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, one.folder.ifEmpty { Environment.DIRECTORY_MOVIES + "/" })
                put(MediaStore.MediaColumns.DATE_TAKEN, one.date + from)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val out = runCatching { contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!! }.getOrNull()
            val good = out != null && runCatching { contentResolver.openFileDescriptor(out, "rw")!!.use { Cutter.cut(this, one.uri, it, from, to, silent, one.date + from) } }.onFailure { Log.w("CentumGallery", "The film was not cut", it) }.isSuccess
            if (good) contentResolver.update(out!!, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) else if (out != null) contentResolver.delete(out, null, null)
            main.post { actions.say(if (good) R.string.part_saved else R.string.not_saved) }
        }
    }

    private fun frame(one: Item, at: Long) = thread(name = "frame") {
        val good = runCatching {
            val picture = MediaMetadataRetriever().use { it.setDataSource(this, one.uri); it.getFrameAtTime(at * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!! }
            EditActivity.save(this, picture, one.name.substringBeforeLast('.') + "-" + at, one.date + at, null)
        }.isSuccess
        main.post { actions.say(if (good) R.string.frame_saved else R.string.not_saved) }
    }

    private fun more(one: Item) {
        val names = listOfNotNull(R.string.send_bare.takeIf { !one.film }, R.string.use_as.takeIf { !one.film }, R.string.open_with, R.string.pdf.takeIf { !one.film }, R.string.faster.takeIf { one.film })
        AlertDialog.Builder(this).setItems(names.map(::getString).toTypedArray()) { _, i ->
            when (names[i]) {
                R.string.send_bare -> actions.sendBare(listOf(one))
                R.string.use_as -> actions.open(Intent(Intent.ACTION_ATTACH_DATA).setDataAndType(one.uri, "image/*").putExtra("mimeType", "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                R.string.open_with -> actions.open(Intent(Intent.ACTION_VIEW).setDataAndType(one.uri, one.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                R.string.pdf -> actions.pdf(listOf(one))
                R.string.faster -> (pager.page()?.tag as? Film)?.chooseSpeed()
            }
        }.show()
    }

    private fun about(one: Item) {
        worker.execute {
            val lines = ArrayList<String>()
            lines += one.name
            if (one.folder.isNotEmpty()) lines += one.folder
            lines += listOfNotNull("${one.width} × ${one.height}".takeIf { one.width > 0 }, Formatter.formatShortFileSize(this, one.size), Cell.clock(one.length).takeIf { one.film }).joinToString("   ")
            var place: FloatArray? = null
            if (!one.film) runCatching {
                // Android hides the place unless the original is asked for.
                val uri = if (one.other == null) MediaStore.setRequireOriginal(one.uri) else one.uri
                contentResolver.openInputStream(uri)!!.use { stream ->
                    val notes = ExifInterface(stream)
                    notes.getAttribute(ExifInterface.TAG_MODEL)?.let { lines += it.trim() }
                    val time = notes.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
                    lines += listOfNotNull(
                        notes.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0).takeIf { it > 0 }?.let { "f/%.1f".format(it) },
                        time.takeIf { it > 0 }?.let { if (it >= 0.4) getString(R.string.seconds, "%.1f".format(it)) else getString(R.string.seconds, "1/" + Math.round(1 / it)) },
                        notes.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS)?.let { "ISO $it" },
                        notes.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0).takeIf { it > 0 }?.let { getString(R.string.millimetres, "%.1f".format(it)) },
                    ).joinToString("   ")
                    place = FloatArray(2).takeIf(notes::getLatLong)
                }
            }.onFailure { Log.i("CentumGallery", "This file has no notes of a camera", it) }
            main.post {
                if (isDestroyed) return@post
                AlertDialog.Builder(this).setTitle(R.string.about).setMessage(lines.filter { it.isNotBlank() }.joinToString("\n\n")).apply {
                    place?.let { (x, y) -> setPositiveButton(R.string.on_map) { _, _ -> actions.open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$x,$y?q=$x,$y"))) } }
                }.show()
            }
        }
    }

    // Films

    inner class Film(private val one: Item, page: FrameLayout) : TextureView.SurfaceTextureListener {
        private val picture = ImageView(this@ViewActivity)
        private val screen = TextureView(this@ViewActivity)
        private val play = ImageView(this@ViewActivity)
        private val bar = line()
        private val lines = Lines(this@ViewActivity, -1)
        private val time = text("", 13f).apply { setTextColor(-1); fontFeatureSettings = "tnum" }
        private val sound: ImageView
        private var player: MediaPlayer? = null
        private var surface: Surface? = null
        private var ready = false
        private var wanted = false
        private var muted = false
        private var speed = 1f
        private var length = one.length

        val at: Int get() = if (ready) player!!.currentPosition else 0

        // Stands before the start below, which already uses it.
        private val follow = object : Runnable {
            override fun run() {
                main.removeCallbacks(this)
                lines.place = (at.toFloat() / length.coerceAtLeast(1)).coerceIn(0f, 1f)
                time.text = Cell.clock(at.toLong()) + " / " + Cell.clock(length)
                if (ready && player!!.isPlaying && bars) main.postDelayed(this, 200)
            }
        }

        init {
            screen.surfaceTextureListener = this
            page.addView(screen, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
            page.addView(picture, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            page.setOnClickListener { if (ready && player!!.isPlaying || !bars) turn(!bars) else toggle() }
            play.apply {
                scaleType = ImageView.ScaleType.CENTER
                imageTintList = getColorStateList(R.color.silver)
                background = pressable(0x80101114.toInt(), 38)
                accessibilityDelegate = ButtonRole
                setOnClickListener { toggle() }
            }
            page.addView(play, FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER))
            sound = icon(R.drawable.ic_sound, R.string.sound, R.color.silver) { mute() }
            bar.addView(time, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            bar.addView(lines.apply { contentDescription = getString(R.string.place); onSeek = { part -> if (ready) player!!.seekTo((part * length).toLong(), MediaPlayer.SEEK_CLOSEST); follow.run() } }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(10), 0, dp(6), 0) })
            bar.addView(sound)
            bar.setPadding(dp(20), 0, dp(8), 0)
            page.addView(bar, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = dp(118) })
            worker.execute { if (!isDestroyed) runCatching { if (one.other == null) contentResolver.loadThumbnail(one.uri, android.util.Size(1024, 1024), null) else MediaMetadataRetriever().use { it.setDataSource(this@ViewActivity, one.uri); it.getFrameAtTime(0) } }.getOrNull()?.let { main.post { picture.setImageBitmap(it) } } }
            bind()
        }

        private fun toggle() {
            val now = player
            if (now == null) {
                wanted = true
                open()
            } else if (ready) { if (now.isPlaying) pause() else start() }
            bind()
        }

        private fun open() {
            val to = surface ?: return
            try {
                player = MediaPlayer().apply {
                    setSurface(to)
                    setOnPreparedListener {
                        ready = true
                        length = it.duration.toLong().coerceAtLeast(1)
                        if (muted) it.setVolume(0f, 0f)
                        fit(it.videoWidth, it.videoHeight)
                        // The player has a start of its own, which would leave the button and the time behind.
                        if (wanted) this@Film.start()
                    }
                    setOnInfoListener { _, what, _ -> if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) picture.visibility = View.GONE; false }
                    setOnCompletionListener { it.seekTo(0); window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); turn(true) }
                    setOnErrorListener { _, what, extra -> Log.w("CentumGallery", "A film does not play: $what, $extra"); actions.say(R.string.not_played); close(); true }
                    setDataSource(this@ViewActivity, one.uri)
                    prepareAsync()
                }
            } catch (e: Exception) {
                Log.w("CentumGallery", "A film does not open", e)
                actions.say(R.string.not_played)
                close()
            }
        }

        private fun fit(w: Int, h: Int) {
            if (w == 0 || h == 0) return
            val part = minOf(pager.width.toFloat() / w, pager.height.toFloat() / h)
            screen.layoutParams = FrameLayout.LayoutParams((w * part).toInt(), (h * part).toInt(), Gravity.CENTER)
        }

        private fun start() {
            player!!.start()
            if (speed != 1f) player!!.playbackParams = player!!.playbackParams.setSpeed(speed)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (bars) main.postDelayed({ if (ready && player?.isPlaying == true && bars && !isDestroyed && item == one) turn(false) }, 1800)
            bind()
        }

        fun pause() {
            wanted = false
            if (ready && player!!.isPlaying) {
                player!!.pause()
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            bind()
        }

        private fun mute() {
            muted = !muted
            val volume = if (muted) 0f else 1f
            player?.takeIf { ready }?.setVolume(volume, volume)
            bind()
        }

        fun chooseSpeed() {
            val all = listOf(0.25f, 0.5f, 1f, 1.5f, 2f)
            AlertDialog.Builder(this@ViewActivity).setTitle(R.string.faster).setSingleChoiceItems(all.map { "$it ×" }.toTypedArray(), all.indexOf(speed)) { dialog, i ->
                speed = all[i]
                if (ready && player!!.isPlaying) player!!.playbackParams = player!!.playbackParams.setSpeed(speed)
                dialog.dismiss()
            }.show()
        }

        fun bind() {
            val running = ready && player!!.isPlaying
            play.setImageResource(if (running) R.drawable.ic_pause else R.drawable.ic_play)
            play.contentDescription = getString(if (running) R.string.pause else R.string.play)
            play.visibility = if (bars || !running) View.VISIBLE else View.GONE
            bar.visibility = if (bars) View.VISIBLE else View.GONE
            sound.alpha = if (muted) 0.4f else 1f
            sound.contentDescription = getString(if (muted) R.string.sound_on else R.string.sound_off)
            lines.song(one.id)
            follow.run()
        }

        fun close() {
            main.removeCallbacks(follow)
            ready = false
            player?.release()
            player = null
            picture.visibility = View.VISIBLE
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, w: Int, h: Int) {
            surface = Surface(texture)
            if (player != null) player!!.setSurface(surface) else if (wanted) open()
        }

        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, w: Int, h: Int) = Unit
        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
            player?.setSurface(null)
            surface?.release()
            surface = null
            return true
        }
    }

    override fun onPause() {
        (pager.page()?.tag as? Film)?.pause()
        super.onPause()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) = actions.result(code, result)

    override fun onDestroy() {
        for (i in pager.now - 1..pager.now + 1) (pager.page(i)?.tag as? Film)?.close()
        worker.shutdown()
        super.onDestroy()
    }
}
