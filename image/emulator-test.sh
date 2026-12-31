#!/usr/bin/env bash
# Puts the changes of the image into the system partition of an emulator and checks that Android starts with them.
# The emulator must run with -writable-system. Usage: APKS=<folder with the APKs> bash image/emulator-test.sh <screenshots>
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
adb remount -R || true
sleep 5
started
adb root && adb wait-for-device
adb remount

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
adb shell mkdir -p /product/media
adb push -q brand/bootanimation.zip /product/media/bootanimation.zip
adb shell 'restorecon -R /system_ext/priv-app/Centum /system_ext/priv-app/CentumBar /product/overlay /product/media /system_ext/etc/permissions' || true

adb logcat -c || true
adb reboot
sleep 12
for i in 1 2 3; do adb exec-out screencap -p > "$shots/boot-$i.png" 2> /dev/null || true; sleep 4; done
started
sleep 15
adb root && adb wait-for-device
adb shell wm size 720x1600
adb shell wm density 300

failed=0
adb shell dumpsys package org.centumos.bar | grep -m1 'systemui.permission.PLUGIN: granted=true' || { echo "FAILED: no plugin permission"; failed=1; }
adb shell cmd overlay list android | grep -m1 'x.*brand' || { echo "FAILED: the brand overlay is off"; failed=1; }
adb shell cmd uimode night yes
adb shell settings put secure centum_mark 1
adb shell settings put secure centum_battery_bar 1
adb shell settings put secure centum_battery_bar_size 3
adb shell input keyevent HOME
sleep 8
adb exec-out screencap -p > "$shots/system-home.png"
adb shell am start -W -a android.settings.SETTINGS > /dev/null
sleep 4
adb exec-out screencap -p > "$shots/system-settings.png"
adb logcat -d -s CentumBar:V PluginManager:V PluginInstance:V AndroidRuntime:E | tail -n 40
adb logcat -d | grep -E 'CentumBar.*Skipped' && failed=1
exit "$failed"
