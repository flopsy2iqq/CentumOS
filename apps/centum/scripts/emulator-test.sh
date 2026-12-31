#!/usr/bin/env bash
# Runs the device tests and takes screenshots on a running emulator that allows "adb root".
# Usage: bash scripts/emulator-test.sh <folder for screenshots>
set -euo pipefail
cd "$(dirname "$0")/.."
shots=$1
mkdir -p "$shots"

adb root
adb wait-for-device
adb shell setenforce 0
# The size of the OnePlus Nord N100 screen.
adb shell wm size 720x1600
adb shell wm density 300
adb shell settings put global hidden_api_policy 1
# A root shell on a local port of the emulator, because its su does not serve apps.
adb shell "nohup toybox nc -s 127.0.0.1 -p 8765 -L sh > /dev/null 2>&1 &"

apk=app/build/outputs/apk
adb install -r -g "$apk/debug/app-debug.apk"
adb install -r -g "$apk/androidTest/debug/app-debug-androidTest.apk"

adb logcat -c
result=$(adb shell am instrument -w org.centumos.centum.test/androidx.test.runner.AndroidJUnitRunner)
echo "$result"
adb logcat -d -s CentumTest:V AndroidRuntime:E

shot() { sleep 3; adb exec-out screencap -p > "$shots/$1.png"; }
for theme in no yes; do
  adb shell cmd uimode night "$theme"
  adb shell am start -W -n org.centumos.centum/.ui.MainActivity > /dev/null
  shot "main-$theme"
  for section in look bar shade screen touch sound power speed net life; do
    adb shell am start -W -n org.centumos.centum/.ui.SectionActivity --es section "$section" > /dev/null
    shot "$section-$theme"
    adb shell input keyevent BACK
  done
  adb shell am start -W -n org.centumos.centum/.ui.LoadActivity > /dev/null
  sleep 5
  shot "load-$theme"
  adb shell input keyevent BACK
done

# The shield over the damaged corner.
adb shell settings put secure enabled_accessibility_services org.centumos.centum/org.centumos.centum.WoundService
adb shell settings put secure accessibility_enabled 1
sleep 3
adb shell dumpsys window windows | grep -m1 -A3 CentumWound || { echo "The shield did not appear"; exit 1; }

grep -q "OK (" <<< "$result"
