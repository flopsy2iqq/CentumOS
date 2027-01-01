#!/usr/bin/env bash
# Records, listens, cuts and looks at every page of the recorder.
# Usage: APKS=<folder with the APKs> bash scripts/recorder-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. "$(dirname "$0")/ui.sh"
app=org.centumos.recorder
adb install -r -g "$APKS/recorder-debug.apk"
adb install -r -g "$APKS/recorder-debug-androidTest.apk"
adb logcat -c

echo "== Files"
adb shell am start -W -n $app/.RecorderActivity | grep -E 'TotalTime|Error' || true
shot recorder-empty 2
result=$(adb shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner)
echo "$result"
grep -q "OK (" <<< "$result" || fail "files"

echo "== Recording"
adb shell am start -W -n $app/.RecorderActivity > /dev/null
sleep 2
shot recorder-list 1
tap "Record"; sleep 4
tap "Mark"
shot recorder-recording 1
tap "Pause"
shot recorder-paused 1
adb shell dumpsys activity services $app | grep -E 'isForeground' | head -n 1
adb shell cmd statusbar expand-notifications
shot recorder-shade 2
adb shell cmd statusbar collapse
sleep 1
tap "Go on"; sleep 2
tap "Stop"; sleep 2
adb shell content query --uri content://media/external/audio/media --projection _display_name:duration:_size:relative_path:is_pending

echo "== Listening"
tap "Test FLAC"; sleep 2
shot recorder-player 1
adb shell input swipe 600 600 200 600 400
sleep 2
tap "Mark"
tap "Play"; sleep 2
shot recorder-playing 0
tap "Pause"
tap "Cut"; sleep 3
adb shell input swipe 200 600 420 600 400; sleep 2
tap "From here"
adb shell input swipe 600 600 420 600 400; sleep 2
tap "To here"
shot recorder-cut 1
tap "Save"; sleep 3
adb shell input keyevent BACK; sleep 1
adb shell content query --uri content://media/external/audio/media --projection _display_name | grep -q "Test FLAC, part" || fail "the part is not saved"
tap "Settings"
shot recorder-settings 2
adb shell cmd uimode night yes
shot recorder-settings-night 2
adb shell input keyevent BACK
shot recorder-night 2
finish CentumRecorder
