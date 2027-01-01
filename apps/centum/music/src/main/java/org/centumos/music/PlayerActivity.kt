package org.centumos.music

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.media.audiofx.AudioEffect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.Lines
import org.centumos.kit.Pictures
import org.centumos.kit.Rows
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

/** The song that plays: its cover, its words or what comes next, and the buttons where a thumb reaches them. */
class PlayerActivity : Activity() {
    private val player by lazy { Player.of(this) }
    private val main = Handler(Looper.getMainLooper())
    private val pictures = Pictures(24, 1)
    private lateinit var cover: ImageView
    private lateinit var wordsPage: ScrollView
    private lateinit var words: LinearLayout
    private lateinit var queue: ListView
    private lateinit var title: TextView
    private lateinit var artist: TextView
    private lateinit var lines: Lines
    private lateinit var time: TextView
    private lateinit var whole: TextView
    private lateinit var play: ImageView
    private lateinit var shuffle: ImageView
    private lateinit var repeat: ImageView
    private lateinit var heart: ImageView
    private lateinit var wordsButton: ImageView
    private lateinit var queueButton: ImageView
    private lateinit var sleep: ImageView
    private var timed: List<Pair<Long, String>>? = null
    private var shownWords: String? = null
    private var line = -1
    private var side = COVER

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        side = state?.getInt("side") ?: COVER
        val root = column().apply { setPadding(dp(20), dp(12), dp(20), dp(10)) }
        val stage = FrameLayout(this)
        cover = object : ImageView(this) {
            // A square in any room.
            override fun onMeasure(w: Int, h: Int) = minOf(MeasureSpec.getSize(w), MeasureSpec.getSize(h)).let { setMeasuredDimension(it, it) }
        }.apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = shape(getColor(R.color.card), 28); clipToOutline = true; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO }
        stage.addView(cover, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        words = column().apply { setPadding(0, dp(40), 0, dp(160)) }
        wordsPage = ScrollView(this).apply { addView(words); isVerticalScrollBarEnabled = false; isVerticalFadingEdgeEnabled = true; setFadingEdgeLength(dp(48)) }
        stage.addView(wordsPage)
        queue = ListView(this).apply { divider = null; selector = getDrawable(android.R.color.transparent); adapter = coming }
        stage.addView(queue)
        root.addView(stage, wide(0).apply { weight = 1f })

        val name = line().apply { setPadding(0, dp(16), 0, 0) }
        val both = column()
        title = text("", 22f, bold = true).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.MARQUEE; isSelected = true; marqueeRepeatLimit = 2; isAccessibilityHeading = true }
        artist = text("", 15f, R.color.muted).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END }
        both.addView(title)
        both.addView(artist)
        name.addView(both, share())
        heart = icon(R.drawable.ic_heart, R.string.love) { player.queue.now?.let { player.library.love(it, it.id !in player.library.loved); bind() } }
        name.addView(heart)
        root.addView(name, wide())
        lines = Lines(this).apply { contentDescription = getString(R.string.place); onSeek = { player.seek((it * player.length).toInt()) } }
        root.addView(lines, wide(dp(60), dp(8)))
        val times = line()
        time = text("", 13f, R.color.muted).apply { fontFeatureSettings = "tnum" }
        whole = text("", 13f, R.color.muted).apply { fontFeatureSettings = "tnum"; gravity = Gravity.END }
        times.addView(time, share())
        times.addView(whole, share())
        root.addView(times, wide())

        val buttons = line().apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(10)) }
        shuffle = icon(R.drawable.ic_shuffle, R.string.mix) { player.shuffle() }
        buttons.addView(shuffle)
        buttons.addView(icon(R.drawable.ic_previous, R.string.previous) { player.back() }, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginStart = dp(8) })
        play = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            background = pressable(getColor(R.color.text), 38)
            imageTintList = getColorStateList(R.color.page)
            accessibilityDelegate = ButtonRole
            setOnClickListener { player.toggle() }
        }
        buttons.addView(play, LinearLayout.LayoutParams(dp(76), dp(76)).apply { setMargins(dp(12), 0, dp(12), 0) })
        buttons.addView(icon(R.drawable.ic_next, R.string.next) { player.forward() }, LinearLayout.LayoutParams(dp(56), dp(56)).apply { marginEnd = dp(8) })
        repeat = icon(R.drawable.ic_repeat, R.string.repeat) { player.repeat() }
        buttons.addView(repeat)
        root.addView(buttons, wide())

        val more = line().apply { background = shape(getColor(R.color.card), 24) }
        wordsButton = icon(R.drawable.ic_words, R.string.words) { turn(if (side == WORDS) COVER else WORDS) }
        queueButton = icon(R.drawable.ic_list, R.string.coming) { turn(if (side == COMING) COVER else COMING) }
        sleep = icon(R.drawable.ic_moon, R.string.sleep) { chooseSleep() }
        for (one in listOf(wordsButton, queueButton, sleep, icon(R.drawable.ic_speed, R.string.speed) { chooseSpeed() }, icon(R.drawable.ic_sound, R.string.sound) { openSound() })) more.addView(one, LinearLayout.LayoutParams(0, dp(52), 1f))
        root.addView(more, wide())
        show(root)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("side", side)
    }

    private fun turn(new: Int) {
        side = new
        bind()
    }

    private val changed: () -> Unit = { bind() }

    private fun bind() {
        val song = player.queue.now ?: return finish()
        title.text = song.title
        artist.text = listOf(song.artist, song.album).filter { it.isNotEmpty() }.joinToString("  ·  ")
        lines.song(song.id)
        whole.text = clock(song.length)
        play.setImageResource(if (player.playing) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = getString(if (player.playing) R.string.pause else R.string.play)
        fun lit(view: ImageView, on: Boolean) { view.imageTintList = getColorStateList(if (on) R.color.text else R.color.muted); view.alpha = if (on) 1f else 0.6f; view.isSelected = on }
        lit(shuffle, player.queue.shuffle)
        lit(repeat, player.queue.repeat != Repeat.OFF)
        repeat.setImageResource(if (player.queue.repeat == Repeat.ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        repeat.contentDescription = getString(listOf(R.string.repeat_off, R.string.repeat_all, R.string.repeat_one)[player.queue.repeat.ordinal])
        val loved = song.id in player.library.loved
        heart.setImageResource(if (loved) R.drawable.ic_heart_full else R.drawable.ic_heart)
        heart.contentDescription = getString(if (loved) R.string.not_love else R.string.love)
        lit(sleep, player.sleepAt > 0 || player.sleepAfterSong)
        lit(wordsButton, side == WORDS)
        lit(queueButton, side == COMING)
        cover.visibility = if (side == COVER) View.VISIBLE else View.GONE
        wordsPage.visibility = if (side == WORDS) View.VISIBLE else View.GONE
        queue.visibility = if (side == COMING) View.VISIBLE else View.GONE
        pictures.into(cover, "b${song.id}", R.drawable.ic_cover) { player.library.cover(song, 720) }
        coming.songs = player.queue.coming
        coming.notifyDataSetChanged()
        writeWords()
        follow.run()
    }

    private fun writeWords() {
        val now = player.tags.words.orEmpty()
        if (shownWords == now) return
        shownWords = now
        line = -1
        timed = Tags.timed(now)
        words.removeAllViews()
        wordsPage.scrollTo(0, 0)
        if (now.isEmpty()) return words.addView(text(getString(R.string.no_words), 16f, R.color.muted).apply { gravity = Gravity.CENTER }, wide(top = dp(60)))
        val all = timed
        if (all == null) return words.addView(text(now, 19f).apply { setLineSpacing(0f, 1.35f); setTextIsSelectable(true) }, wide())
        for ((at, one) in all) words.addView(text(one.ifEmpty { "·  ·  ·" }, 22f, R.color.muted, bold = true).apply { setPadding(0, dp(7), 0, dp(7)); setOnClickListener { player.seek(at.toInt()) } }, wide())
    }

    private val follow = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            val at = player.position
            if (player.length > 0) lines.place = (at.toFloat() / player.length).coerceIn(0f, 1f)
            time.text = clock((lines.shown * player.length).toLong())
            if (side == WORDS) timed?.let { all ->
                val new = all.indexOfLast { it.first <= at + 200 }
                if (new != line) {
                    (words.getChildAt(line) as? TextView)?.setTextColor(getColor(R.color.muted))
                    (words.getChildAt(new) as? TextView)?.let { it.setTextColor(getColor(R.color.text)); wordsPage.smoothScrollTo(0, it.top - wordsPage.height / 3) }
                    line = new
                }
            }
            if (player.playing) main.postDelayed(this, 250)
        }
    }

    private val coming = object : BaseAdapter() {
        var songs: List<Song> = emptyList()
        override fun getCount() = songs.size
        override fun getItem(i: Int) = songs[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
            val row = old as? LinearLayout ?: line().apply {
                background = pressable(Color.TRANSPARENT, 16)
                setPadding(dp(8), dp(6), 0, dp(6))
                accessibilityDelegate = ButtonRole
                addView(column().apply {
                    addView(text("", 16f).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
                    addView(text("", 13f, R.color.muted).apply { isSingleLine = true; ellipsize = TextUtils.TruncateAt.END })
                }, share())
                addView(icon(R.drawable.ic_up, R.string.up, R.color.muted) { })
                addView(icon(R.drawable.ic_close, R.string.from_queue, R.color.muted) { })
            }
            val song = songs[i]
            (row.getChildAt(0) as LinearLayout).let { (it.getChildAt(0) as TextView).text = song.title; (it.getChildAt(1) as TextView).text = song.artist }
            row.setOnClickListener { player.change(player.queue.copy(at = player.queue.at + 1 + i)); player.play() }
            row.getChildAt(1).setOnClickListener { player.change(player.queue.move(i, 0)) }
            row.getChildAt(2).setOnClickListener { player.change(player.queue.without(i)) }
            return row
        }
    }

    private fun chooseSleep() {
        val times = listOf(10, 20, 30, 45, 60, 90)
        val left = player.sleepAt - System.currentTimeMillis()
        val names = times.map { getString(R.string.minutes, it.toLong()) } + getString(R.string.after_song) + getString(R.string.no_sleep)
        AlertDialog.Builder(this).setTitle(if (left > 0) getString(R.string.sleeps_in, left / 60_000 + 1) else getString(R.string.sleep)).setItems(names.toTypedArray()) { _, i ->
            player.sleep(times.getOrElse(i) { 0 }, afterSong = i == times.size)
        }.show()
    }

    private fun chooseSpeed() {
        val speeds = listOf(0.5f, 0.75f, 0.9f, 1f, 1.1f, 1.25f, 1.5f, 2f)
        AlertDialog.Builder(this).setTitle(R.string.speed).setSingleChoiceItems(speeds.map { "$it ×" }.toTypedArray(), speeds.indexOf(player.speed)) { dialog, i ->
            player.speed(speeds[i])
            dialog.dismiss()
        }.show()
    }

    private fun openSound() {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL).putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName), 1)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.no_sound, Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        super.onStart()
        player.listen(changed)
        bind()
    }

    override fun onStop() {
        player.leave(changed)
        main.removeCallbacks(follow)
        super.onStop()
    }

    override fun onDestroy() {
        pictures.close()
        super.onDestroy()
    }

    companion object {
        private const val COVER = 0
        private const val WORDS = 1
        private const val COMING = 2

        fun clock(time: Long): String {
            val seconds = time / 1000
            return if (seconds >= 3600) "%d:%02d:%02d".format(seconds / 3600, seconds / 60 % 60, seconds % 60) else "%d:%02d".format(seconds / 60, seconds % 60)
        }
    }
}

class SettingsActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val library = Player.of(this).library
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
        page.addView(heading(getString(R.string.settings)), wide())
        Rows(this, library.settings) { Player.of(this).loudnessChanged() }.apply {
            card {
                toggle("even", false, R.string.even, R.string.even_note)
                choice("short", 30, R.string.short_songs, listOf(0 to getString(R.string.all), 10 to "10", 30 to "30", 60 to "60"), R.string.short_note)
            }
            val hidden = library.hidden().sorted()
            if (hidden.isNotEmpty()) card(R.string.hidden_folders) {
                for (folder in hidden) action(folder, getString(R.string.show_again)) { library.hide(folder, false); recreate() }
            }
            into(page)
        }
        show(ScrollView(this).apply { addView(page) })
    }
}
