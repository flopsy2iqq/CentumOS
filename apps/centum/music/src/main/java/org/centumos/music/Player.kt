package org.centumos.music

import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.AudioEffect
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import org.json.JSONArray
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/** Plays the queue without a gap between the songs. One for the whole app, used from the main thread. */
class Player private constructor(private val context: Context) {
    val library = Library(context)
    private val settings = library.settings
    private val main = Handler(Looper.getMainLooper())
    private val audio = context.getSystemService(AudioManager::class.java)
    private val reader = Executors.newSingleThreadExecutor()
    private val session = audio.generateAudioSessionId()

    var queue = Queue(shuffle = settings.getBoolean("shuffle", false), repeat = Repeat.entries.getOrElse(settings.getInt("repeat", 0)) { Repeat.OFF })
        private set
    var playing = false
        private set
    var tags = Tags()
        private set
    var speed = settings.getFloat("speed", 1f)
        private set

    /** When the music ends by itself: a moment, or 0. */
    var sleepAt = 0L
        private set
    var sleepAfterSong = false
        private set

    private var now: MediaPlayer? = null
    private var next: MediaPlayer? = null
    private var nextQueue: Queue? = null
    private var ready = false
    private var startAt = 0
    private val listeners = LinkedHashSet<() -> Unit>()

    fun listen(listener: () -> Unit) { listeners += listener }
    fun leave(listener: () -> Unit) { listeners -= listener }
    private fun tell() = listeners.toList().forEach { it() }

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var lostForAWhile = false
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(attributes).setOnAudioFocusChangeListener({ change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (playing) { pause(); lostForAWhile = true }
            AudioManager.AUDIOFOCUS_GAIN -> if (lostForAWhile) play()
        }
    }, main).build()

    val position: Int get() = if (ready) runCatching { now!!.currentPosition }.getOrDefault(0) else startAt
    val length: Long get() = queue.now?.length ?: 0

    // The queue

    fun start(songs: List<Song>, at: Int) {
        if (songs.isEmpty()) return
        queue = queue.of(songs, at)
        open(0, true)
    }

    fun change(new: Queue) {
        val same = new.now?.id == queue.now?.id
        queue = new
        if (same) prepareNext() else open(0, playing)
        keep()
        tell()
    }

    fun shuffle() {
        change(queue.shuffled(!queue.shuffle))
        settings.edit().putBoolean("shuffle", queue.shuffle).apply()
    }

    fun repeat() {
        change(queue.copy(repeat = Repeat.entries[(queue.repeat.ordinal + 1) % 3]))
        settings.edit().putInt("repeat", queue.repeat.ordinal).apply()
    }

    fun forward() {
        queue = queue.next(false) ?: return
        open(0, playing)
    }

    fun back() {
        // At the start of a song "back" means the one before, later it means this one again.
        if (position > 4000) return seek(0)
        queue = queue.previous() ?: return seek(0)
        open(0, playing)
    }

    fun go(song: Song) {
        queue = queue.go(song)
        open(0, true)
    }

    // Playing

    private fun make(song: Song, whenReady: (MediaPlayer) -> Unit): MediaPlayer = MediaPlayer().apply {
        setAudioAttributes(attributes)
        audioSessionId = session
        setWakeMode(context, PowerManager.PARTIAL_WAKE_LOCK)
        setOnPreparedListener(whenReady)
        setOnCompletionListener { ended(it) }
        setOnErrorListener { player, what, extra ->
            Log.w("CentumMusic", "A song does not play: $what, $extra")
            main.post { if (player === now) skipBroken() else if (player === next) { next?.release(); next = null } }
            true
        }
        setDataSource(context, song.uri)
        prepareAsync()
    }

    private var broken = 0

    private fun skipBroken() {
        ready = false
        // When every song is broken, for example on a card that was taken out, it must come to an end.
        if (++broken > 5) return stop()
        queue.next(false)?.takeIf { it.at > queue.at }?.let { queue = it; open(0, playing) } ?: stop()
    }

    private fun open(from: Int, play: Boolean) {
        release()
        val song = queue.now ?: return stop()
        startAt = from
        tags = Tags()
        playing = play && focused()
        try {
            now = make(song) { player ->
                ready = true
                broken = 0
                if (startAt > 0) player.seekTo(startAt)
                loudness(player)
                if (playing) begin(player)
                prepareNext()
                tell()
            }
        } catch (e: Exception) {
            Log.w("CentumMusic", "A song does not open", e)
            main.post(::skipBroken)
        }
        reader.execute {
            val found = runCatching { context.contentResolver.openInputStream(song.uri)!!.use(Tags::read) }.getOrDefault(Tags())
            main.post {
                if (queue.now?.id != song.id) return@post
                tags = found
                now?.takeIf { ready }?.let(::loudness)
                tell()
            }
        }
        keep()
        tell()
        if (playing) PlayService.show(context)
    }

    private fun begin(player: MediaPlayer) {
        player.start()
        // At the usual speed the sound chip can play alone while the processor sleeps, so the speed is not even mentioned.
        if (speed != 1f) player.playbackParams = player.playbackParams.setSpeed(speed).setPitch(1f)
        context.sendBroadcast(effect(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION))
    }

    private fun effect(action: String) = Intent(action).putExtra(AudioEffect.EXTRA_AUDIO_SESSION, session).putExtra(AudioEffect.EXTRA_PACKAGE_NAME, context.packageName)
        .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)

    private fun loudness(player: MediaPlayer) {
        val volume = if (settings.getBoolean("even", false)) Tags.volume(tags.gain) else 1f
        player.setVolume(volume, volume)
    }

    fun loudnessChanged() { now?.takeIf { ready }?.let(::loudness) }

    /** The next song waits with its first samples ready. Android then changes over without a gap. */
    private fun prepareNext() {
        next?.let { runCatching { now?.setNextMediaPlayer(null) }; it.release() }
        next = null
        nextQueue = queue.next(true)?.takeUnless { sleepAfterSong }
        val song = nextQueue?.now ?: return
        if (!ready || speed != 1f) return
        next = try {
            make(song) { player -> if (player === next) runCatching { now?.setNextMediaPlayer(player) } }
        } catch (_: Exception) {
            null
        }
    }

    private fun ended(player: MediaPlayer) {
        if (player !== now) return
        val coming = nextQueue
        if (coming == null) {
            startAt = 0
            return stopAtEnd()
        }
        val follower = next
        queue = coming
        if (follower != null && runCatching { follower.isPlaying }.getOrDefault(false)) {
            now!!.release()
            now = follower
            next = null
            ready = true
            tags = Tags()
            val song = queue.now!!
            reader.execute {
                val found = runCatching { context.contentResolver.openInputStream(song.uri)!!.use(Tags::read) }.getOrDefault(Tags())
                main.post { if (queue.now?.id == song.id) { tags = found; loudnessChanged(); tell() } }
            }
            prepareNext()
            keep()
            tell()
        } else open(0, true)
    }

    private fun stopAtEnd() {
        sleepAfterSong = false
        playing = false
        audio.abandonAudioFocusRequest(focus)
        queue.next(false)?.let { if (it.at > queue.at) queue = it }
        open(0, false)
    }

    private fun focused(): Boolean {
        lostForAWhile = false
        return audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    fun play() {
        if (queue.now == null || playing || !focused()) return
        playing = true
        if (now == null) open(startAt, true) else if (ready) begin(now!!)
        tell()
        PlayService.show(context)
    }

    fun pause() {
        lostForAWhile = false
        if (!playing) return
        playing = false
        if (ready) runCatching { now!!.pause() }
        keep()
        tell()
    }

    fun toggle() = if (playing) pause() else play()

    fun seek(to: Int) {
        if (ready) now!!.seekTo(to.toLong(), MediaPlayer.SEEK_CLOSEST) else startAt = to
        tell()
    }

    fun speed(new: Float) {
        speed = new
        settings.edit().putFloat("speed", new).apply()
        if (playing && ready) now!!.playbackParams = now!!.playbackParams.setSpeed(new).setPitch(1f)
        prepareNext()
        tell()
    }

    private fun release() {
        next?.release()
        next = null
        now?.release()
        now = null
        ready = false
    }

    fun stop() {
        keep()
        startAt = position
        release()
        playing = false
        audio.abandonAudioFocusRequest(focus)
        context.sendBroadcast(effect(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION))
        tell()
    }

    // Sleep

    private val fade = object : Runnable {
        override fun run() {
            val left = sleepAt - System.currentTimeMillis()
            if (sleepAt == 0L) return
            if (left <= 0) {
                sleepAt = 0
                pause()
                loudnessChanged()
                return tell()
            }
            // The last twenty seconds get quieter and quieter.
            if (left < 20_000) now?.takeIf { ready }?.let { val part = left / 20_000f; it.setVolume(part * part, part * part) }
            main.postDelayed(this, if (left < 21_000) 250 else left - 20_000)
        }
    }

    fun sleep(minutes: Int, afterSong: Boolean = false) {
        sleepAfterSong = afterSong
        sleepAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0
        main.removeCallbacks(fade)
        loudnessChanged()
        if (minutes > 0) fade.run()
        prepareNext()
        tell()
    }

    // What was played last time

    private fun keep() {
        // Longer queues would make every change slow.
        val from = (queue.at - 200).coerceAtLeast(0)
        val part = queue.order.drop(from).take(1000).map { queue.songs[it].id }
        settings.edit().putString("queue", JSONArray(part).toString()).putInt("at", queue.at - from).putInt("position", position).apply()
    }

    /** Fills an empty player with the last queue, without a sound. */
    fun restore(songs: List<Song>) {
        if (queue.now != null) {
            // A song that was deleted or changed meanwhile.
            val known = songs.associateBy { it.id }
            if (queue.order.any { queue.songs[it].id !in known }) {
                val left = queue.order.map(queue.songs::get).mapNotNull { known[it.id] }
                val place = left.indexOfFirst { it.id == queue.now!!.id }
                if (place >= 0) queue = queue.copy(songs = left, order = left.indices.toList(), at = place) else if (!playing) queue = queue.copy(songs = emptyList(), order = emptyList(), at = 0)
                if (ready) prepareNext()
                tell()
            }
            return
        }
        val known = songs.associateBy { it.id }
        val ids = runCatching { JSONArray(settings.getString("queue", "[]")).let { array -> List(array.length()) { array.getLong(it) } } }.getOrDefault(emptyList())
        val wanted = ids.getOrNull(settings.getInt("at", 0))
        val left = ids.mapNotNull(known::get)
        if (left.isEmpty()) return
        val place = left.indexOfFirst { it.id == wanted }
        queue = queue.copy(songs = left, order = left.indices.toList(), at = place.coerceAtLeast(0))
        startAt = if (place >= 0) settings.getInt("position", 0) else 0
        tell()
    }

    /** The button in the shade comes before the page was ever opened. */
    fun wake() {
        if (queue.now != null) return play()
        thread(name = "library") {
            val songs = library.songs()
            main.post { restore(songs); play() }
        }
    }

    companion object {
        private var one: Player? = null
        fun of(context: Context): Player = one ?: Player(context.applicationContext).also { one = it }
    }
}
