package org.centumos.clock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.CombinedVibration
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.util.Log
import java.time.ZonedDateTime

/** Rings. Nothing here may fail silently: a person sleeps and trusts it. */
class RingService : Service(), SensorEventListener {
    private val main = Handler(Looper.getMainLooper())
    private val store by lazy { Store(this) }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private var player: MediaPlayer? = null
    private var lock: PowerManager.WakeLock? = null
    private var began = 0L
    private var faceUp = false

    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
    private val focus by lazy { AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(attributes).build() }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, start: Int): Int {
        val id = intent?.getIntExtra("id", 0) ?: 0
        val new: Ring? = when (intent?.action) {
            Plan.ALARM -> store.alarm(id)?.let { Ring(alarm = it) }
            Plan.TIMER -> store.timers.find { it.id == id }?.let { Ring(timer = it) }
            else -> null
        }
        if (intent?.action == STOP || intent?.action == LATER) {
            // From the buttons in the shade.
            if (ring != null) { if (intent.action == STOP) stop() else later(false) } else stopSelf()
            return START_NOT_STICKY
        }
        if (new == null) {
            // An alarm that was deleted a moment ago. Android wants to see a notification all the same.
            startForeground(1, notification(Ring()), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            if (ring == null) leave() else startForeground(1, notification(ring!!), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            return START_NOT_STICKY
        }
        // The one that rings already gives way, but an alarm does not get lost for that: it comes back after its pause.
        ring?.let { old -> if (old.alarm != null && old.alarm.id != new.alarm?.id) finish(old, pause = true, alone = false) else if (old.timer != null) finish(old, false, false) }
        begin(new)
        return START_NOT_STICKY
    }

    private fun begin(new: Ring) {
        ring = new
        began = SystemClock.elapsedRealtime()
        startForeground(1, notification(new), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        new.timer?.let { timer ->
            getSystemService(NotificationManager::class.java).cancel("timer", timer.id)
            store.put(timer.copy(end = 0, left = 0))
        }
        // The next day is set at once. Whatever happens to this ring, tomorrow's comes.
        new.alarm?.let { if (it.days != 0) Plan.set(this, it.copy(later = 0)) }
        if (lock == null) lock = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "centum:alarm").apply { acquire(LONGEST + 60_000) }
        play(new)
        if (new.alarm?.vibrate != false) getSystemService(VibratorManager::class.java).vibrate(
            CombinedVibration.createParallel(VibrationEffect.createWaveform(longArrayOf(600, 500, 200, 250, 200, 1100), 0)),
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
        )
        main.removeCallbacks(alone)
        main.postDelayed(alone, if (new.timer != null) LONGEST / 2 else LONGEST)
        getSystemService(SensorManager::class.java).run { getDefaultSensor(Sensor.TYPE_ACCELEROMETER)?.let { registerListener(this@RingService, it, SensorManager.SENSOR_DELAY_NORMAL) } }
        listener?.invoke()
    }

    // Sound

    private fun play(new: Ring) {
        player?.release()
        player = null
        val wanted = new.alarm?.sound.orEmpty()
        if (wanted == NO_SOUND) return
        audio.requestAudioFocus(focus)
        // A melody may lie on a memory that is still locked or may be deleted. The own one is always there.
        player = (if (wanted.isNotEmpty()) open { setDataSource(this@RingService, Uri.parse(wanted)) } else null)
            ?: open { setDataSource(Tone.file(this@RingService, new.timer != null).path) }
            ?: open { setDataSource(this@RingService, android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI) }
        player?.setOnErrorListener { _, _, _ -> if (wanted.isNotEmpty()) play(new.copy(alarm = new.alarm!!.copy(sound = ""))); true }
        louder.run()
    }

    private fun open(source: MediaPlayer.() -> Unit): MediaPlayer? {
        val new = MediaPlayer()
        return try {
            new.setAudioAttributes(attributes)
            new.source()
            new.isLooping = true
            new.setVolume(0f, 0f)
            new.prepare()
            new.start()
            new
        } catch (e: Exception) {
            Log.w("CentumClock", "A melody does not play", e)
            new.release()
            null
        }
    }

    private val louder = object : Runnable {
        override fun run() {
            main.removeCallbacks(this)
            val now = player ?: return
            val rise = (ring?.alarm?.rise ?: 0) * 1000f
            val part = if (rise == 0f) 1f else ((SystemClock.elapsedRealtime() - began) / rise).coerceIn(0f, 1f)
            // A call goes on, and the alarm only whispers into it.
            val most = if (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) 0.08f else 1f
            val volume = Rise.volume(part) * most
            now.setVolume(volume, volume)
            main.postDelayed(this, if (part < 1f) 200 else 3000)
        }
    }

    // The end

    private val alone = Runnable { later(true) }

    fun stop() = ring?.let { finish(it, pause = false, alone = false); leave() }

    fun later(alone: Boolean) = ring?.let { finish(it, pause = true, alone); leave() }

    private fun finish(old: Ring, pause: Boolean, alone: Boolean) {
        old.timer?.let { timer -> store.put(if (pause && !alone) timer.copy(end = System.currentTimeMillis() + 60_000, left = 0) else timer.copy(end = 0, left = timer.length)) }
        old.timer?.let { timer -> store.timers.find { it.id == timer.id }?.let { Plan.set(this, it) } }
        // What the person changed meanwhile counts, not what was true when it began to ring.
        val alarm = old.alarm?.let { store.alarm(it.id) } ?: return
        val count = if (alone) alarm.alone + 1 else 0
        val again = pause && count <= 3
        val new = if (again) alarm.copy(later = System.currentTimeMillis() + alarm.pause * 60_000L, alone = count) else alarm.copy(later = 0, alone = 0, on = alarm.on && alarm.days != 0)
        store.put(new)
        Plan.set(this, new)
        if (!again && alone) missed(alarm)
    }

    private fun missed(alarm: Alarm) {
        val notes = getSystemService(NotificationManager::class.java)
        notes.createNotificationChannel(NotificationChannel("missed", getString(R.string.missed), NotificationManager.IMPORTANCE_DEFAULT))
        notes.notify("missed", alarm.id, Notification.Builder(this, "missed").setSmallIcon(R.drawable.ic_bell).setContentTitle(getString(R.string.missed))
            .setContentText(listOf(ClockActivity.time(this, alarm.hour, alarm.minute), alarm.name).filter { it.isNotEmpty() }.joinToString("  ·  ")).setAutoCancel(true).build())
    }

    private fun leave() {
        ring = null
        main.removeCallbacksAndMessages(null)
        player?.release()
        player = null
        audio.abandonAudioFocusRequest(focus)
        getSystemService(VibratorManager::class.java).cancel()
        getSystemService(SensorManager::class.java).unregisterListener(this)
        lock?.takeIf { it.isHeld }?.release()
        lock = null
        listener?.invoke()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = null
        if (ring != null) leave()
        super.onDestroy()
    }

    /** A phone that is turned onto its face wants to be quiet for a while. */
    override fun onSensorChanged(event: SensorEvent) {
        val up = event.values[2]
        if (up > 6) faceUp = true
        else if (up < -8.5f && faceUp) {
            faceUp = false
            if (ring?.timer != null) stop() else later(false)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit

    private fun notification(ring: Ring): Notification {
        val notes = getSystemService(NotificationManager::class.java)
        notes.createNotificationChannel(NotificationChannel("ring", getString(R.string.alarms), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            setBypassDnd(true)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        val page = PendingIntent.getActivity(this, 1, Intent(this, RingActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION), PendingIntent.FLAG_IMMUTABLE)
        fun order(action: String, code: Int) = PendingIntent.getService(this, code, Intent(this, RingService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "ring").setSmallIcon(if (ring.timer != null) R.drawable.ic_timer else R.drawable.ic_bell).setContentTitle(ring.title(this))
            .setContentText(ring.alarm?.let { ClockActivity.time(this, ZonedDateTime.now().hour, ZonedDateTime.now().minute) }).setCategory(Notification.CATEGORY_ALARM)
            .setFullScreenIntent(page, true).setContentIntent(page).setOngoing(true).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).apply {
                addAction(Notification.Action.Builder(null, getString(if (ring.timer != null) R.string.one_more else R.string.later), order(LATER, 2)).build())
                // A sum cannot be solved in the shade.
                if (ring.alarm?.sum != true) addAction(Notification.Action.Builder(null, getString(R.string.stop), order(STOP, 3)).build())
            }.build()
    }

    data class Ring(val alarm: Alarm? = null, val timer: Timer? = null) {
        fun title(context: Context) = alarm?.name?.ifEmpty { null } ?: timer?.name?.ifEmpty { null } ?: context.getString(if (timer != null) R.string.time_is_up else R.string.alarm)
    }

    companion object {
        const val STOP = "stop"
        const val LATER = "later"
        const val NO_SOUND = "none"
        private const val LONGEST = 10 * 60_000L

        var ring: Ring? = null
            private set
        var running: RingService? = null
            private set
        var listener: (() -> Unit)? = null
    }
}

object Rise {
    /** Ears hear in decibels: from a whisper at -34 dB to the whole loudness in even steps. */
    fun volume(part: Float): Float = Math.pow(10.0, (-34.0 * (1 - part)) / 20).toFloat()
}
