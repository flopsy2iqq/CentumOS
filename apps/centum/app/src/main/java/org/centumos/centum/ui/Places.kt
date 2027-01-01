package org.centumos.centum.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import org.centumos.centum.R

/** A page of the phone: an own one, or one of Android. [words] are other names for it, for the search. */
class Place(val id: String, val title: Int, val icon: Int, val words: Int, val intent: (Context) -> Intent) {
    /** Not every phone has every page. */
    fun exists(context: Context) = context.packageManager.resolveActivity(intent(context), 0)?.activityInfo?.exported == true || intent(context).component?.packageName == context.packageName
}

/** Every page that the first page and the search can open. */
object Places {
    private fun android(id: String, title: Int, icon: Int, words: Int, action: String) = Place(id, title, icon, words) { Intent(action) }
    private fun section(id: String, title: Int, icon: Int, words: Int) = Place(id, title, icon, words) { SectionActivity.intent(it, id) }
    private fun own(id: String, title: Int, icon: Int, words: Int, type: Class<*>) = Place(id, title, icon, words) { Intent(it, type) }

    val groups = listOf(
        R.string.g_link to listOf(
            own("wifi", R.string.l_wifi, R.drawable.ic_wifi, R.string.w_wifi, WifiActivity::class.java),
            android("bluetooth", R.string.l_bluetooth, R.drawable.ic_bluetooth, R.string.w_bluetooth, Settings.ACTION_BLUETOOTH_SETTINGS),
            android("sim", R.string.l_sim, R.drawable.ic_sim, R.string.w_sim, Settings.ACTION_NETWORK_OPERATOR_SETTINGS),
            section("net", R.string.s_net, R.drawable.ic_globe, R.string.w_net),
        ),
        R.string.g_view to listOf(
            section("home", R.string.s_home, R.drawable.ic_home, R.string.w_home),
            section("look", R.string.s_look, R.drawable.ic_look, R.string.w_look),
            section("bar", R.string.s_bar, R.drawable.ic_bar, R.string.w_bar),
            section("shade", R.string.s_shade, R.drawable.ic_shade, R.string.w_shade),
        ),
        R.string.g_use to listOf(
            section("screen", R.string.s_screen, R.drawable.ic_screen, R.string.w_screen),
            section("sound", R.string.s_sound, R.drawable.ic_sound, R.string.w_sound),
            section("touch", R.string.s_touch, R.drawable.ic_touch, R.string.w_touch),
            android("notes", R.string.l_notes, R.drawable.ic_bell, R.string.w_notes, "android.settings.NOTIFICATION_SETTINGS"),
        ),
        R.string.g_phone to listOf(
            section("power", R.string.s_power, R.drawable.ic_battery, R.string.w_power),
            own("apps", R.string.l_apps, R.drawable.ic_apps, R.string.w_apps, AppsActivity::class.java),
            own("storage", R.string.l_storage, R.drawable.ic_storage, R.string.w_storage, StorageActivity::class.java),
            section("speed", R.string.s_speed, R.drawable.ic_speed, R.string.w_speed),
            section("life", R.string.s_life, R.drawable.ic_heart, R.string.w_life),
        ),
        R.string.g_self to listOf(
            android("security", R.string.l_security, R.drawable.ic_lock, R.string.w_security, Settings.ACTION_SECURITY_SETTINGS),
            android("privacy", R.string.l_privacy, R.drawable.ic_eye, R.string.w_privacy, Settings.ACTION_PRIVACY_SETTINGS),
            android("place", R.string.l_place, R.drawable.ic_place, R.string.w_place, Settings.ACTION_LOCATION_SOURCE_SETTINGS),
            android("accounts", R.string.l_accounts, R.drawable.ic_person, R.string.w_accounts, Settings.ACTION_SYNC_SETTINGS),
            Place("google", R.string.l_google, R.drawable.ic_cloud, R.string.w_google) { Intent().setClassName("com.google.android.gms", "com.google.android.gms.app.settings.GoogleSettingsActivity") },
        ),
        R.string.g_system to listOf(
            android("language", R.string.l_language, R.drawable.ic_language, R.string.w_language, Settings.ACTION_LOCALE_SETTINGS),
            android("time", R.string.l_time, R.drawable.ic_clock, R.string.w_time, Settings.ACTION_DATE_SETTINGS),
            android("access", R.string.l_access, R.drawable.ic_access, R.string.w_access, Settings.ACTION_ACCESSIBILITY_SETTINGS),
            own("rights", R.string.l_rights, R.drawable.ic_key, R.string.w_rights, RightsActivity::class.java),
            own("about", R.string.l_about, R.drawable.ic_ring, R.string.w_about, AboutActivity::class.java),
            // Without the name of the package this would only lead back here.
            Place("android", R.string.l_android, R.drawable.ic_gear, R.string.w_android) { Intent(Settings.ACTION_SETTINGS).setPackage("com.android.settings") },
        ),
    )

    /** Pages of Android that belong to a section, shown at its end. */
    private val beside = mapOf(
        "net" to listOf(
            android("hotspot", R.string.l_hotspot, R.drawable.ic_wifi, R.string.w_hotspot, "android.settings.TETHER_SETTINGS"),
            android("traffic", R.string.l_traffic, R.drawable.ic_globe, R.string.w_traffic, Settings.ACTION_DATA_USAGE_SETTINGS),
            android("vpn", R.string.l_vpn, R.drawable.ic_key, R.string.w_vpn, Settings.ACTION_VPN_SETTINGS),
            android("plane", R.string.l_plane, R.drawable.ic_globe, R.string.w_plane, Settings.ACTION_AIRPLANE_MODE_SETTINGS),
            android("cast", R.string.l_cast, R.drawable.ic_screen, R.string.w_cast, Settings.ACTION_CAST_SETTINGS),
            android("print", R.string.l_print, R.drawable.ic_note, R.string.w_print, Settings.ACTION_PRINT_SETTINGS),
        ),
        "screen" to listOf(
            android("lock", R.string.l_lock, R.drawable.ic_lock, R.string.w_lock, "android.app.action.SET_NEW_PASSWORD"),
            android("display", R.string.l_display, R.drawable.ic_screen, R.string.w_display, Settings.ACTION_DISPLAY_SETTINGS),
            android("dream", R.string.l_dream, R.drawable.ic_moon, R.string.w_dream, Settings.ACTION_DREAM_SETTINGS),
        ),
        "sound" to listOf(
            android("quiet", R.string.l_quiet, R.drawable.ic_moon, R.string.w_quiet, "android.settings.ZEN_MODE_SETTINGS"),
            android("sounds", R.string.l_sounds, R.drawable.ic_sound, R.string.w_sounds, Settings.ACTION_SOUND_SETTINGS),
            Place("equalizer", R.string.l_equalizer, R.drawable.ic_bar, R.string.w_equalizer) { Intent("android.media.action.DISPLAY_AUDIO_EFFECT_CONTROL_PANEL").putExtra("android.media.extra.AUDIO_SESSION", 0) },
        ),
        "touch" to listOf(android("keyboard", R.string.l_keyboard, R.drawable.ic_touch, R.string.w_keyboard, Settings.ACTION_INPUT_METHOD_SETTINGS)),
        "shade" to listOf(
            android("history", R.string.l_history, R.drawable.ic_bell, R.string.w_history, "android.settings.NOTIFICATION_HISTORY"),
            android("app_notes", R.string.l_app_notes, R.drawable.ic_bell, R.string.w_app_notes, "android.settings.ALL_APPS_NOTIFICATION_SETTINGS"),
        ),
        "power" to listOf(
            android("usage", R.string.l_usage, R.drawable.ic_battery, R.string.w_usage, Intent.ACTION_POWER_USAGE_SUMMARY),
            android("saver", R.string.l_saver, R.drawable.ic_battery, R.string.w_saver, Settings.ACTION_BATTERY_SAVER_SETTINGS),
        ),
        "rights" to listOf(
            android("default_apps", R.string.l_default_apps, R.drawable.ic_apps, R.string.w_default_apps, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            android("rights_over", R.string.l_rights_over, R.drawable.ic_shade, R.string.w_rights_over, Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            android("rights_install", R.string.l_rights_install, R.drawable.ic_plus, R.string.w_rights_install, Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            android("rights_files", R.string.l_rights_files, R.drawable.ic_folder, R.string.w_rights_files, Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION),
            android("rights_notes", R.string.l_rights_notes, R.drawable.ic_bell, R.string.w_rights_notes, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            android("rights_quiet", R.string.l_rights_quiet, R.drawable.ic_moon, R.string.w_rights_quiet, Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
            android("rights_usage", R.string.l_rights_usage, R.drawable.ic_speed, R.string.w_rights_usage, Settings.ACTION_USAGE_ACCESS_SETTINGS),
            android("rights_settings", R.string.l_rights_settings, R.drawable.ic_gear, R.string.w_rights_settings, Settings.ACTION_MANAGE_WRITE_SETTINGS),
            android("rights_alarm", R.string.l_rights_alarm, R.drawable.ic_clock, R.string.w_rights_alarm, Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM),
            android("rights_battery", R.string.l_rights_battery, R.drawable.ic_battery, R.string.w_rights_battery, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            android("developer", R.string.l_developer, R.drawable.ic_key, R.string.w_developer, Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        ),
    )

    fun beside(id: String) = beside[id].orEmpty()
    val all = groups.flatMap { it.second } + listOf(own("load", R.string.load_open, R.drawable.ic_speed, R.string.w_load, LoadActivity::class.java)) + beside.values.flatten()
}
