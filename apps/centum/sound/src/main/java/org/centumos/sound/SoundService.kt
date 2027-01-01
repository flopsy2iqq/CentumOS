package org.centumos.sound

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Holds the effect, which lives only as long as its app, and changes the profile when another output is plugged in. */
class SoundService : Service() {
    private lateinit var store: Store
    private lateinit var audio: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val tuners = HashMap<Int, Tuner>()
    private var output: Output? = null

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = later()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = later()
    }

    private val sessions = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
            if (!store.single || session <= 0) return
            if (intent.action == AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION) {
                tuners.getOrPut(session) { Tuner(session) }.apply(store.profile(output ?: Output.SPEAKER))
            } else tuners.remove(session)?.close()
        }
    }

    override fun onCreate() {
        running = this
        store = Store(this)
        audio = getSystemService(AudioManager::class.java)
        audio.registerAudioDeviceCallback(devices, handler)
        registerReceiver(sessions, IntentFilter(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION).apply {
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }, RECEIVER_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (intent?.action == OFF) store.on = false
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        if (!store.on) {
            stopSelf()
            return START_NOT_STICKY
        }
        tune()
        return START_STICKY
    }

    private val change = Runnable { tune() }

    /** The new route is ready a moment after the device appears. */
    private fun later() {
        handler.removeCallbacks(change)
        handler.postDelayed(change, 400)
    }

    private fun tune() {
        val now = Output.now(audio)
        if (now != output) {
            // The sound now runs through another mixer, and an old effect may stay behind.
            tuners.remove(0)?.close()
            output = now
            getSystemService(NotificationManager::class.java).notify(1, notification())
        }
        val profile = store.profile(now)
        if (store.single) tuners.remove(0)?.close()
        else {
            (tuners.keys - 0).forEach { tuners.remove(it)?.close() }
            tuners.getOrPut(0) { Tuner(0, ::later) }
        }
        working = tuners.values.map { it.apply(profile) }.all { it }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_MIN).apply { setShowBadge(false) },
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, SoundActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val off = PendingIntent.getService(this, 0, Intent(this, SoundService::class.java).setAction(OFF), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_curve).setContentTitle(getString(R.string.works))
            .setContentText((output ?: Output.SPEAKER).title(this)).setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, getString(R.string.turn_off), off).build()).build()
    }

    override fun onDestroy() {
        running = null
        audio.unregisterAudioDeviceCallback(devices)
        unregisterReceiver(sessions)
        handler.removeCallbacks(change)
        tuners.values.forEach(Tuner::close)
        tuners.clear()
        working = true
    }

    override fun onBind(intent: Intent): IBinder? = null

    companion object {
        private const val CHANNEL = "sound"
        private const val OFF = "off"

        /** False when the phone refused the effect. */
        @Volatile var working = true
            private set

        private var running: SoundService? = null

        /** Starts, stops or tells about new values, whatever fits. Call it on the main thread. */
        fun update(context: Context) {
            running?.let { if (it.store.on) return it.tune() }
            val intent = Intent(context, SoundService::class.java)
            if (Store(context).on) context.startForegroundService(intent) else context.stopService(intent)
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) SoundService.update(context)
    }
}
