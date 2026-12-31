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

adb root && adb wait-for-device
adb shell setenforce 0

ui=$(adb shell pm path com.android.systemui | sed 's/package://' | tr -d '\r' | head -n 1)
settings=$(adb shell pm path com.android.settings | sed 's/package://' | tr -d '\r' | head -n 1)
adb pull -q "$ui" SystemUI.apk
adb pull -q "$settings" Settings.apk
adb pull -q /system/framework/framework-res.apk framework-res.apk
python3 "$here/allow_plugin.py" SystemUI.apk SystemUI-new.apk
cmp SystemUI.apk SystemUI-new.apk | head -n 1 || true
echo "bytes changed: $(cmp -l SystemUI.apk SystemUI-new.apk | wc -l)"
python3 "$here/../brand/make.py" brand
python3 "$here/brand.py" "$tools/aapt2" framework-res.apk brand/wallpaper.png overlays framework-res.apk Settings.apk

# The system partitions of the emulator stay as they are. Folders in memory lie over them until the next start.
over() {
    adb shell "mkdir -p /mnt/centum$1/up /mnt/centum$1/work && chcon --reference=$1 /mnt/centum$1/up; chmod 755 /mnt/centum$1/up
        mount -t overlay overlay -o lowerdir=$1,upperdir=/mnt/centum$1/up,workdir=/mnt/centum$1/work $1"
}
launcher=$(adb shell pm path com.android.launcher3 | sed 's/package://' | tr -d '\r' | head -n 1)
adb pull -q "$launcher" Launcher.apk
python3 "$here/brand.py" "$tools/aapt2" framework-res.apk brand/wallpaper.png overlays Launcher.apk
adb shell 'mkdir -p /mnt/centum && mount -t tmpfs tmpfs /mnt/centum'
over "$(dirname "$(dirname "$ui")")"
over /product/overlay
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
adb shell 'chmod -R a+rX /system_ext/priv-app/Centum /system_ext/priv-app/CentumBar /product/overlay /system_ext/etc/permissions'
# The launcher of the emulator is built with a fixed search bar, the one of CentumOS is not. The launcher only reads its
# layout when it has no data.
mkdir -p search/res/layout
echo '<View xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="1dp"/>' > search/res/layout/search_container_workspace.xml
sed 's/{id}/search/; s/{target}/com.android.launcher3/; s/900/901/' > search/AndroidManifest.xml < <(python3 -c "
import sys; sys.path.insert(0, '$here'); import brand; print(brand.MANIFEST)")
"$tools/aapt2" compile --dir search/res -o search.zip
"$tools/aapt2" link -I framework-res.apk --manifest search/AndroidManifest.xml -o search.apk search.zip
sign search.apk signed.apk
adb push -q signed.apk /product/overlay/CentumTestSearch.apk
adb shell pm clear com.android.launcher3
adb logcat -c || true

adb shell 'stop; setprop sys.boot_completed 0; start'
started
sleep 20
adb shell wm size 720x1600
adb shell wm density 300

failed=0
adb shell dumpsys package org.centumos.bar | grep -m1 'systemui.permission.PLUGIN: granted=true' || { echo "FAILED: no plugin permission"; failed=1; }
adb shell cmd overlay list android | grep -m1 'x.*brand' || { echo "FAILED: the brand overlay is off"; failed=1; }
adb shell cmd uimode night yes
adb shell settings put secure centum_mark 1
adb shell settings put secure centum_battery_bar 1
adb shell settings put secure centum_battery_bar_size 3
adb shell dumpsys battery set level 80
adb shell dumpsys battery set ac 0
adb shell wm dismiss-keyguard
adb shell input keyevent HOME
sleep 8
adb exec-out screencap -p > "$shots/system-home.png"
adb shell content update --uri content://com.android.launcher3.grid_control/icon_themed --bind boolean_value:b:true
sleep 5
adb exec-out screencap -p > "$shots/system-home-mono.png"
adb shell dumpsys battery set level 12
sleep 4
adb exec-out screencap -p > "$shots/system-home-low.png"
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
