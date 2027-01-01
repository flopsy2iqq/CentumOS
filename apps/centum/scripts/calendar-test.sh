#!/usr/bin/env bash
# Writes events with words, lets a reminder ring and looks at every page of the calendar.
# Usage: APKS=<folder with the APKs> bash scripts/calendar-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
app=org.centumos.calendar
adb install -r -g "$APKS/calendar-debug.apk"
adb install -r -g "$APKS/calendar-debug-androidTest.apk"
adb shell settings put system time_12_24 24
adb logcat -c

echo "== The calendar of Android"
result=$(adb shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner)
echo "$result"
adb logcat -d -s CentumCalendar:I | tail -n 3
grep -q "OK (" <<< "$result" || fail "store"
adb shell cmd statusbar expand-notifications; shot calendar-shade 2; adb shell cmd statusbar collapse
# A reminder that is still on the screen would take the first tap.
adb shell am force-stop $app; sleep 1
adb shell content delete --uri content://com.android.calendar/events --where 1 > /dev/null

echo "== Events in words"
adb shell am start -W -n $app/.CalendarActivity | grep -E 'TotalTime|Error' || true
shot calendar-empty 2
field() { for _ in 1 2 3; do tap "Dentist tomorrow at 15:30"; sleep 2; adb shell dumpsys input_method | grep -c "mInputShown=true" > /dev/null && return; done; fail "the field does not open"; }
add() { field; adb shell input text "${1// /%s}"; sleep 1; [ -n "${2:-}" ] && shot "$2" 0; adb shell input keyevent ENTER; sleep 2; }
add "Dentist tomorrow at 15:30" calendar-words
add "Swimming every monday from 19 to 20:30"
add "Report tomorrow 15-17"
add "Lunch with Ann tomorrow at 13"
add "Payday january 15"
add "Team call every day at 9:30"
adb shell input keyevent BACK; sleep 1
adb shell content query --uri content://com.android.calendar/events --projection title:rrule:allDay | tr '\r' ' ' > "$shots/events.txt"; cat "$shots/events.txt"
grep -q "title=Swimming, rrule=FREQ=WEEKLY;BYDAY=MO" "$shots/events.txt" || fail "the rule is missing"
grep -q "title=Payday, rrule=NULL, allDay=1" "$shots/events.txt" || fail "a day without an hour"
adb shell am force-stop $app; adb shell am start -n $app/.CalendarActivity > /dev/null; sleep 2
adb shell input tap 510 320
shot calendar-month 2
tap "Week"; shot calendar-week 2
tap "3 days"; shot calendar-three 2
adb shell input swipe 600 700 100 700 200; shot calendar-three-next 2
tap "List"; shot calendar-list 2
tap "Dentist"; shot calendar-event 2
tap "Repeat"; shot calendar-often 1
adb shell input keyevent BACK; sleep 1
tap "Remind"; shot calendar-remind 1
adb shell input keyevent BACK; sleep 1
adb shell input keyevent BACK; sleep 1
tap "Swimming"; sleep 2; tap "Delete"; shot calendar-delete 1
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1
adb shell cmd uimode night yes; sleep 2
for page in Month Week List; do tap "$page"; shot "calendar-${page,,}-night" 2; done
finish CentumCalendar
