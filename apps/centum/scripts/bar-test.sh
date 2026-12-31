#!/usr/bin/env bash
# Loads the add-on into SystemUI, turns every part on and takes screenshots.
# Usage: APKS=<folder with the APKs> bash scripts/bar-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"

put() { adb shell settings put secure "centum_$1" "$2"; }
fail() { echo "FAILED: $1"; failed=1; }
failed=0

adb shell dumpsys package org.centumos.bar | grep -m1 'systemui.permission.PLUGIN: granted=true' || fail "no plugin permission"
adb shell dumpsys battery set level 62
adb shell dumpsys battery set ac 0
adb shell cmd uimode night yes
adb logcat -c
adb shell pkill -f com.android.systemui
sleep 12
put mark 1; put date 3; put battery_bar 1; put battery_bar_size 3; put battery_bar_color 1; put bar_brightness 1
adb shell input keyevent HOME
shot bar-home 4
put mark 2; put battery_bar 2; put battery_bar_from 1; put battery_bar_color 2; put date 1
adb shell cmd uimode night no
adb shell am start -W -n org.centumos.centum/.ui.MainActivity > /dev/null
shot bar-light 5

echo "== Brightness gesture"
adb shell settings put system screen_brightness_mode 0
adb shell settings put system screen_brightness 60
adb shell input swipe 250 14 620 14 400
sleep 1
now=$(adb shell settings get system screen_brightness | tr -d '\r')
echo "brightness 60 became $now"
[ "$now" -gt 100 ] || fail "sliding does not change the brightness"
adb shell input swipe 360 10 360 1000 250
shot bar-shade 2
adb shell cmd statusbar collapse

echo "== Light for a notification"
put edge 1
adb shell cmd uimode night yes
adb shell input keyevent HOME
sleep 5
# The light lasts for two seconds, so its window is looked up before the slow picture.
lit=$(adb shell "su shell cmd notification post -t Centum note 'The edges light up' > /dev/null; sleep 0.3; dumpsys window windows | grep -c CentumEdge; screencap -p /data/local/tmp/e1.png" | tr -d '\r')
[ "$lit" != 0 ] || fail "no light for a notification"
adb pull -q /data/local/tmp/e1.png "$shots/bar-edge.png"
sleep 3
left=$(adb shell dumpsys window windows | grep -c CentumEdge || true)
[ "$left" = 0 ] || fail "the light window stays"

echo "== Lock screen and music"
adb shell settings put secure lock_screen_lock_after_timeout 0
put pulse 3; put lock_charge 1; put cover 1
adb shell dumpsys battery set ac 1
adb shell locksettings set-disabled false
adb shell input keyevent POWER
sleep 2
adb shell input keyevent WAKEUP
sleep 2
instrument ToneTest &
shot bar-lock 6
wait
adb shell wm dismiss-keyguard
sleep 2
instrument ToneTest &
shot bar-music 6
adb shell dumpsys audio | grep -E 'state:started' | head -n 5 || true
adb shell dumpsys window windows | grep -E 'Window #.*(Navigation|Taskbar)' || true
wait
sleep 3
shot bar-silence 1

echo "== Log"
adb logcat -d -s CentumBar:V PluginInstance:V PluginManager:V PluginActionManager:V AndroidRuntime:E | tail -n 60
adb logcat -d | grep -E 'FATAL EXCEPTION|CentumBar.*Skipped' && fail "errors in the log"
exit "$failed"
