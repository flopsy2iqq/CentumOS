#!/usr/bin/env bash
# Lets alarms and timers ring and looks at every page of the clock.
# Usage: APKS=<folder with the APKs> bash scripts/clock-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
app=org.centumos.clock
adb install -r -g "$APKS/clock-debug.apk"
adb install -r -g "$APKS/clock-debug-androidTest.apk"
adb shell settings put system time_12_24 24
adb logcat -c

echo "== Alarms that ring"
adb shell am start -W -n $app/.ClockActivity | grep -E 'TotalTime|Error' || true
shot clock-empty 2
result=$(adb shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner)
echo "$result"
grep -q "OK (" <<< "$result" || fail "alarms"

echo "== Pages"
adb shell am start -n $app/.AskActivity -a android.intent.action.SET_ALARM --ei android.intent.extra.alarm.HOUR 7 --ei android.intent.extra.alarm.MINUTES 30 --es android.intent.extra.alarm.MESSAGE Work --ez android.intent.extra.alarm.SKIP_UI true > /dev/null; sleep 1
adb shell am start -W -n $app/.ClockActivity > /dev/null; sleep 1
tap "New alarm"; sleep 2
shot clock-new 1
adb shell input swipe 560 560 300 560 400; sleep 2
adb shell input swipe 360 700 560 700 400; sleep 2
for day in Mon Wed Fri; do tap "$(case $day in Mon) echo Monday;; Wed) echo Wednesday;; Fri) echo Friday;; esac)"; done
shot clock-days 1
tap "Save"; sleep 2
shot clock-alarms 1
tap "Skip the next one"; sleep 1
shot clock-skip 1
tap "World"; sleep 1
tap "New city"; sleep 2
adb shell input text "Tokyo"; sleep 2
shot clock-cities 1
tap "Tokyo"; sleep 2
for city in "New%sYork" Kyiv; do tap "New city"; sleep 2; adb shell input text "$city"; sleep 2; tap "${city/\%s/ }"; sleep 1; done
shot clock-world 1
adb shell input swipe 560 420 300 420 400
shot clock-world-later 2
tap "Timers"; sleep 1
tap "Start"; sleep 1
tap "1 min"; sleep 1
tap "Start"
shot clock-timers 2
tap "Stopwatch"; sleep 1
tap "Start"; sleep 2
tap "Lap"; sleep 1; tap "Lap"; tap "Lap"
shot clock-watch 1
adb shell input keyevent HOME
adb shell cmd statusbar expand-notifications
shot clock-shade 2
adb shell cmd statusbar collapse

echo "== Ringing on a dark screen"
adb shell am start -n $app/.AskActivity -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 6 --es android.intent.extra.alarm.MESSAGE Tea --ez android.intent.extra.alarm.SKIP_UI true > /dev/null
adb shell input keyevent SLEEP
sleep 9
adb shell dumpsys power | grep -E 'mWakefulness=' || true
adb shell dumpsys activity activities | grep -q "ResumedActivity.*RingActivity" || fail "the page does not come up on a dark screen"
shot clock-ringing 1
adb shell input swipe 360 1290 360 1290 1500; sleep 2
adb shell dumpsys activity services $app | grep -q "RingService" && fail "holding the ring does not stop it"
adb shell cmd uimode night yes
adb shell am start -n $app/.ClockActivity --ei tab 0 > /dev/null
shot clock-night 2
finish CentumClock
