package org.centumos.recorder

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.format.DateUtils
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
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
import java.util.concurrent.Executors

/** Plays one recording, marks places in it and cuts parts out. */
class PlayerActivity : Activity() {
    private val library by lazy { Library(this) }
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var recording: Recording? = null
    private var notes = Notes()
    private var player: MediaPlayer? = null
    private var speed = 1f
    private var from: Long? = null
    private var to: Long? = null
    private lateinit var title: TextView
    private lateinit var about: TextView
    private lateinit var waves: Waves
    private lateinit var clock: TextView
    private lateinit var play: ImageView
    private lateinit var speedButton: TextView
    private lateinit var cutter: LinearLayout
    private lateinit var tools: LinearLayout

    private val focus by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(ATTRIBUTES)
            .setOnAudioFocusChangeListener { if (it < 0) pause() }.build()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column().apply { setPadding(dp(16), 0, dp(16), dp(12)) }
        title = text("", 22f, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 2
            setPadding(dp(8), dp(18), dp(8), 0)
            isAccessibilityHeading = true
        }
        about = text("", 13f, R.color.muted).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, dp(12)) }
        root.addView(title, wide())
        root.addView(about, wide())
        waves = Waves(this).apply {
            background = shape(getColor(R.color.card), 24)
            movable = true
            contentDescription = getString(R.string.place)
            onSeek = { time -> player?.seekTo(time, MediaPlayer.SEEK_CLOSEST); tell(time) }
        }
        root.addView(waves, wide(0).apply { weight = 1f })
        clock = text("0:00", 30f).apply { gravity = Gravity.CENTER; fontFeatureSettings = "tnum"; setPadding(0, dp(14), 0, dp(6)) }
        root.addView(clock, wide())

        val row = line().apply { gravity = Gravity.CENTER }
        row.addView(icon(R.drawable.ic_back, R.string.back) { jump(-10_000) })
        play = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER
            background = pressable(getColor(R.color.text), 36)
            imageTintList = getColorStateList(R.color.page)
            accessibilityDelegate = ButtonRole
            setOnClickListener { if (player?.isPlaying == true) pause() else start() }
        }
        row.addView(play, LinearLayout.LayoutParams(dp(72), dp(72)).apply { setMargins(dp(32), 0, dp(32), 0) })
        row.addView(icon(R.drawable.ic_forward, R.string.forward) { jump(10_000) })
        root.addView(row, wide())

        tools = line()
        speedButton = button(R.string.speed) { nextSpeed() }
        tools.addView(speedButton, share())
        tools.addView(button(R.string.mark) { mark() }, share(dp(8)))
        tools.addView(button(R.string.cut) { cutting(true) }, share(dp(8)))
        root.addView(tools, wide(top = dp(18)))
        cutter = line().apply { visibility = View.GONE }
        cutter.addView(button(R.string.cut_from) { from = waves.time; if ((to ?: Long.MAX_VALUE) <= waves.time) to = null; showCut() }, share())
        cutter.addView(button(R.string.cut_to) { to = waves.time; if ((from ?: 0) >= waves.time) from = null; showCut() }, share(dp(8)))
        cutter.addView(button(R.string.cut_save) { cut() }, share(dp(8)))
        root.addView(cutter, wide(top = dp(18)))

        val last = line()
        last.addView(button(R.string.send) { send() }, share())
        last.addView(button(R.string.rename) { rename() }, share(dp(8)))
        last.addView(button(R.string.delete) { delete() }, share(dp(8)))
        root.addView(last, wide(top = dp(8)))
        show(root)
        load()
    }

    private fun load() {
        val uri = intent.data ?: return finish()
        worker.execute {
            val found = library.find(uri)
            val known = library.notes(uri)
            main.post {
                if (found == null) return@post finish()
                recording = found
                title.text = found.title
                about.text = listOf(
                    DateUtils.formatDateTime(this, found.date, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME),
                    found.name.substringAfterLast('.').uppercase(), Formatter.formatShortFileSize(this, found.size),
                ).joinToString("  ·  ")
                prepare(uri)
                if (known != null) shape(known)
            }
            if (known == null || known.levels.isEmpty()) {
                val levels = runCatching { Cutter(this).shape(uri) }.getOrDefault(ByteArray(0))
                val whole = Notes(levels, known?.marks.orEmpty())
                library.save(uri, whole)
                main.post { shape(whole) }
            }
        }
    }

    private fun shape(new: Notes) {
        notes = new
        waves.show(new.levels, new.marks, player?.duration?.toLong())
    }

    private fun prepare(uri: Uri) {
        try {
            player = MediaPlayer().apply {
                setAudioAttributes(ATTRIBUTES)
                setWakeMode(this@PlayerActivity, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(this@PlayerActivity, uri)
                setOnCompletionListener { ended() }
                prepare()
            }
        } catch (e: java.io.IOException) {
            Toast.makeText(this, R.string.broken, Toast.LENGTH_LONG).show()
        }
        tell(0)
        buttons()
    }

    // Playing

    private val follow = object : Runnable {
        override fun run() {
            val now = player ?: return
            if (!now.isPlaying) return
            val time = now.currentPosition.toLong()
            waves.to(time)
            tell(time)
            main.postDelayed(this, 33)
        }
    }

    private fun tell(time: Long) {
        clock.text = getString(R.string.of, RecorderActivity.clock(time), RecorderActivity.clock(player?.duration?.toLong() ?: 0))
    }

    private fun start() {
        val now = player ?: return
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        if (now.currentPosition >= now.duration - 50) now.seekTo(0)
        now.start()
        now.playbackParams = now.playbackParams.setSpeed(speed).setPitch(1f)
        main.post(follow)
        buttons()
    }

    private fun pause() {
        player?.takeIf { it.isPlaying }?.pause()
        audio.abandonAudioFocusRequest(focus)
        buttons()
    }

    private fun ended() {
        audio.abandonAudioFocusRequest(focus)
        val length = player?.duration?.toLong() ?: 0
        waves.to(length)
        tell(length)
        buttons()
    }

    private fun jump(by: Int) {
        val now = player ?: return
        val time = (now.currentPosition + by).coerceIn(0, now.duration)
        now.seekTo(time.toLong(), MediaPlayer.SEEK_CLOSEST)
        waves.to(time.toLong())
        tell(time.toLong())
    }

    private fun nextSpeed() {
        speed = SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.size]
        // Setting the speed of a player that waits would start it.
        player?.takeIf { it.isPlaying }?.let { it.playbackParams = it.playbackParams.setSpeed(speed) }
        buttons()
    }

    private fun buttons() {
        val on = player?.isPlaying == true
        play.setImageResource(if (on) R.drawable.ic_pause else R.drawable.ic_play)
        play.contentDescription = getString(if (on) R.string.pause else R.string.play)
        speedButton.text = getString(R.string.speed_is, if (speed % 1 == 0f) "%.0f".format(speed) else speed.toString())
        window.decorView.keepScreenOn = on
    }

    // Marks and cutting

    private fun mark() {
        val uri = recording?.uri ?: return
        val here = waves.time
        // A second tap at the same place takes the mark away.
        val near = notes.marks.find { kotlin.math.abs(it - here) < 700 }
        val marks = if (near != null) notes.marks - near else (notes.marks + here).sorted()
        shape(notes.copy(marks = marks))
        val saved = notes
        worker.execute { library.save(uri, saved) }
    }

    private fun cutting(on: Boolean) {
        from = null
        to = null
        tools.visibility = if (on) View.GONE else View.VISIBLE
        cutter.visibility = if (on) View.VISIBLE else View.GONE
        showCut()
        if (on) Toast.makeText(this, R.string.cut_how, Toast.LENGTH_LONG).show()
    }

    private fun showCut() = waves.cut(if (from == null && to == null) null else (from ?: 0)..(to ?: Long.MAX_VALUE))

    private fun cut() {
        val now = recording ?: return
        val whole = player?.duration?.toLong() ?: return
        val (start, end) = (from ?: 0) to (to ?: whole)
        if (from == null && to == null) return cutting(false)
        cutting(false)
        worker.execute {
            val done = runCatching { Cutter(this).cut(now, start, end, getString(R.string.part_of, now.title), library) }
            main.post {
                Toast.makeText(this, if (done.isSuccess) getString(R.string.part_saved) else getString(R.string.problem, done.exceptionOrNull()?.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        @Suppress("DEPRECATION")
        if (cutter.visibility == View.VISIBLE) cutting(false) else super.onBackPressed()
    }

    // The file

    private fun send() {
        val now = recording ?: return
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(now.type).putExtra(Intent.EXTRA_STREAM, now.uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null))
    }

    private fun rename() {
        val now = recording ?: return
        val field = EditText(this).apply {
            setText(now.title)
            isSingleLine = true
            selectAll()
        }
        val frame = column().apply { setPadding(dp(20), dp(8), dp(20), 0); addView(field, wide()) }
        AlertDialog.Builder(this).setTitle(R.string.rename).setView(frame).setPositiveButton(R.string.save) { _, _ ->
            val name = field.text.toString()
            worker.execute {
                val done = runCatching { library.rename(now, name) }
                val new = library.find(now.uri)
                main.post {
                    if (done.isFailure) Toast.makeText(this, R.string.name_taken, Toast.LENGTH_LONG).show()
                    if (new != null) {
                        recording = new
                        title.text = new.title
                    }
                }
            }
        }.show()
    }

    private fun delete() {
        val now = recording ?: return
        pause()
        worker.execute {
            library.trash(now.uri)
            main.post {
                Toast.makeText(this, R.string.in_trash, Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    override fun onStop() {
        // A lecture goes on when the screen goes dark, and stops when the page is left.
        if (getSystemService(PowerManager::class.java).isInteractive) pause()
        super.onStop()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        worker.shutdown()
        super.onDestroy()
    }

    private companion object {
        val SPEEDS = listOf(1f, 1.5f, 2f, 0.5f, 0.75f)
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    }
}
