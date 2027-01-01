package org.centumos.camera

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.ScrollView
import org.centumos.kit.Rows
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

class OptionsActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(24)) }
        page.addView(text(getString(R.string.options), 28f, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(64)
            isAccessibilityHeading = true
        }, wide())
        fun names(vararg items: Pair<Int, Int>) = items.map { it.first to getString(it.second) }
        Rows(this, Options(this).store).apply {
            card(R.string.o_photo) {
                toggle("raw", false, R.string.o_raw, R.string.o_raw_note)
                choice("quality", 95, R.string.o_quality, listOf(85 to "85", 90 to "90", 95 to "95", 100 to "100"))
                toggle("click", true, R.string.o_click)
            }
            card(R.string.o_helpers) {
                choice("grid", 0, R.string.o_grid, names(0 to R.string.off, 1 to R.string.grid_thirds, 2 to R.string.grid_golden, 3 to R.string.grid_quarters))
                toggle("level", true, R.string.o_level)
                toggle("histogram", false, R.string.o_histogram, R.string.o_histogram_note)
                toggle("zebra", false, R.string.o_zebra, R.string.o_zebra_note)
                toggle("edges", true, R.string.o_edges, R.string.o_edges_note)
            }
            card(R.string.o_film) {
                choice("bitrate", 17, R.string.o_bitrate, listOf(10, 17, 25, 40).map { it to it.toString() }, R.string.o_bitrate_note)
                choice("codec", 0, R.string.o_codec, listOf(0 to "H.264", 1 to "H.265"), R.string.o_codec_note)
                toggle("steady", true, R.string.o_steady, R.string.o_steady_note)
            }
            card(R.string.o_camera) {
                choice("volume", 0, R.string.o_volume, names(0 to R.string.volume_shutter, 1 to R.string.volume_zoom, 2 to R.string.volume_sound))
                choice("flicker", 0, R.string.o_flicker, listOf(0 to getString(R.string.auto), 50 to "50", 60 to "60"), R.string.o_flicker_note)
            }
            into(page)
        }
        show(ScrollView(this).apply { addView(page) })
    }
}
