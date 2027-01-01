package org.centumos.recorder

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import android.app.PendingIntent
import android.view.Gravity
import android.widget.ScrollView
import org.centumos.kit.Rows
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

class SettingsActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
        page.addView(text(getString(R.string.settings), 28f, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(64)
            isAccessibilityHeading = true
        }, wide())
        Rows(this, Settings(this).store).apply {
            card(R.string.file) {
                choice("format", 1, R.string.format, Format.entries.map { it.ordinal to it.label }, R.string.format_note)
                choice("rate", 48000, R.string.rate, listOf(16000 to "16", 44100 to "44.1", 48000 to "48"))
                choice("channels", 1, R.string.channels, listOf(1 to getString(R.string.mono), 2 to getString(R.string.stereo)))
                choice("bitrate", 192, R.string.bitrate, listOf(64, 128, 192, 256).map { it to it.toString() })
            }
            card(R.string.microphone) {
                choice("source", 0, R.string.source, listOf(0 to R.string.source_usual, 1 to R.string.source_speech, 2 to R.string.source_raw).map { it.first to getString(it.second) }, R.string.source_note)
                choice("gain", 0, R.string.gain, listOf(0, 6, 12, 20).map { it to "+$it" }, R.string.gain_note)
                choice("gate", 0, R.string.gate, listOf(0 to getString(R.string.off), -50 to getString(R.string.gate_soft), -40 to getString(R.string.gate_middle), -30 to getString(R.string.gate_strong)), R.string.gate_note)
            }
            into(page)
        }
        show(ScrollView(this).apply { addView(page) })
    }
}

/** One tap in the shade, and the recording runs. */
class RecordTile : TileService() {
    override fun onClick() {
        if (RecordService.now.on) return RecordService.order(RecordService.STOP)
        // Android lets an app use the microphone only when its page is open.
        val open = Intent().setClassName(this, RecorderActivity.START).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivityAndCollapse(PendingIntent.getActivity(this, 3, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    override fun onStartListening() {
        qsTile?.apply {
            state = if (RecordService.now.on) android.service.quicksettings.Tile.STATE_ACTIVE else android.service.quicksettings.Tile.STATE_INACTIVE
            updateTile()
        }
    }
}
