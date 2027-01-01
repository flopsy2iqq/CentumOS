package org.centumos.recorder

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.Process
import android.util.Log
import java.io.ByteArrayOutputStream
import kotlin.concurrent.thread

/** Records on its own thread, also with the screen off. */
class RecordService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val library by lazy { Library(this) }
    private var lock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        val action = intent?.action
        if (action != null) obey(action)
        else {
            startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            if (!now.on) start()
        }
        return START_NOT_STICKY
    }

    private fun obey(action: String) {
        if (!now.on) stopSelf()
        else if (action == STOP) stopping = true
        else {
            change { copy(paused = !paused, level = 0f) }
            tell()
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    @SuppressLint("MissingPermission", "WakelockTimeout") // The page asks first. Nobody knows how long a lecture lasts.
    private fun start() {
        val settings = Settings(this)
        val rate = settings.rate
        val mask = if (settings.channels == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
        val least = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT)
        var record: AudioRecord? = null
        var uri: Uri? = null
        var file: ParcelFileDescriptor? = null
        try {
            check(least > 0) { "the microphone does not know this format" }
            // Two seconds of room, so that a busy phone loses nothing.
            val size = maxOf(least, rate * settings.channels * 2 * 2)
            record = open(settings.source, rate, mask, size) ?: open(MediaRecorder.AudioSource.MIC, rate, mask, size) ?: error("the microphone does not open")
            uri = library.create(settings.format)
            file = library.open(uri)
            val sink = Sink.open(settings.format, file, rate, settings.channels, settings.bitrate)
            record.startRecording()
            check(record.recordingState == AudioRecord.RECORDSTATE_RECORDING) { "another app holds the microphone" }
            lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "centum:recorder").apply { acquire() }
            now = State(on = true, uri = uri)
            levels = ByteArrayOutputStream()
            marks = emptyList()
            stopping = false
            tell()
            val (microphone, target, place) = Triple(record, file, uri)
            thread(name = "recorder") { work(microphone, sink, target, place, settings) }
        } catch (e: Exception) {
            Log.w(TAG, "No recording", e)
            record?.release()
            file?.close()
            uri?.let(library::drop)
            now = State(problem = e.message ?: e.javaClass.simpleName)
            tell()
            stopSelf()
        }
    }

    @SuppressLint("MissingPermission")
    private fun open(source: Int, rate: Int, mask: Int, size: Int): AudioRecord? = try {
        AudioRecord(source, rate, mask, AudioFormat.ENCODING_PCM_16BIT, size).takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun work(record: AudioRecord, sink: Sink, file: ParcelFileDescriptor, uri: Uri, settings: Settings) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val block = ShortArray(settings.rate * settings.channels * BLOCK / 1000)
        val gate = if (settings.gate == 0) null else Gate(settings.gate.toFloat(), 1200 / BLOCK)
        var written = 0L
        var problem: String? = null
        try {
            while (!stopping) {
                var got = 0
                while (got < block.size) {
                    val part = record.read(block, got, block.size - got)
                    check(part >= 0) { "the microphone stopped with error $part" }
                    got += part
                }
                if (now.paused) continue
                Pcm.louder(block, got, settings.gain)
                val peak = Pcm.peak(block, got)
                val parts = gate?.pass(block.copyOf(), Pcm.decibels(peak)) ?: listOf(block)
                for (part in parts) {
                    sink.write(part, part.size)
                    written += part.size
                    val height = (Pcm.height(Pcm.peak(part, part.size)) * 127).toInt()
                    synchronized(levels) { levels.write(height) }
                }
                change { copy(time = written / settings.channels * 1000 / settings.rate, level = if (paused) 0f else Pcm.height(peak), silent = parts.isEmpty()) }
                main.post { listener?.invoke() }
            }
        } catch (e: Exception) {
            // A full disk ends here too. What is written so far stays.
            Log.w(TAG, "The recording broke off", e)
            problem = e.message ?: e.javaClass.simpleName
        }
        record.release()
        val saved = try {
            sink.finish()
            file.close()
            library.save(uri, Notes(shape(), marks))
            library.publish(uri)
            uri
        } catch (e: Exception) {
            Log.w(TAG, "The file is not complete", e)
            problem = e.message ?: e.javaClass.simpleName
            null
        }
        main.post {
            lock?.release()
            lock = null
            now = State(problem = problem, last = saved)
            tell()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun tell() {
        listener?.invoke()
        if (now.on) getSystemService(NotificationManager::class.java).notify(1, notification())
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.recording), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        fun order(action: String, code: Int) =
            PendingIntent.getService(this, code, Intent(this, RecordService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 0, Intent(this, RecorderActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_mic)
            .setContentTitle(getString(if (now.paused) R.string.paused else R.string.recording)).setContentIntent(open).setOngoing(true)
            .setUsesChronometer(!now.paused).setWhen(System.currentTimeMillis() - now.time).setShowWhen(!now.paused)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(Notification.Action.Builder(null, getString(if (now.paused) R.string.go_on else R.string.pause), order(PAUSE, 1)).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.stop), order(STOP, 2)).build()).build()
    }

    override fun onDestroy() {
        running = null
        stopping = true
        super.onDestroy()
    }

    data class State(
        val on: Boolean = false,
        val paused: Boolean = false,
        /** In milliseconds, without the silence that was left out. */
        val time: Long = 0,
        val level: Float = 0f,
        val silent: Boolean = false,
        val uri: Uri? = null,
        val last: Uri? = null,
        val problem: String? = null,
    )

    companion object {
        private const val TAG = "CentumRecorder"
        private const val CHANNEL = "recording"

        /** Milliseconds for one line of the picture. */
        const val BLOCK = 50
        const val STOP = "stop"
        const val PAUSE = "pause"

        @Volatile var now = State()
            private set
        @Volatile private var stopping = false
        private var running: RecordService? = null
        private var levels = ByteArrayOutputStream()
        @Volatile private var marks = emptyList<Long>()

        /** The page and the thread that records both change the state. */
        private fun change(how: State.() -> State) = synchronized(this) { now = now.how() }

        /** The page that is open. Called on the main thread. */
        var listener: (() -> Unit)? = null

        fun shape(): ByteArray = synchronized(levels) { levels.toByteArray() }
        fun marks(): List<Long> = marks

        fun mark() {
            if (now.on) marks = marks + now.time
        }

        fun record(context: Context) {
            context.startForegroundService(Intent(context, RecordService::class.java))
        }

        fun order(action: String) {
            running?.obey(action)
        }
    }
}
