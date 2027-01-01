#!/usr/bin/env bash
# Checks what the pages of the settings read and change, and looks at each of them.
# Usage: APKS=<folder with the APKs> bash scripts/front-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
app=org.centumos.centum
adb logcat -c
result=$(instrument PagesTest)
echo "$result"
adb logcat -d -s CentumTest:V
grep -q "OK (" <<< "$result" || fail "pages"
adb shell wm size; adb shell dumpsys battery unplug; adb shell dumpsys battery set level 64

page() { adb shell am start -W -n "$app/.ui.$1" "${@:3}" > /dev/null; shot "$2" "${wait:-2}"; }
look() { # suffix
    adb shell am force-stop $app
    adb shell am start -W -n $app/.ui.MainActivity | grep -E 'TotalTime|Error' || true
    shot "front-$1" 4
    adb shell input swipe 360 1200 360 300 300; shot "front-more-$1" 1
    adb shell input swipe 360 1200 360 300 300; shot "front-end-$1" 1
    page WifiActivity "wifi-$1"
    wait=5 page AppsActivity "apps-$1"
    page AppActivity "app-$1" --es name com.android.contacts
    adb shell input swipe 360 1200 360 300 300; shot "app-more-$1" 1
    page StorageActivity "storage-$1"
    page AboutActivity "about-$1"
    page RightsActivity "rights-$1"
    for section in sound screen; do page SectionActivity "$section-$1" --es section $section; done
    wait=9 page SectionActivity "power-$1" --es section power
}
adb shell cmd uimode night no
look day
tap "Who takes the battery"; shot eaters 7
adb shell cmd locale set-app-locales $app --user 0 --locales ru
adb shell cmd uimode night yes
look night

echo "== The search"
adb shell am force-stop $app; adb shell am start -W -n $app/.ui.MainActivity > /dev/null; sleep 3
find() { tap "Поиск по настройкам"; sleep 1; adb shell input text "$1"; shot "find-$2" 2; adb shell input keyevent BACK; adb shell input keyevent BACK; sleep 1; }
find wifi wifi
# "яркость" and "батарея", typed in the Latin layout
find "zhrjcnm" brightness
find "contacts" app
find "qqqqq" nothing
adb shell dumpsys battery reset

echo "== The gear"
adb shell cmd package resolve-activity -a android.settings.SETTINGS | grep -E "packageName|name=" | head -4
finish CentumTest
