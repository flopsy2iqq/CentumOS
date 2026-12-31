package org.centumos.bar

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView

/** The cover of the album behind the clock of the lock screen while music plays. The apps send the pictures anyway. */
class Cover(private val context: Context, private val options: Options, private val main: Handler) {
    private val sessions = context.getSystemService(MediaSessionManager::class.java)
    private var host: ViewGroup? = null
    private var view: ImageView? = null
    private var picture: Bitmap? = null
    private var listening = false
    private val players = ArrayList<MediaController>()

    private val player = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = safely(::show)
        override fun onPlaybackStateChanged(state: PlaybackState?) = safely(::show)
    }
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { safely { follow(it.orEmpty()) } }

    /** [window] holds the lock screen and the shade. The cover goes behind both. */
    fun host(window: ViewGroup?) {
        host = window
    }

    fun update() {
        val wanted = options[Options.COVER] == 1
        if (wanted && !listening) {
            sessions.addOnActiveSessionsChangedListener(changed, null, main)
            listening = true
            follow(sessions.getActiveSessions(null))
        } else if (!wanted) stop() else show()
    }

    fun stop() {
        if (listening) sessions.removeOnActiveSessionsChangedListener(changed)
        listening = false
        follow(emptyList())
    }

    private fun follow(active: List<MediaController>) {
        players.forEach { it.unregisterCallback(player) }
        players.clear()
        players += active
        players.forEach { it.registerCallback(player, main) }
        show()
    }

    private fun show() {
        val locked = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val now = players.takeIf { locked }?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }?.metadata?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
        }
        val window = host
        if (now == null || window == null) return remove()
        if (now === picture) return
        val image = view ?: ImageView(context).apply {
            id = View.generateViewId()
            scaleType = ImageView.ScaleType.CENTER_CROP
            // Dark enough for white text on any cover.
            setColorFilter(Color.argb(140, 0, 0, 0), PorterDuff.Mode.SRC_ATOP)
            window.addView(this, 0, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            view = this
        }
        image.setImageBitmap(now)
        picture = now
    }

    private fun remove() {
        view?.let { host?.removeView(it) }
        view = null
        picture = null
    }
}
