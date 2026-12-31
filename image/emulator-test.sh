#!/usr/bin/env bash
# Puts the changes of the image into the system partition of an emulator and checks that Android starts with them.
# Usage: APKS=<folder with the APKs> bash image/emulator-test.sh <screenshots>
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
mkdir -p "$1"
shots=$(cd "$1" && pwd)
apks=$(cd "$APKS" && pwd)
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -n 1)
work=$(mktemp -d)
cd "$work"

started() {
    adb wait-for-device
    timeout 240 adb shell 'while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 2; done'
}
openssl req -x509 -newkey rsa:2048 -nodes -days 100 -subj /CN=Test -keyout key.pem -out cert.pem 2> /dev/null
openssl pkcs8 -topk8 -nocrypt -in key.pem -outform DER -out key.pk8
sign() {
    "$tools/zipalign" -f 4 "$1" aligned.apk
    "$tools/apksigner" sign --min-sdk-version 34 --key key.pk8 --cert cert.pem --out "$2" aligned.apk
}

# The connection breaks for a moment while adbd starts again as root.
as_root() {
    for _ in $(seq 20); do
        adb root || true
        sleep 2
        [ "$(adb shell id -u 2> /dev/null | tr -d '\r')" = 0 ] && return
    done
    echo "No root on the emulator"
    return 1
}
as_root
adb shell setenforce 0

ui=$(adb shell pm path com.android.systemui | sed 's/package://' | tr -d '\r' | head -n 1)
settings=$(adb shell pm path com.android.settings | sed 's/package://' | tr -d '\r' | head -n 1)
adb pull -q "$ui" SystemUI.apk
adb pull -q "$settings" Settings.apk
adb pull -q /system/framework/framework-res.apk framework-res.apk
python3 "$here/allow_plugin.py" SystemUI.apk SystemUI-new.apk
cmp SystemUI.apk SystemUI-new.apk | head -n 1 || true
echo "bytes changed: $(cmp -l SystemUI.apk SystemUI-new.apk | wc -l)"
python3 "$here/../brand/wallpaper.py" brand/walls brand/wallpaper.png
python3 "$here/../brand/icons.py" icons
python3 "$here/../brand/fonts.py" fonts
python3 "$here/add_fonts.py" fonts/families.xml - fonts-new.xml

# The system partitions of the emulator stay as they are. Folders in memory lie over them until the next start.
over() {
    adb shell "mkdir -p /mnt/centum$1/up /mnt/centum$1/work && chcon --reference=$1 /mnt/centum$1/up; chmod 755 /mnt/centum$1/up
        mount -t overlay overlay -o lowerdir=$1,upperdir=/mnt/centum$1/up,workdir=/mnt/centum$1/work $1"
}
launcher=$(adb shell pm path com.android.launcher3 | sed 's/package://' | tr -d '\r' | head -n 1)
adb pull -q "$launcher" Launcher.apk
python3 "$here/brand.py" "$tools/aapt2" framework-res.apk brand/wallpaper.png icons overlays framework-res.apk Settings.apk Launcher.apk
adb shell 'mkdir -p /mnt/centum && mount -t tmpfs tmpfs /mnt/centum'
over "$(dirname "$(dirname "$ui")")"
over /product/overlay
over /product/etc
adb shell '[ -d /product/fonts ]' && over /product/fonts || over /product
adb shell mkdir -p /product/fonts
for file in fonts/*.ttf; do adb push -q "$file" "/product/fonts/$(basename "$file")"; done
adb push -q fonts-new.xml /product/etc/fonts_customization.xml
over /system_ext/etc/permissions
[ "$(dirname "$(dirname "$ui")")" = /system_ext/priv-app ] || over /system_ext/priv-app

adb push -q SystemUI-new.apk "$ui"
for pair in Centum:app-release-unsigned CentumBar:bar-release-unsigned; do
    sign "$apks/${pair#*:}.apk" signed.apk
    adb shell mkdir -p "/system_ext/priv-app/${pair%%:*}"
    adb push -q signed.apk "/system_ext/priv-app/${pair%%:*}/${pair%%:*}.apk"
done
adb push -q "$here/privapp-centum.xml" /system_ext/etc/permissions/privapp-centum.xml
for overlay in overlays/*.apk; do
    sign "$overlay" signed.apk
    adb push -q signed.apk "/product/overlay/$(basename "$overlay")"
done
adb shell 'chmod -R a+rX /product/fonts /product/etc/fonts_customization.xml /system_ext/priv-app/Centum /system_ext/priv-app/CentumBar /product/overlay /system_ext/etc/permissions'
# The launcher of the emulator is built with a fixed search bar, the one of CentumOS is not. The launcher only reads its
# layout when it has no data.
mkdir -p search/res/layout
# These old apps of the emulator have flat pictures, which no launcher can redraw. Apps on a phone have layered icons.
for package in dialer messaging contacts calendar deskclock; do
    path=$(adb shell pm path "com.android.$package" | sed 's/package://' | tr -d '\r' | head -n 1)
    [ -n "$path" ] || continue
    adb pull -q "$path" "$package.apk"
    python3 "$here/layered_icon.py" "$tools/aapt2" framework-res.apk "$package.apk" "$package-icon.apk"
    sign "$package-icon.apk" signed.apk
    adb push -q signed.apk "/product/overlay/CentumTest-$package.apk"
done
echo '<View xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="1dp"/>' > search/res/layout/search_container_workspace.xml
sed 's/{id}/search/; s/{target}/com.android.launcher3/; s/900/901/' > search/AndroidManifest.xml < <(python3 -c "
import sys; sys.path.insert(0, '$here'); import brand; print(brand.MANIFEST)")
"$tools/aapt2" compile --dir search/res -o search.zip
"$tools/aapt2" link -I framework-res.apk --manifest search/AndroidManifest.xml -o search.apk search.zip
sign search.apk signed.apk
adb push -q signed.apk /product/overlay/CentumTestSearch.apk
# The size has to be right before the launcher starts for the first time, or it moves everything to another grid.
# Android also derives the memory for pictures in widgets from it.
adb shell wm size 720x1600
adb shell wm density 300
adb shell pm clear com.android.launcher3
adb logcat -c || true

adb shell 'stop; setprop sys.boot_completed 0; start'
started
sleep 20

failed=0
adb shell dumpsys package org.centumos.bar | grep -m1 'systemui.permission.PLUGIN: granted=true' || { echo "FAILED: no plugin permission"; failed=1; }
for name in config_bodyFontFamily config_headlineFontFamily; do
    echo "$name: $(adb shell cmd overlay lookup android "android:string/$name")"
done
echo "headings of the settings: $(adb shell cmd overlay lookup com.android.settings com.android.settings:string/settingslib_config_headlineFontFamily)"
"$tools/aapt2" dump resources Settings.apk | grep -A3 'string/settingslib_config_headlineFontFamily' || true
"$tools/aapt2" dump resources framework-res.apk | grep -A3 'string/config_headlineFontFamily' || true
adb shell cmd overlay list android | grep -m1 'x.*brand' || { echo "FAILED: the brand overlay is off"; failed=1; }
adb shell cmd uimode night yes
adb shell settings put secure centum_mark 1
adb shell settings put secure centum_battery_bar 1
adb shell settings put secure centum_battery_bar_size 3
adb shell dumpsys battery set level 72
adb shell dumpsys battery set ac 0
adb shell wm dismiss-keyguard
shot() { sleep "${2:-6}"; adb exec-out screencap -p > "$shots/$1.png"; }
adb push -q "$here/first.sh" /data/local/tmp/first.sh
adb shell sh /data/local/tmp/first.sh
adb shell cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural
adb shell input keyevent HOME
shot home-scale 8

# The other looks, set the way the app does it.
prefs=/data/user/0/org.centumos.centum/shared_prefs
owner=$(adb shell stat -c %u:%g /data/user/0/org.centumos.centum | tr -d '\r')
clock() {
    adb shell am force-stop org.centumos.centum
    adb shell "mkdir -p $prefs; echo '<map><string name=\"value.clock_look\">$1</string></map>' > $prefs/centum.xml; chown -R $owner $prefs; restorecon -R $prefs"
    adb shell am broadcast -n org.centumos.centum/.BatteryLevel > /dev/null
}
overlay() { adb shell "CLASSPATH=\$(pm path org.centumos.centum | cut -d: -f2) app_process /system/bin org.centumos.centum.core.OverlayTool $1"; }
icons() { overlay "centum_icons com.android.launcher3 com.android.launcher3:color/themed_icon_background_color 0x1c 0x$1 com.android.launcher3:color/themed_icon_color 0x1c 0x$2"; }
wall() { # number of the picture in the row
    adb shell am start -W -S -n org.centumos.centum/.ui.SectionActivity --es section home > /dev/null
    sleep 3
    adb shell input tap $((120 + ($1 - 1) * 202)) 380
    sleep 3
    adb shell input keyevent HOME
}
clock stack; icons 24ffffff ffe6e8ec; wall 2; shot home-stack
adb shell am start -W -S -n org.centumos.centum/.ui.SectionActivity --es section home > /dev/null
shot page-home 4
overlay "centum_shape android android:string/config_icon_mask 0x03 'M20,0L50,0A50,50 0 0 1 100,50L100,80A20,20 0 0 1 80,100L50,100A50,50 0 0 1 0,50L0,20A20,20 0 0 1 20,0Z'"
adb shell am force-stop com.android.launcher3
clock dial; icons e00c0d10 ffe6e8ec; wall 3; shot home-dial
clock quiet; icons ffdfe2e7 ff121317; adb shell cmd overlay disable --user 0 com.android.shell:centum_shape; adb shell am force-stop com.android.launcher3
wall 1; shot home-quiet
adb shell input swipe 360 1300 360 400 200
shot all-apps 3
adb shell am start -W -a android.settings.SETTINGS > /dev/null
sleep 4
adb exec-out screencap -p > "$shots/system-settings.png"
echo "== Readings and SIM card"
adb shell dumpsys package org.centumos.centum | grep -m1 'ACCESS_FPS_COUNTER: granted=true' || { echo "FAILED: no frame counter"; failed=1; }
adb shell settings put secure enabled_accessibility_services org.centumos.centum/org.centumos.centum.InfoService
adb shell settings put secure accessibility_enabled 1
sleep 3
adb shell 'input swipe 360 1200 360 500 900; input swipe 360 500 360 1200 900; screencap -p /data/local/tmp/info.png'
adb pull -q /data/local/tmp/info.png "$shots/system-readings.png"
adb shell 'CLASSPATH=$(pm path org.centumos.centum | cut -d: -f2) app_process /system/bin org.centumos.centum.core.SimTool show' || { echo "FAILED: SIM tool"; failed=1; }
adb logcat -d -s CentumBar:V PluginManager:V PluginInstance:V AndroidRuntime:E | tail -n 40
adb logcat -d | grep -E 'CentumBar.*Skipped' && failed=1
exit "$failed"
