package org.centumos.music

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService
import kotlin.concurrent.thread

/** Keeps the music alive without the page, and tells the phone, headphones and watches what plays. */
class PlayService : MediaBrowserService() {
    private val player by lazy { Player.of(this) }
    private val main = Handler(Looper.getMainLooper())
    private lateinit var session: MediaSession
    private var cover: Pair<Long, Bitmap?>? = null
    private var front = false

    /** Headphones that are pulled out must not turn the music over to the speaker. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = player.pause()
    }

    private val changed: () -> Unit = { tell() }

    override fun onCreate() {
        super.onCreate()
        session = MediaSession(this, "music").apply {
            setSessionActivity(PendingIntent.getActivity(this@PlayService, 0, Intent(this@PlayService, MusicActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = player.wake()
                override fun onPause() = player.pause()
                override fun onStop() = player.stop()
                override fun onSkipToNext() = player.forward()
                override fun onSkipToPrevious() = player.back()
                override fun onSeekTo(to: Long) = player.seek(to.toInt())
                override fun onCustomAction(action: String, extras: Bundle?) { if (action == LOVE) player.queue.now?.let { player.library.love(it, it.id !in player.library.loved); tell() } }
            })
            isActive = true
        }
        sessionToken = session.sessionToken
        registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
        player.listen(changed)
        tell()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        // Android wants to see the notification soon after the start, even when the song is over already.
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        front = true
        if (!player.playing) tell()
        return START_NOT_STICKY
    }

    private fun tell() {
        val song = player.queue.now
        if (song != null && cover?.first != song.id) {
            cover = song.id to null
            thread(name = "cover") {
                val picture = runCatching { player.library.cover(song, 512) }.getOrNull()
                main.post { if (player.queue.now?.id == song.id) { cover = song.id to picture; if (running) tell() } }
            }
        }
        session.setMetadata(song?.let {
            MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, it.title).putString(MediaMetadata.METADATA_KEY_ARTIST, it.artist).putString(MediaMetadata.METADATA_KEY_ALBUM, it.album)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, it.length).putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover?.second).build()
        })
        val loved = song != null && song.id in player.library.loved
        session.setPlaybackState(
            PlaybackState.Builder().setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP,
            ).setState(if (song == null) PlaybackState.STATE_NONE else if (player.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, player.position.toLong(), player.speed)
                .addCustomAction(LOVE, getString(if (loved) R.string.not_love else R.string.love), if (loved) R.drawable.ic_heart_full else R.drawable.ic_heart).build(),
        )
        if (!front) return
        getSystemService(NotificationManager::class.java).notify(1, notification())
        // While it waits, the notification can be wiped away and the phone may end the app.
        if (!player.playing) {
            stopForeground(STOP_FOREGROUND_DETACH)
            front = false
        }
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.app_name), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        val song = player.queue.now
        return Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_note).setContentTitle(song?.title ?: getString(R.string.app_name)).setContentText(song?.artist).setLargeIcon(cover?.second)
            .setContentIntent(session.controller.sessionActivity).setVisibility(Notification.VISIBILITY_PUBLIC).setOngoing(player.playing).setShowWhen(false)
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken)).build()
    }

    private var running = true

    override fun onTaskRemoved(intent: Intent?) { if (!player.playing) stopSelf() }

    override fun onDestroy() {
        running = false
        player.leave(changed)
        unregisterReceiver(unplugged)
        session.release()
        super.onDestroy()
    }

    // The phone asks for the last song to offer it again after a restart.

    override fun onGetRoot(client: String, uid: Int, hints: Bundle?): BrowserRoot = BrowserRoot(if (hints?.getBoolean(BrowserRoot.EXTRA_RECENT) == true) RECENT else "root", hints?.takeIf { it.getBoolean(BrowserRoot.EXTRA_RECENT) }?.let { Bundle().apply { putBoolean(BrowserRoot.EXTRA_RECENT, true) } })

    override fun onLoadChildren(parent: String, result: Result<MutableList<MediaBrowser.MediaItem>>) {
        if (parent != RECENT) return result.sendResult(mutableListOf())
        result.detach()
        thread(name = "recent") {
            val songs = runCatching { player.library.songs() }.getOrDefault(emptyList())
            main.post {
                player.restore(songs)
                result.sendResult(listOfNotNull(player.queue.now?.let { song ->
                    MediaBrowser.MediaItem(MediaDescription.Builder().setMediaId(song.id.toString()).setTitle(song.title).setSubtitle(song.artist).build(), MediaBrowser.MediaItem.FLAG_PLAYABLE)
                }).toMutableList())
            }
        }
    }

    companion object {
        private const val CHANNEL = "music"
        private const val LOVE = "love"
        private const val RECENT = "recent"

        fun show(context: Context) { context.startForegroundService(Intent(context, PlayService::class.java)) }
    }
}
