package org.centumos.centum.core

import org.centumos.centum.R
import org.centumos.centum.core.Table.GLOBAL
import org.centumos.centum.core.Table.SECURE
import org.centumos.centum.core.Table.SYSTEM

/** Every setting of the app. The screens, the backup file and the tests are built from this list. */
object Catalog {
    const val WOUND_SERVICE = "org.centumos.centum/org.centumos.centum.WoundService"
    const val INFO_SERVICE = "org.centumos.centum/org.centumos.centum.InfoService"
    private const val SYSTEM_UI = "com.android.systemui"

    private fun system(key: String) = AndroidSetting(SYSTEM, key)
    private fun secure(key: String) = AndroidSetting(SECURE, key)
    private fun global(key: String) = AndroidSetting(GLOBAL, key)
    private fun bar(key: String) = AndroidSetting(SECURE, listOf("centum_$key"), addOn = true)
    private fun lineage(table: Table, key: String) = LineageSetting(table, key)
    private fun size(id: String, unit: ResourceUnit, vararg names: String) = Overlay(id, SYSTEM_UI, unit, names.toList())
    private fun options(vararg pairs: Pair<String, Int>) = pairs.map { Option(it.first, it.second) }

    private fun statusIcon(slot: String, title: Int) = Toggle(
        "icon_$slot", title,
        // Android hides these two itself while the list is unset, so keep them hidden when we create the list.
        ListMember(SECURE, "icon_blacklist", slot, ",", unset = listOf("rotate", "headset")),
        defaultOn = true, on = "0", off = "1",
    )

    private val strength = options(
        "0" to R.string.o_off, "1" to R.string.o_weak, "2" to R.string.o_medium, "3" to R.string.o_strong,
    )

    private val FONTS = listOf(
        "centum-onest", "centum-manrope", "centum-golos", "centum-geologica", "centum-unbounded", "centum-mono", "sans-serif",
    )

    private val look = Section("look", R.string.s_look, R.string.s_look_sum, listOf(
        Group(R.string.g_theme, listOf(
            Choice("night", R.string.t_night, CommandSetting(
                "ui_night_mode", mapOf("0" to "auto", "1" to "no", "2" to "yes", "3" to "custom_schedule"),
                fallback = "no", command = "cmd uimode night %s",
            ), "no", options("no" to R.string.o_light, "yes" to R.string.o_dark, "auto" to R.string.o_auto)),
            Toggle("black", R.string.t_black, lineage(SECURE, "berry_black_theme"), false, R.string.d_black),
            ColorPick("accent", R.string.t_accent, ThemeField(
                listOf("android.theme.customization.system_palette", "android.theme.customization.accent_color"),
                mapOf("android.theme.customization.color_source" to "preset"),
            ), options(
                "8A8F98" to R.string.c_pearl, "4E8FD0" to R.string.c_blue, "3E9C93" to R.string.c_teal,
                "5E9B56" to R.string.c_green, "C99A3B" to R.string.c_amber, "CF7358" to R.string.c_coral,
                "C4607F" to R.string.c_pink, "8675C8" to R.string.c_violet,
            ), R.string.d_accent),
            Choice("style", R.string.t_style, ThemeField(listOf("android.theme.customization.theme_style")), "TONAL_SPOT", options(
                "TONAL_SPOT" to R.string.o_style_tonal, "SPRITZ" to R.string.o_style_spritz, "VIBRANT" to R.string.o_style_vibrant,
                "EXPRESSIVE" to R.string.o_style_expressive, "MONOCHROMATIC" to R.string.o_style_mono,
            )),
        )),
        Group(R.string.g_shape, listOf(
            Slider("radius_tiles", R.string.t_radius_tiles, size("radius_tiles", ResourceUnit.DP, "qs_corner_radius"), 28, 0..40, R.string.u_dp, 2),
            Slider("radius_notes", R.string.t_radius_notes, size("radius_notes", ResourceUnit.DP, "notification_corner_radius"), 28, 0..40, R.string.u_dp, 2),
        )),
        Group(R.string.g_text, listOf(
            Choice("font", R.string.t_font, Look("font", FONTS.associateWith(::font), "centum-onest"), "centum-onest", options(
                "centum-onest" to R.string.f_onest, "centum-manrope" to R.string.f_manrope, "centum-golos" to R.string.f_golos,
                "centum-geologica" to R.string.f_geologica, "centum-unbounded" to R.string.f_unbounded,
                "centum-mono" to R.string.f_mono, "sans-serif" to R.string.f_roboto,
            ), R.string.d_font),
            Slider("font_scale", R.string.t_font_scale, system("font_scale"), 100, 85..130, R.string.u_percent, 5, 100),
            Toggle("text_contrast", R.string.t_text_contrast, secure("high_text_contrast_enabled"), false),
            Choice("contrast", R.string.t_contrast, secure("contrast_level"), "0.0",
                options("0.0" to R.string.o_normal, "0.5" to R.string.o_medium, "1.0" to R.string.o_high)),
        )),
        Group(R.string.g_motion, listOf(
            Slider("motion", R.string.t_motion, AndroidSetting(
                GLOBAL, listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale"),
            ), 100, 0..150, R.string.u_percent, 10, 100, R.string.d_motion),
            Toggle("no_blur", R.string.t_no_blur, global("disable_window_blurs"), false, R.string.d_no_blur),
        )),
    ))

    private const val LAUNCHER = "com.android.launcher3"

    private fun icons(background: String, drawing: String) = RootShell.tool(
        "OverlayTool", "centum_icons $LAUNCHER $LAUNCHER:color/themed_icon_background_color 0x1c 0x$background " +
            "$LAUNCHER:color/themed_icon_color 0x1c 0x$drawing",
    ) + themed(true)

    private fun themed(on: Boolean) =
        "content update --uri content://${LauncherSetting.LAUNCHER}/icon_themed --bind boolean_value:b:$on"

    /** Android cuts icons along this path in a square of 100. Running launchers keep the old one, so they start again. */
    private fun mask(path: String) =
        RootShell.tool("OverlayTool", "centum_shape android android:string/config_icon_mask 0x03 ${quote(path)}") +
            "am force-stop $LAUNCHER"

    private fun labels(on: Boolean): List<String> {
        val file = "/data/user/0/$LAUNCHER/shared_prefs/$LAUNCHER.prefs.xml"
        val entry = "<boolean name=\"pref_desktop_show_labels\" value=\"$on\" />"
        return listOf(
            "am force-stop $LAUNCHER",
            "changed=\$(sed -e '/pref_desktop_show_labels/d' -e 's#<map />#<map></map>#' -e 's#</map>#$entry</map>#' $file)",
            "printf '%s\\n' \"\$changed\" > $file",
        )
    }

    private fun font(family: String) = RootShell.tool(
        "OverlayTool", "centum_font android " + listOf("body", "headline").joinToString(" ") {
            "android:string/config_${it}FontFamily 0x03 $family android:string/config_${it}FontFamilyMedium 0x03 $family"
        },
    )

    private val home = Section("home", R.string.s_home, R.string.s_home_sum, listOf(
        Group(R.string.g_clock_look, listOf(
            Choice("clock_look", R.string.t_clock_look, AppValue("clock_look"), "scale", options(
                "scale" to R.string.o_scale, "stack" to R.string.o_stack, "dial" to R.string.o_dial, "quiet" to R.string.o_quiet,
            )),
        )),
        Group(R.string.g_home_icons, listOf(
            Choice("icon_look", R.string.t_icon_look, Look("icon_look", mapOf(
                "line" to icons("00000000", "ffe6e8ec"),
                "glass" to icons("24ffffff", "ffe6e8ec"),
                "dark" to icons("e00c0d10", "ffe6e8ec"),
                "silver" to icons("ffdfe2e7", "ff121317"),
                "colour" to listOf(themed(false)),
            ), "line"), "line", options(
                "line" to R.string.o_line, "glass" to R.string.o_glass, "dark" to R.string.o_graphite,
                "silver" to R.string.o_silver, "colour" to R.string.o_colour,
            ), R.string.d_icon_look),
            Choice("shape", R.string.t_shape, Look("shape", mapOf(
                "pearl" to mask("M50,0C84,0 100,16 100,50C100,84 84,100 50,100C16,100 0,84 0,50C0,16 16,0 50,0Z"),
                "circle" to mask("M50,0A50,50 0 0 1 100,50A50,50 0 0 1 50,100A50,50 0 0 1 0,50A50,50 0 0 1 50,0Z"),
                "leaf" to mask("M20,0L50,0A50,50 0 0 1 100,50L100,80A20,20 0 0 1 80,100L50,100A50,50 0 0 1 0,50L0,20A20,20 0 0 1 20,0Z"),
                "drop" to mask("M50,0A50,50 0 0 1 100,50L100,86A14,14 0 0 1 86,100L50,100A50,50 0 0 1 0,50A50,50 0 0 1 50,0Z"),
                "hexagon" to mask("M43,3Q50,-1 57,3L89,21Q96,25 96,33L96,67Q96,75 89,79L57,97Q50,101 43,97L11,79Q4,75 4,67L4,33Q4,25 11,21Z"),
            ), "pearl"), "pearl", options(
                "pearl" to R.string.o_pearl, "circle" to R.string.o_circle, "leaf" to R.string.o_leaf,
                "drop" to R.string.o_drop, "hexagon" to R.string.o_hexagon,
            )),
            Choice("grid", R.string.t_grid, LauncherSetting("default_grid", "name", "s"), "4_by_5",
                options("4_by_5" to R.string.o_g45, "5_by_5" to R.string.o_g55, "5_by_6" to R.string.o_g56), R.string.d_grid),
            Toggle("labels", R.string.t_labels, Look("labels", mapOf("1" to labels(true), "0" to labels(false)), "0"), false),
        )),
    ))

    private val bar = Section("bar", R.string.s_bar, R.string.s_bar_sum, listOf(
        Group(R.string.g_clock, listOf(
            Choice("clock_pos", R.string.t_clock_pos, lineage(SYSTEM, "status_bar_clock"), "2",
                options("2" to R.string.o_left, "1" to R.string.o_center, "0" to R.string.o_right), R.string.d_clock_pos),
            Toggle("clock_seconds", R.string.t_clock_seconds, secure("clock_seconds"), false, cost = Cost.SMALL),
            Choice("clock_ampm", R.string.t_clock_ampm, lineage(SYSTEM, "status_bar_am_pm"), "2",
                options("2" to R.string.o_hide, "1" to R.string.o_small, "0" to R.string.o_normal)),
            Toggle("clock_hide", R.string.t_clock_hide, lineage(SYSTEM, "status_bar_clock_auto_hide"), false),
            Slider("clock_size", R.string.t_clock_size, size("clock_size", ResourceUnit.SP, "status_bar_clock_size"), 14, 10..18, R.string.u_sp),
            Slider("bar_inset", R.string.t_bar_inset, size("bar_inset", ResourceUnit.DP, "status_bar_left_clock_starting_padding"), 0, 0..64, R.string.u_dp, 4, summary = R.string.d_bar_inset),
        )),
        Group(R.string.g_beside, listOf(
            Choice("mark", R.string.t_mark, bar("mark"), "0",
                options("0" to R.string.o_off, "1" to R.string.o_left, "2" to R.string.o_right)),
            Choice("date", R.string.t_date, bar("date"), "0", options(
                "0" to R.string.o_off, "1" to R.string.o_day_month, "2" to R.string.o_weekday, "3" to R.string.o_weekday_day,
            )),
        )),
        Group(R.string.g_line, listOf(
            Choice("line", R.string.t_line, bar("battery_bar"), "0",
                options("0" to R.string.o_off, "1" to R.string.o_top, "2" to R.string.o_bottom), R.string.d_line),
            Slider("line_size", R.string.t_line_size, bar("battery_bar_size"), 2, 1..6, R.string.u_dp),
            Choice("line_color", R.string.t_line_color, bar("battery_bar_color"), "0",
                options("0" to R.string.o_as_icons, "1" to R.string.o_accent, "2" to R.string.o_by_level)),
            Choice("line_from", R.string.t_line_from, bar("battery_bar_from"), "0",
                options("0" to R.string.o_from_left, "1" to R.string.o_from_center, "2" to R.string.o_from_right)),
        )),
        Group(R.string.g_gesture, listOf(
            Toggle("slide", R.string.t_slide, bar("bar_brightness"), false, R.string.d_slide),
        )),
        Group(R.string.g_battery_icon, listOf(
            Choice("bat_style", R.string.t_bat_style, lineage(SYSTEM, "status_bar_battery_style"), "0",
                options("1" to R.string.o_ring, "0" to R.string.o_icon, "2" to R.string.o_text)),
            Choice("bat_percent", R.string.t_bat_percent, lineage(SYSTEM, "status_bar_show_battery_percent"), "0",
                options("0" to R.string.o_hide, "1" to R.string.o_inside, "2" to R.string.o_beside)),
        )),
        Group(R.string.g_traffic, listOf(
            Choice("traffic", R.string.t_traffic, lineage(SECURE, "network_traffic_mode"), "0", options(
                "0" to R.string.o_off, "2" to R.string.o_down, "1" to R.string.o_up, "3" to R.string.o_both,
            ), cost = Cost.SMALL),
            Choice("traffic_pos", R.string.t_traffic_pos, lineage(SECURE, "network_traffic_position"), "0",
                options("0" to R.string.o_left, "1" to R.string.o_center, "2" to R.string.o_right)),
            Toggle("traffic_hide", R.string.t_traffic_hide, lineage(SECURE, "network_traffic_autohide"), false),
        )),
        Group(R.string.g_icons, listOf(
            statusIcon("alarm_clock", R.string.t_icon_alarm),
            statusIcon("bluetooth", R.string.t_icon_bluetooth),
            statusIcon("vpn", R.string.t_icon_vpn),
            statusIcon("location", R.string.t_icon_location),
            statusIcon("volume", R.string.t_icon_volume),
            statusIcon("zen", R.string.t_icon_zen),
            statusIcon("nfc", R.string.t_icon_nfc),
            statusIcon("cast", R.string.t_icon_cast),
            statusIcon("hotspot", R.string.t_icon_hotspot),
            Toggle("icon_vibrate", R.string.t_icon_vibrate, secure("status_bar_show_vibrate_icon"), false),
        )),
    ))

    private val shade = Section("shade", R.string.s_shade, R.string.s_shade_sum, listOf(
        Group(R.string.g_tiles, listOf(
            Slider("tile_cols", R.string.t_tile_cols, size("tile_cols", ResourceUnit.INTEGER, "quick_settings_num_columns"), 2, 2..4, R.string.u_plain),
            Slider("tile_rows", R.string.t_tile_rows, size("tile_rows", ResourceUnit.INTEGER, "quick_settings_max_rows"), 4, 2..6, R.string.u_plain),
            Slider("tile_quick", R.string.t_tile_quick, size("tile_quick", ResourceUnit.INTEGER, "quick_qs_panel_max_tiles"), 4, 2..8, R.string.u_plain),
            Slider("tile_height", R.string.t_tile_height, size("tile_height", ResourceUnit.DP, "qs_tile_height"), 80, 48..96, R.string.u_dp, 4),
            Slider("tile_gap", R.string.t_tile_gap, size("tile_gap", ResourceUnit.DP, "qs_tile_margin_horizontal", "qs_tile_margin_vertical"), 8, 2..16, R.string.u_dp),
            Slider("tile_text", R.string.t_tile_text, size("tile_text", ResourceUnit.SP, "qs_tile_text_size"), 14, 10..18, R.string.u_sp),
        )),
        Group(R.string.g_panel, listOf(
            Choice("pulldown", R.string.t_pulldown, lineage(SYSTEM, "qs_quick_pulldown"), "0",
                options("0" to R.string.o_off, "1" to R.string.o_right, "2" to R.string.o_left), R.string.d_pulldown),
            Toggle("bright_slider", R.string.t_bright_slider, lineage(SECURE, "qs_show_brightness_slider"), true),
            Toggle("bright_auto", R.string.t_bright_auto, lineage(SECURE, "qs_show_auto_brightness"), true),
            Toggle("media_resume", R.string.t_media_resume, secure("qs_media_resumption"), true, R.string.d_media_resume),
        )),
        Group(R.string.g_notes, listOf(
            Toggle("heads_up", R.string.t_heads_up, global("heads_up_notifications_enabled"), true),
            Choice("edge", R.string.t_edge, bar("edge"), "0",
                options("0" to R.string.o_off, "1" to R.string.o_accent, "2" to R.string.o_app_color), R.string.d_edge),
            Toggle("cooldown", R.string.t_cooldown, system("notification_cooldown_enabled"), true, R.string.d_cooldown),
            Toggle("note_history", R.string.t_note_history, secure("notification_history_enabled"), false),
            Toggle("snooze", R.string.t_snooze, secure("show_notification_snooze"), false),
            Toggle("bubbles", R.string.t_bubbles, secure("notification_bubbles"), true),
        )),
    ))

    private val screen = Section("screen", R.string.s_screen, R.string.s_screen_sum, listOf(
        Group(R.string.g_lock, listOf(
            Toggle("lock_notes", R.string.t_lock_notes, secure("lock_screen_show_notifications"), true),
            Toggle("lock_private", R.string.t_lock_private, secure("lock_screen_allow_private_notifications"), true),
            Toggle("lock_silent", R.string.t_lock_silent, secure("lock_screen_show_silent_notifications"), true),
            Toggle("lock_clock", R.string.t_lock_clock, secure("lockscreen_use_double_line_clock"), true),
            Toggle("lock_art", R.string.t_lock_art, bar("cover"), false, R.string.d_lock_art),
            Toggle("lock_charge", R.string.t_lock_charge, bar("lock_charge"), false),
            Choice("lock_after", R.string.t_lock_after, secure("lock_screen_lock_after_timeout"), "5000", options(
                "0" to R.string.o_at_once, "5000" to R.string.o_5s, "30000" to R.string.o_30s, "300000" to R.string.o_5m,
            )),
        )),
        Group(R.string.g_wake, listOf(
            Toggle("tap_wake", R.string.t_tap_wake, secure("double_tap_to_wake"), false, cost = Cost.SMALL),
            Toggle("tap_sleep_bar", R.string.t_tap_sleep_bar, lineage(SYSTEM, "double_tap_sleep_gesture"), true),
            Toggle("volume_wake", R.string.t_volume_wake, lineage(SYSTEM, "volume_wake_screen"), false),
            Toggle("proximity", R.string.t_proximity, lineage(SYSTEM, "proximity_on_wake"), false, R.string.d_proximity),
        )),
        Group(R.string.g_light, listOf(
            Choice("timeout", R.string.t_timeout, system("screen_off_timeout"), "30000", options(
                "15000" to R.string.o_15s, "30000" to R.string.o_30s, "60000" to R.string.o_1m,
                "120000" to R.string.o_2m, "600000" to R.string.o_10m,
            )),
            Toggle("auto_bright", R.string.t_auto_bright, system("screen_brightness_mode"), false),
            Toggle("extra_dim", R.string.t_extra_dim, secure("reduce_bright_colors_activated"), false),
            Slider("extra_dim_level", R.string.t_extra_dim_level, secure("reduce_bright_colors_level"), 50, 0..90, R.string.u_percent, 10),
            Toggle("rotate", R.string.t_rotate, system("accelerometer_rotation"), false),
            Toggle("rotate_hint", R.string.t_rotate_hint, secure("show_rotation_suggestions"), true),
        )),
        Group(R.string.g_color, listOf(
            Toggle("night_light", R.string.t_night_light, secure("night_display_activated"), false),
            Slider("night_warm", R.string.t_night_warm, secure("night_display_color_temperature"), 2900, 2600..4000, R.string.u_kelvin, 100),
            Toggle("mono", R.string.t_mono, AndroidSetting(
                SECURE, listOf("accessibility_display_daltonizer_enabled"), mapOf("accessibility_display_daltonizer" to "0"),
            ), false, R.string.d_mono),
        )),
    ))

    private val touch = Section("touch", R.string.s_touch, R.string.s_touch_sum, listOf(
        Group(R.string.g_nav, listOf(
            Choice("nav", R.string.t_nav, CommandSetting(
                "navigation_mode", mapOf("0" to "threebutton", "1" to "twobutton", "2" to "gestural"), fallback = "threebutton",
                command = "cmd overlay enable-exclusive --user 0 --category com.android.internal.systemui.navbar.%s",
            ), "threebutton", options("gestural" to R.string.o_gestures, "threebutton" to R.string.o_buttons)),
            Toggle("nav_hint", R.string.t_nav_hint, lineage(SYSTEM, "navigation_bar_hint"), true),
            Slider("back_left", R.string.t_back_left, secure("back_gesture_inset_scale_left"), 100, 50..150, R.string.u_percent, 10, 100),
            Slider("back_right", R.string.t_back_right, secure("back_gesture_inset_scale_right"), 100, 50..150, R.string.u_percent, 10, 100),
            Toggle("one_hand", R.string.t_one_hand, secure("one_handed_mode_enabled"), false),
            Slider("long_press", R.string.t_long_press, secure("long_press_timeout"), 400, 250..700, R.string.u_ms, 50),
        )),
        Group(R.string.g_power_key, listOf(
            Toggle("camera_key", R.string.t_camera_key, secure("camera_double_tap_power_gesture_disabled"), true, on = "0", off = "1"),
            Toggle("torch_key", R.string.t_torch_key, lineage(SYSTEM, "torch_long_press_power_gesture"), false),
            Choice("torch_off", R.string.t_torch_off, lineage(SYSTEM, "torch_long_press_power_timeout"), "0", options(
                "0" to R.string.o_never, "60" to R.string.o_1m, "300" to R.string.o_5m, "600" to R.string.o_10m,
            )),
            Toggle("reboot_menu", R.string.t_reboot_menu, lineage(SECURE, "advanced_reboot"), false),
            Toggle("sos", R.string.t_sos, secure("emergency_gesture_enabled"), true),
        )),
        Group(R.string.g_volume_key, listOf(
            Toggle("vol_music", R.string.t_vol_music, lineage(SYSTEM, "volbtn_music_controls"), true),
            Toggle("vol_answer", R.string.t_vol_answer, lineage(SYSTEM, "volume_answer_call"), false),
            Toggle("vol_swap", R.string.t_vol_swap, lineage(SYSTEM, "swap_volume_keys_on_rotation"), false),
            Toggle("vol_left", R.string.t_vol_left, lineage(SECURE, "volume_panel_on_left"), false),
            Choice("vol_hush", R.string.t_vol_hush, secure("volume_hush_gesture"), "1",
                options("0" to R.string.o_off, "1" to R.string.o_vibrate, "2" to R.string.o_mute)),
            Toggle("shot_part", R.string.t_shot_part, lineage(SYSTEM, "click_partial_screenshot"), false),
        )),
    ))

    private val sound = Section("sound", R.string.s_sound, R.string.s_sound_sum, listOf(
        Group(R.string.g_sounds, listOf(
            Toggle("touch_sound", R.string.t_touch_sound, system("sound_effects_enabled"), true),
            Toggle("dial_tone", R.string.t_dial_tone, system("dtmf_tone"), true),
            Toggle("lock_sound", R.string.t_lock_sound, system("lockscreen_sounds_enabled"), true),
            Toggle("charge_sound", R.string.t_charge_sound, secure("charging_sounds_enabled"), true),
            Toggle("rising", R.string.t_rising, system("apply_ramping_ringer"), false),
            Toggle("master_mono", R.string.t_master_mono, system("master_mono"), false, R.string.d_master_mono),
        )),
        Group(R.string.g_music, listOf(
            Choice("pulse", R.string.t_pulse, bar("pulse"), "0", options(
                "0" to R.string.o_off, "1" to R.string.o_lock, "2" to R.string.o_nav, "3" to R.string.o_everywhere,
            ), R.string.d_pulse, cost = Cost.SMALL),
        )),
        Group(R.string.g_vibration, listOf(
            Toggle("charge_vibe", R.string.t_charge_vibe, secure("charging_vibration_enabled"), true),
            Choice("vibe_touch", R.string.t_vibe_touch, system("haptic_feedback_intensity"), "2", strength),
            Choice("vibe_ring", R.string.t_vibe_ring, system("ring_vibration_intensity"), "2", strength),
            Choice("vibe_note", R.string.t_vibe_note, system("notification_vibration_intensity"), "2", strength),
        )),
    ))

    private val power = Section("power", R.string.s_power, R.string.s_power_sum, listOf(
        Group(R.string.g_charge, listOf(
            Slider("charge_limit", R.string.t_charge_limit, AppValue("charge_limit", ChargeSwitch.paths), 100, 60..100, R.string.u_percent, 5, summary = R.string.d_charge_limit),
            Toggle("charge_cool", R.string.t_charge_cool, AppValue("charge_cool", ChargeSwitch.paths), false, R.string.d_charge_cool),
        )),
        Group(R.string.g_saver, listOf(
            Slider("saver_at", R.string.t_saver_at, global("low_power_trigger_level"), 0, 0..50, R.string.u_percent, 5, summary = R.string.d_saver_at),
            Toggle("saver_off", R.string.t_saver_off, global("low_power_sticky_auto_disable_enabled"), true),
            Toggle("adaptive", R.string.t_adaptive, global("adaptive_battery_management_enabled"), true),
            Toggle("restrict", R.string.t_restrict, global("app_auto_restriction_enabled"), true),
        )),
        Group(R.string.g_radio, listOf(
            Toggle("data_on", R.string.t_data_on, global("mobile_data_always_on"), true, R.string.d_data_on, cost = Cost.SMALL),
            Toggle("wifi_scan", R.string.t_wifi_scan, global("wifi_scan_always_enabled"), false, R.string.d_scan, cost = Cost.SMALL),
            Toggle("ble_scan", R.string.t_ble_scan, global("ble_scan_always_enabled"), false, R.string.d_scan, cost = Cost.SMALL),
            Toggle("wifi_wake", R.string.t_wifi_wake, global("wifi_wakeup_enabled"), false, cost = Cost.SMALL),
        )),
    ))

    private const val BOOST_MS = "/sys/devices/system/cpu/cpu_boost/input_boost_ms"
    private const val BOOST_TOP = "/dev/stune/top-app/schedtune.boost"
    private const val SWAPPINESS = "/proc/sys/vm/swappiness"

    private val speed = Section("speed", R.string.s_speed, R.string.s_speed_sum, listOf(
        Group(R.string.g_mode, listOf(
            Choice("mode", R.string.t_mode, Nodes("mode", mapOf(
                "eco" to mapOf(BOOST_MS to "40", BOOST_TOP to "0", SWAPPINESS to "160"),
                "balance" to mapOf(BOOST_MS to "120", BOOST_TOP to "10", SWAPPINESS to "160"),
                "max" to mapOf(BOOST_MS to "250", BOOST_TOP to "25", SWAPPINESS to "100"),
            )), "balance", options("eco" to R.string.o_eco, "balance" to R.string.o_balance, "max" to R.string.o_max), R.string.d_mode),
        )),
        Group(R.string.g_memory, listOf(
            Choice("freeze", R.string.t_freeze, global("cached_apps_freezer"), "device_default", options(
                "device_default" to R.string.o_auto, "enabled" to R.string.o_on, "disabled" to R.string.o_off,
            ), R.string.d_freeze),
        )),
        Group(R.string.g_info, listOf(
            Toggle("info", R.string.t_info, ListMember(
                SECURE, "enabled_accessibility_services", INFO_SERVICE, ":", mapOf("accessibility_enabled" to "1"),
            ), false, R.string.d_info, cost = Cost.SMALL),
            Choice("info_place", R.string.t_info_place, AppValue("info_place"), "top",
                options("top" to R.string.o_top, "bottom" to R.string.o_bottom)),
        )),
    ))

    private val net = Section("net", R.string.s_net, R.string.s_net_sum, listOf(
        Group(R.string.g_dns, listOf(
            Choice("dns", R.string.t_dns, PrivateDns, "opportunistic", options(
                "opportunistic" to R.string.o_auto, "off" to R.string.o_off, "dns.adguard-dns.com" to R.string.o_dns_adguard,
                "dns.quad9.net" to R.string.o_dns_quad9, "one.one.one.one" to R.string.o_dns_cloudflare,
            ), R.string.d_dns),
        )),
        Group(R.string.g_privacy, listOf(
            Toggle("clip", R.string.t_clip, secure("clipboard_show_access_notifications"), true),
            Toggle("password", R.string.t_password, system("show_password"), true),
            Choice("usb", R.string.t_usb, lineage(GLOBAL, "trust_restrict_usb"), "0",
                options("0" to R.string.o_always, "1" to R.string.o_unlocked, "2" to R.string.o_never)),
            Toggle("guests", R.string.t_guests, global("user_switcher_enabled"), false),
        )),
    ))

    private val life = Section("life", R.string.s_life, R.string.s_life_sum, listOf(
        Group(R.string.g_wound, listOf(
            Toggle("wound", R.string.t_wound, ListMember(
                SECURE, "enabled_accessibility_services", WOUND_SERVICE, ":", mapOf("accessibility_enabled" to "1"),
            ), false, R.string.d_wound),
            Choice("wound_corner", R.string.t_wound_corner, AppValue("wound_corner"), "tl", options(
                "tl" to R.string.o_top_left, "tr" to R.string.o_top_right, "bl" to R.string.o_bottom_left, "br" to R.string.o_bottom_right,
            )),
            Slider("wound_width", R.string.t_wound_width, AppValue("wound_width"), 48, 16..200, R.string.u_dp, 4),
            Slider("wound_height", R.string.t_wound_height, AppValue("wound_height"), 48, 16..200, R.string.u_dp, 4),
        )),
    ))

    val sections = listOf(home, look, bar, shade, screen, touch, sound, power, speed, net, life)
    val items = sections.flatMap { it.items }

    fun item(id: String): Item = items.first { it.id == id }
    fun section(id: String): Section = sections.first { it.id == id }
}
