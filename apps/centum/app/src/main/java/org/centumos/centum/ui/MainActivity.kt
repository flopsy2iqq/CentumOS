package org.centumos.centum.ui

import android.app.Activity
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import org.centumos.centum.R
import org.centumos.centum.centum
import org.centumos.centum.core.Catalog
import org.centumos.centum.core.Choice
import org.centumos.centum.core.Find
import org.centumos.centum.core.Item
import org.centumos.centum.core.Phone
import org.centumos.centum.core.Program
import org.centumos.centum.core.Programs
import org.centumos.centum.core.Section
import org.centumos.centum.core.Wifi
import org.centumos.kit.column
import org.centumos.kit.dp
import org.centumos.kit.heading
import org.centumos.kit.searchField
import org.centumos.kit.show
import org.centumos.kit.text
import org.centumos.kit.wide

/** The first page of the settings: the state of the phone, all pages with what is set there, and the search over everything. */
class MainActivity : Activity() {
    private lateinit var front: LinearLayout
    private lateinit var found: LinearLayout
    private lateinit var warning: View
    private lateinit var search: EditText
    private lateinit var scroll: ScrollView
    private lateinit var hero: Hero
    private val rows by lazy { SettingRows(this) }
    private val links = HashMap<String, Link>()
    private var programs: List<Program> = emptyList()

    private val power = object : BroadcastReceiver() {
        override fun onReceive(context: Context, news: Intent) = hero.show(Phone.battery(this@MainActivity, news))
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = column()
        val page = column().apply { setPadding(dp(16), 0, dp(16), dp(16)) }
        front = column()
        front.addView(heading(getString(R.string.app_name)), wide())
        hero = Hero(this)
        front.addView(hero.view, wide())
        warning = text(getString(R.string.no_root), 14f, R.color.warning).apply {
            setPadding(dp(16), dp(12), dp(16), 0)
            visibility = View.GONE
        }
        front.addView(warning, wide())
        for ((title, places) in Places.groups) {
            front.addView(small(title))
            front.addView(card(*places.filter { it.exists(this) }.map { place -> link(place.icon, getString(place.title)) { open(place) }.also { links[place.id] = it }.view }.toTypedArray()), wide())
        }
        front.addView(small(R.string.g_file))
        front.addView(card(link(R.drawable.ic_send, getString(R.string.save_all), getString(R.string.save_all_about), act = ::save).view, link(R.drawable.ic_undo, getString(R.string.load_all), act = ::load).view), wide())
        page.addView(front, wide())
        found = column().apply { visibility = View.GONE }
        page.addView(found, wide())
        scroll = ScrollView(this).apply { addView(page); isVerticalScrollBarEnabled = false }
        root.addView(scroll, wide(0).apply { weight = 1f })
        search = searchField(R.string.search) { fill(it.trim()) }.apply { id = R.id.search }
        root.addView(search, wide().apply { setMargins(dp(16), dp(8), dp(16), dp(10)) })
        show(root)
    }

    override fun onResume() {
        super.onResume()
        registerReceiver(power, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        centum.background({ Phone.read(this) }) { hero.show(it) }
        centum.change({}) {
            warning.visibility = if (centum.snapshot?.root == false) View.VISIBLE else View.GONE
            rows.bind()
            tell()
        }
        centum.background({ Wifi.read() }) { air ->
            val on = air?.on ?: (Settings.Global.getInt(contentResolver, Settings.Global.WIFI_ON, 0) != 0)
            links["wifi"]?.tell(if (!on) getString(R.string.is_off) else if (air == null) getString(R.string.is_on) else air.name ?: getString(R.string.not_connected))
        }
        // The names of all apps take the longest, so they come last.
        if (programs.isEmpty()) centum.background({ Programs.read(this) }) {
            programs = it
            tellApps()
            if (search.text.isNotEmpty()) fill(search.text.toString().trim())
        }
    }

    override fun onPause() {
        unregisterReceiver(power)
        super.onPause()
    }

    // What is set, right in the list

    private fun value(id: String): String? {
        val snapshot = centum.snapshot ?: return null
        val item = Catalog.item(id)
        return centum.engine.state(item, snapshot).takeIf { it.available }?.value
    }

    private fun word(id: String) = value(id)?.let { now -> (Catalog.item(id) as Choice).options.find { it.value == now }?.let { getString(it.title) } }

    private fun tell() {
        fun line(id: String, vararg parts: String?) = links[id]?.tell(parts.filterNotNull().filter { it.isNotEmpty() }.joinToString("  ·  "))
        val sounds = getSystemService(AudioManager::class.java)
        val loud = sounds.getStreamVolume(AudioManager.STREAM_MUSIC) * 100 / sounds.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        line("bluetooth", getString(if (getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true) R.string.is_on else R.string.is_off))
        line("sim", getSystemService(TelephonyManager::class.java).let { it.networkOperatorName.ifEmpty { getString(R.string.no_sim) } })
        line("net", word("dns")?.let { getString(R.string.dns_is, it) })
        line("home", word("clock_look"), word("icon_look"))
        line("look", word("night"), word("font"))
        line("bar", getString(R.string.s_bar_sum))
        line("shade", getString(R.string.s_shade_sum))
        line("screen", word("timeout")?.let { getString(R.string.goes_off, it) })
        line("sound", getString(Volumes.mode(sounds.ringerMode)), getString(R.string.music_at, loud))
        line("touch", word("nav"))
        line("power", value("charge_limit")?.takeIf { it != "100" }?.let { getString(R.string.limit_at, it) } ?: getString(R.string.s_power_sum))
        line("speed", word("mode") ?: getString(R.string.s_speed_sum))
        line("life", getString(R.string.s_life_sum))
        line("storage", getString(R.string.storage_about))
        line("rights", getString(R.string.rights_about))
        line("about", getString(R.string.about_line, android.os.Build.MODEL, android.os.Build.VERSION.RELEASE))
        line("android", getString(R.string.android_about))
        tellApps()
    }

    private fun tellApps() {
        if (programs.isEmpty()) return
        val asleep = programs.count { it.frozen && it.visible }
        links["apps"]?.tell(resources.getQuantityString(R.plurals.apps_count, programs.count { it.visible }, programs.count { it.visible }) + if (asleep > 0) "  ·  " + getString(R.string.frozen_count, asleep) else "")
    }

    // The search

    /** The name of a group only counts [withGroups]: it speaks for all of its settings, also for those that were not meant. */
    private fun settings(query: String, withGroups: Boolean): List<Triple<Int, Section, Item>> = Catalog.sections.flatMap { section ->
        section.groups.flatMap { group ->
            group.items.map { Triple(Find.score(query, getString(it.title), listOfNotNull(it.summary, group.title.takeIf { withGroups }).joinToString(" ") { text -> getString(text) }), section, it) }
        }
    }.filter { it.first > 0 }

    private fun fill(query: String) {
        front.visibility = if (query.isEmpty()) View.VISIBLE else View.GONE
        found.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
        found.removeAllViews()
        rows.clear()
        if (query.isEmpty()) return
        scroll.scrollTo(0, 0)
        val items = settings(query, false).ifEmpty { settings(query, true) }
        val places = Places.all.map { Find.score(query, getString(it.title), getString(it.words)) to it }.filter { it.first > 0 && it.second.exists(this) }
        val apps = programs.filter { it.visible }.map { Find.score(query, it.label, Find.telling(it.name)) to it }.filter { it.first > 0 }
        // Each kind has its card, and the one with the best answer comes first.
        val cards = ArrayList<Pair<Int, () -> Unit>>()
        if (places.isNotEmpty()) cards += places.maxOf { it.first } + 1 to {
            found.addView(small(R.string.found_pages))
            found.addView(card(*places.sortedByDescending { it.first }.take(6).map { (_, place) -> link(place.icon, getString(place.title)) { open(place) }.view }.toTypedArray()), wide())
        }
        items.sortedByDescending { it.first }.take(14).groupBy { it.second }.forEach { (section, some) ->
            cards += some.maxOf { it.first } to {
                found.addView(small(section.title))
                found.addView(rows.card(some.map { it.third }), wide())
            }
        }
        if (apps.isNotEmpty()) cards += apps.maxOf { it.first } to {
            found.addView(small(R.string.l_apps))
            found.addView(card(*apps.sortedByDescending { it.first }.take(6).map { (_, app) -> link(R.drawable.ic_apps, app.label) { startActivity(AppActivity.intent(this, app.name)) }.view }.toTypedArray()), wide())
        }
        if (cards.isEmpty()) found.addView(text(getString(R.string.search_empty), 16f, R.color.muted).apply { setPadding(dp(16), dp(24), 0, 0) })
        cards.sortedByDescending { it.first }.forEach { it.second() }
        rows.bind()
    }

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onBackPressed() {
        if (search.text.isNotEmpty()) {
            search.setText("")
            search.clearFocus()
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // The file with all own settings

    private fun save() = startActivityForResult(
        Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("application/json").putExtra(Intent.EXTRA_TITLE, "centum.json"), SAVE,
    )

    private fun load() = startActivityForResult(
        Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), LOAD,
    )

    @Deprecated("The replacement needs a library, and this app has none")
    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri: Uri = data?.data ?: return
        if (result != RESULT_OK) return
        centum.change({ engine ->
            runCatching {
                if (request == SAVE) {
                    contentResolver.openOutputStream(uri, "wt")!!.use { it.write(engine.export().toByteArray()) }
                    getString(R.string.saved)
                } else {
                    val text = contentResolver.openInputStream(uri)!!.use { it.readNBytes(MAX_FILE).decodeToString() }
                    getString(R.string.loaded, engine.import(text))
                }
            }.getOrElse { if (request == LOAD) getString(R.string.load_failed) else getString(R.string.failed, it.message) }
        }) { message ->
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            rows.bind()
            tell()
        }
    }

    private companion object {
        const val SAVE = 1
        const val LOAD = 2
        const val MAX_FILE = 256 * 1024
    }
}
