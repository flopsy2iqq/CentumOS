#!/usr/bin/env bash
# Writes notes the way a person does and looks at every page.
# Usage: APKS=<folder with the APKs> bash scripts/notes-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
app=org.centumos.notes
adb install -r -g "$APKS/notes-debug.apk"
adb install -r -g "$APKS/notes-debug-androidTest.apk"
adb logcat -c
say() { adb shell input text "$1"; }
enter() { adb shell input keyevent ENTER; }
words() { adb shell "sqlite3 /data/data/$app/databases/notes 'SELECT text FROM notes WHERE trashed = 0'"; }

echo "== Archive and reminders"
result=$(adb shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner)
echo "$result"
grep -q "OK (" <<< "$result" || fail "store"

echo "== A note"
adb shell am start -W -n $app/.NotesActivity | grep -E 'TotalTime|Error' || true
shot notes-empty 2
tap "New note"; sleep 2
say "Shopping%s#home"; enter
say "[]%smilk"; enter
say "bread"; enter
say "cheese"; enter; enter
say "Buy%sbefore%ssix"
shot notes-edit 2
adb shell input keyevent BACK; sleep 1
# The box of the first task.
tap_box() { adb shell input tap 55 "$1"; }
adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null
adb pull -q /data/local/tmp/ui.xml "$shots/ui.xml"
tap_box 285; sleep 2
shot notes-ticked 1
words | tee "$shots/words.txt"
grep -q "☑ milk" "$shots/words.txt" || fail "the box does not tick"
grep -q "☐ cheese" "$shots/words.txt" || fail "the list does not go on"
grep -q "^Buy before six" "$shots/words.txt" || fail "the list does not end"

echo "== Drawing and voice"
tap "Drawing"; sleep 2
adb shell input swipe 150 400 560 700 400
adb shell input swipe 560 400 150 700 400
adb shell input swipe 360 900 360 1200 300
shot notes-drawing 1
adb shell input keyevent BACK; sleep 2
tap "Voice"; sleep 3
shot notes-voice 0
tap "Stop"; sleep 2
shot notes-files 1
tap "Remind"; sleep 1
shot notes-remind 1
tap "In an hour"; sleep 1
adb shell dumpsys alarm | grep -m1 "$app" || fail "no alarm"
tap "Pin"; sleep 1
adb shell input keyevent BACK; sleep 1

echo "== From another app"
adb shell am start -a android.intent.action.SEND -t text/plain -n $app/.ShareActivity --es android.intent.extra.TEXT "'A thought from the browser'" > /dev/null; sleep 2
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1
adb shell am start -n $app/.NotesActivity > /dev/null
for i in 1 2 3; do adb shell am start -a android.intent.action.SEND -t text/plain -n $app/.ShareActivity --es android.intent.extra.TEXT "'Thought $i
Something longer that goes on and on, so that the list has to end it somewhere with dots and not run over the edge #ideas'" > /dev/null; sleep 2; adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; done
adb shell am start -n $app/.NotesActivity > /dev/null
shot notes-list 3
tap "#ideas"; sleep 1
shot notes-tag 1
tap "#ideas"; sleep 1
tap "More"; sleep 1
tap "Two columns"
shot notes-columns 2
adb shell cmd uimode night yes
shot notes-columns-night 2
tap "Shopping"
shot notes-edit-night 2
finish CentumNotes
