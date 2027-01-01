package org.centumos.centum.ui

import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Catalog
import org.centumos.centum.core.Programs
import org.centumos.centum.core.Wear
import org.centumos.kit.ButtonRole
import org.centumos.kit.button
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.line
import org.centumos.kit.shape
import org.centumos.kit.share
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

/** All settings of one section on one page. */
class SectionActivity : Activity() {
    private val rows by lazy { SettingRows(this) }
    private var volumes: Volumes? = null
    private var battery: BatteryNow? = null
    private val section by lazy { Catalog.section(intent.getStringExtra(SECTION) ?: Catalog.sections.first().id) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column()
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
        page.addView(text(getString(section.title), 24f, bold = true).apply {
            gravity = Gravity.CENTER
            minHeight = dp(64)
            isAccessibilityHeading = true
        }, wide())
        when (section.id) {
            "home" -> { page.addView(heading(R.string.g_walls)); page.addView(walls(), wide()) }
            "screen" -> page.addView(Brightness.view(this), wide())
            "sound" -> page.addView(Volumes(this).also { volumes = it }.view, wide())
            "power" -> page.addView(BatteryNow(this).also { battery = it }.view, wide())
        }
        section.groups.forEach { group ->
            page.addView(heading(group.title))
            page.addView(rows.card(group.items), wide())
        }
        if (section.id == "speed" || section.id == "life") {
            val open = button(R.string.load_open) { startActivity(Intent(this, LoadActivity::class.java)) }
            page.addView(open, wide(top = dp(16)))
        }
        if (section.id == "life") {
            page.addView(heading(R.string.g_wear))
            page.addView(wear(), wide())
        }
        val beside = Places.beside(section.id).filter { it.exists(this) }
        if (beside.isNotEmpty()) {
            page.addView(heading(R.string.g_beside_android))
            page.addView(card(*beside.map { place -> link(place.icon, getString(place.title)) { open(place) }.view }.toTypedArray()), wide())
        }
        root.addView(ScrollView(this).apply { id = R.id.page; addView(page); isVerticalScrollBarEnabled = false }, wide(0).apply { weight = 1f })

        // The buttons are at the bottom: a thumb reaches them, and a damaged top corner does not matter.
        val bottom = line().apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        bottom.addView(button(R.string.back, ::finish), share())
        bottom.addView(button(R.string.reset_section, ::reset), share(dp(12)))
        root.addView(bottom, wide())
        show(root)
        rows.bind()
    }

    override fun onResume() {
        super.onResume()
        centum.change({}) { rows.bind() }
        battery?.start()
        // Once: the sliders above need two rights that only a root shell gives.
        if ((volumes != null || section.id == "screen") && !Settings.System.canWrite(this)) centum.background({ Programs.grants(this) })
    }

    override fun onPause() {
        battery?.stop()
        super.onPause()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        if (result == RESULT_OK && data != null) volumes?.picked(request, data)
    }

    private fun heading(title: Int) = text(getString(title), 13f, R.color.muted, bold = true).apply {
        setPadding(dp(16), dp(16), 0, dp(8))
        isAccessibilityHeading = true
    }

    private fun reset() = centum.change({ engine -> section.items.mapNotNull { engine.reset(it) }.firstOrNull() }) { error ->
        val message = if (error == null) getString(R.string.reset_done) else getString(R.string.failed, error)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        rows.bind()
    }

    /** Small pictures of all wallpapers in one row. A tap sets the picture for the home and the lock screen. */
    private fun walls(): View {
        val row = line()
        WALLS.forEachIndexed { index, (small, full) ->
            val picture = ImageView(this).apply {
                setImageResource(small)
                scaleType = ImageView.ScaleType.CENTER_CROP
                contentDescription = getString(R.string.wall, index + 1)
                background = shape(getColor(R.color.card), 20)
                clipToOutline = true
                accessibilityDelegate = ButtonRole
                setOnClickListener {
                    centum.background({ setWallpaper(full) }) {
                        Toast.makeText(this@SectionActivity, R.string.wall_done, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            row.addView(picture, LinearLayout.LayoutParams(dp(96), dp(200)).apply { marginStart = if (index == 0) 0 else dp(12) })
        }
        return HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
    }

    private fun setWallpaper(picture: Int) =
        resources.openRawResource(picture).use { getSystemService(WallpaperManager::class.java).setStream(it) }

    private fun wear(): View {
        val card = column().apply { background = shape(getColor(R.color.card), 20) }
        fun line(title: Int): TextView {
            val value = text("", 14f, R.color.muted).apply { gravity = Gravity.END }
            val line = line().apply { minimumHeight = dp(48); setPadding(dp(16), dp(8), dp(16), dp(8)) }
            line.addView(text(getString(title), 16f), share())
            line.addView(value, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            card.addView(line, wide())
            return value
        }
        val cycles = line(R.string.wear_cycles)
        val capacity = line(R.string.wear_capacity)
        val heat = line(R.string.wear_heat)
        val storage = line(R.string.wear_storage)
        centum.background({ Wear.read() }) { wear ->
            val unknown = getString(R.string.unknown)
            cycles.text = wear.cycles?.toString() ?: unknown
            capacity.text = if (wear.capacity != null && wear.design != null)
                getString(R.string.wear_capacity_value, wear.capacity, wear.design, wear.capacity * 100 / wear.design) else unknown
            heat.text = wear.heat?.let { getString(R.string.wear_heat_value, it / 10f) } ?: unknown
            storage.text = when (val used = wear.storagePercent) {
                null -> unknown
                in 0..100 -> getString(R.string.wear_storage_value, used)
                else -> getString(R.string.wear_storage_over)
            }
        }
        return card
    }

    companion object {
        private const val SECTION = "section"
        private val WALLS = listOf(
            R.drawable.pearl_1_small to R.drawable.pearl_1, R.drawable.pearl_2_small to R.drawable.pearl_2,
            R.drawable.pearl_3_small to R.drawable.pearl_3, R.drawable.pearl_4_small to R.drawable.pearl_4,
            R.drawable.pearl_5_small to R.drawable.pearl_5, R.drawable.pearl_6_small to R.drawable.pearl_6,
            R.drawable.pearl_7_small to R.drawable.pearl_7, R.drawable.pearl_8_small to R.drawable.pearl_8,
        )

        fun intent(context: Context, id: String): Intent =
            Intent(context, SectionActivity::class.java).putExtra(SECTION, id)
    }
}
