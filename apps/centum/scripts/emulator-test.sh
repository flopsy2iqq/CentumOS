#!/usr/bin/env bash
# Changes every setting, reads it back and undoes it, then takes screenshots of all pages.
# Usage: APKS=<folder with the APKs> bash scripts/emulator-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"

adb logcat -c
result=$(instrument AllSettingsTest)
echo "$result"
adb logcat -d -s CentumTest:V AndroidRuntime:E

for theme in no yes; do
  adb shell cmd uimode night "$theme"
  adb shell am start -W -n org.centumos.centum/.ui.MainActivity > /dev/null
  shot "main-$theme"
  for section in home look bar shade screen touch sound power speed net life; do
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
