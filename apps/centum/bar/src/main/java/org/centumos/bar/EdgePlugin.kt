package org.centumos.bar

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.service.notification.NotificationListenerService.Ranking
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.WindowManager
import com.android.systemui.plugins.NotificationListenerController
import com.android.systemui.plugins.NotificationListenerController.NotificationProvider
import com.android.systemui.plugins.annotations.Requires

/** Light along both edges of the screen for a new notification. The window exists only for these two seconds. */
@Requires(target = NotificationListenerController::class, version = NotificationListenerController.VERSION)
@Requires(target = NotificationProvider::class, version = NotificationProvider.VERSION)
class EdgePlugin : NotificationListenerController {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var context: Context
    private var glow: View? = null

    override fun onCreate(sysuiContext: Context, pluginContext: Context) {
        context = sysuiContext
    }

    override fun onListenerConnected(provider: NotificationProvider) = Unit

    override fun onNotificationPosted(sbn: StatusBarNotification, rankingMap: RankingMap): Boolean {
        safely {
            val mode = Settings.Secure.getInt(context.contentResolver, Options.EDGE, 0)
            if (mode != 0 && worthLight(sbn, rankingMap)) {
                val own = sbn.notification.color
                main.post { safely { light(if (mode == 2 && own != Notification.COLOR_DEFAULT) own or OPAQUE else context.accent()) } }
            }
        }
        return false
    }

    override fun onDestroy() = safely(::remove)

    private fun worthLight(sbn: StatusBarNotification, map: RankingMap): Boolean {
        val note = sbn.notification
        val ranking = Ranking()
        if (!map.getRanking(sbn.key, ranking)) return false
        val quiet = ranking.importance < NotificationManager.IMPORTANCE_DEFAULT || !ranking.matchesInterruptionFilter()
        val service = sbn.isOngoing || note.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONLY_ALERT_ONCE) != 0
        return !quiet && !service && context.getSystemService(PowerManager::class.java).isInteractive
    }

    private fun light(color: Int) {
        remove()
        val view = EdgeView(context, color).apply { alpha = 0f }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, TYPE_SECURE_SYSTEM_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        )
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        params.title = "CentumEdge"
        context.getSystemService(WindowManager::class.java).addView(view, params)
        glow = view
        if (!ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 1f
            main.postDelayed({ safely { if (glow === view) remove() } }, STILL)
            return
        }
        ObjectAnimator.ofFloat(view, View.ALPHA, 0f, 1f, 0.25f, 1f, 0f).apply {
            duration = 2200
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) = safely { if (glow === view) remove() }
            })
            start()
        }
    }

    private fun remove() {
        glow?.let { context.getSystemService(WindowManager::class.java).removeViewImmediate(it) }
        glow = null
    }

    private companion object {
        /** A hidden constant of WindowManager. SystemUI may use this window type. */
        const val TYPE_SECURE_SYSTEM_OVERLAY = 2015
        const val OPAQUE = 0xFF shl 24
        const val STILL = 1500L
    }
}

class EdgeView(context: Context, private val color: Int) : View(context) {
    private val size = context.dp(18f)
    private val left = Paint()
    private val right = Paint()

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        val clear = color and 0xFFFFFF
        left.shader = LinearGradient(0f, 0f, size, 0f, color, clear, Shader.TileMode.CLAMP)
        right.shader = LinearGradient(w.toFloat(), 0f, w - size, 0f, color, clear, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, size, height.toFloat(), left)
        canvas.drawRect(width - size, 0f, width.toFloat(), height.toFloat(), right)
    }

    override fun hasOverlappingRendering() = false
}
