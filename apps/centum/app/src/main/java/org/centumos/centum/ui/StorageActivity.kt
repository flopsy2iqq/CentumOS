package org.centumos.centum.ui

import android.app.Activity
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.os.Process
import android.os.storage.StorageManager
import android.provider.Settings
import android.text.format.Formatter
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Programs
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.shape
import org.centumos.kit.text
import org.centumos.kit.wide

/** What fills the storage, as a hundred lines: every line is one percent. */
class StorageActivity : Activity() {
    private class Share(val title: Int, val bytes: Long, val shade: Int, val open: (() -> Unit)? = null)

    private lateinit var body: LinearLayout

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        body = column()
        page(getString(R.string.l_storage)).addView(body, wide())
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() = centum.background({ runCatching { read() }.recoverCatching { Programs.grants(this); read() }.getOrNull() }) { if (!isDestroyed) fill(it) }

    private fun read(): Pair<Long, List<Share>> {
        val stats = getSystemService(StorageStatsManager::class.java)
        val (place, me) = StorageManager.UUID_DEFAULT to Process.myUserHandle()
        val (total, free) = stats.getTotalBytes(place) to stats.getFreeBytes(place)
        val apps = stats.queryStatsForUser(place, me)
        val files = stats.queryExternalStatsForUser(place, me)
        val other = (files.totalBytes - files.imageBytes - files.videoBytes - files.audioBytes - files.appBytes).coerceAtLeast(0)
        val programs = (apps.appBytes + apps.dataBytes - apps.cacheBytes).coerceAtLeast(0)
        val known = programs + apps.cacheBytes + files.imageBytes + files.videoBytes + files.audioBytes + other
        return total to listOf(
            Share(R.string.l_apps, programs, 255) { startActivity(Intent(this, AppsActivity::class.java)) },
            Share(R.string.s_video, files.videoBytes, 215) { manage() }, Share(R.string.s_pictures, files.imageBytes, 180) { manage() }, Share(R.string.s_music, files.audioBytes, 150) { manage() },
            Share(R.string.s_other, other, 125) { manage() }, Share(R.string.app_cache, apps.cacheBytes, 105), Share(R.string.s_system, (total - free - known).coerceAtLeast(0), 85), Share(R.string.s_free, free, 30),
        )
    }

    /** The own file manager shows what is big and what is there twice. Without it the one of Android opens. */
    private fun manage() = open(packageManager.getLaunchIntentForPackage("org.centumos.files") ?: Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))

    private fun fill(found: Pair<Long, List<Share>>?) {
        body.removeAllViews()
        if (found == null) { body.addView(card(link(0, getString(R.string.unknown)).view), wide()); return }
        val (total, shares) = found
        val free = shares.last().bytes
        val card = column().apply { background = shape(getColor(R.color.card), 24); setPadding(dp(18), dp(20), dp(18), dp(18)) }
        card.addView(text(getString(R.string.free_of, Formatter.formatShortFileSize(this, free), Formatter.formatShortFileSize(this, total)), 20f, bold = true).apply { gravity = Gravity.CENTER }, wide())
        card.addView(Hundred(this, shares.map { it.bytes.toFloat() / total to it.shade }), wide(dp(64), dp(16)))
        body.addView(card, wide())
        body.addView(card(*shares.dropLast(1).sortedByDescending { it.bytes }.map { one ->
            val row = link(0, getString(one.title), end = Formatter.formatShortFileSize(this, one.bytes), act = one.open)
            row.view.addView(View(this).apply { background = shape(getColor(R.color.text), 2); alpha = one.shade / 255f }, 0, LinearLayout.LayoutParams(dp(3), dp(24)).apply { marginEnd = dp(14) })
            row.view
        }.toTypedArray()), wide(top = dp(12)))
        body.addView(card(link(R.drawable.ic_trash, getString(R.string.trim), getString(R.string.trim_about)) {
            Toast.makeText(this, R.string.trimming, Toast.LENGTH_SHORT).show()
            centum.background({ Programs.trim() }) { output -> Toast.makeText(this, if (output.ok) getString(R.string.done) else getString(R.string.failed, output.text.trim().take(160)), Toast.LENGTH_SHORT).show(); load() }
        }.view), wide(top = dp(12)))
    }

    private class Hundred(context: Context, private val parts: List<Pair<Float, Int>>) : View(context) {
        private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; color = context.getColor(R.color.text); strokeWidth = 1.7f * resources.displayMetrics.density }

        override fun onDraw(canvas: Canvas) {
            val ends = parts.runningFold(0f) { sum, part -> sum + part.first }.drop(1)
            for (i in 0 until 100) {
                val part = ends.indexOfFirst { (i + 0.5f) / 100 < it }.let { if (it < 0) parts.size - 1 else it }
                val x = line.strokeWidth + (width - 2 * line.strokeWidth) * i / 99
                // Two neighbours differ in their height as well, so that the shades need not tell everything.
                val low = if (part == parts.size - 1) 0.34f else if (part % 2 == 0) 0.06f else 0.16f
                line.alpha = parts[part].second
                canvas.drawLine(x, height * low, x, height * (1 - low), line)
            }
        }
    }
}
