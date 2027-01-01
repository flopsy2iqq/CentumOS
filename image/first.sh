#!/system/bin/sh
# Runs once after the first start and sets what no resource can set: the look of the launcher and the colours of the system.
# All of it can be changed later in the settings.
launcher=com.android.launcher3
file=/data/user/0/$launcher/shared_prefs/$launcher.prefs.xml
# The apps that CentumOS brings take the place of these. They only rest, and the settings can wake them.
if [ -f "${1:-/system_ext/etc/centum/resting.txt}" ]; then
    while read -r name; do
        # A name with a slash is only the tile of an app that goes on working for others.
        case "$name" in
            */*) pm disable --user 0 "$name" ;;
            *) pm disable-user --user 0 "$name" ;;
        esac < /dev/null > /dev/null 2>&1
    done < "${1:-/system_ext/etc/centum/resting.txt}"
fi
content update --uri content://$launcher.grid_control/icon_themed --bind boolean_value:b:true
sleep 2
am force-stop $launcher
if [ -f "$file" ]; then
    changed=$(sed -e '/pref_desktop_show_labels/d' -e '/pref_allapps_themed_icons/d' -e 's#<map />#<map></map>#' \
        -e 's#</map>#<boolean name="pref_desktop_show_labels" value="false" /><boolean name="pref_allapps_themed_icons" value="true" /></map>#' "$file")
    printf '%s\n' "$changed" > "$file"
    cmd uimode night yes
    settings put secure theme_customization_overlay_packages '{"android.theme.customization.theme_style":"MONOCHROMATIC"}'
    setprop persist.centum.first done
fi
