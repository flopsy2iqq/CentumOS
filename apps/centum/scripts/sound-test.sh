#!/usr/bin/env bash
# Measures what the equalizer does to a tone and looks at its page.
# Usage: APKS=<folder with the APKs> bash scripts/sound-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. "$(dirname "$0")/ui.sh"
app=org.centumos.sound
adb install -r -g "$APKS/sound-debug.apk"
adb install -r -g "$APKS/sound-debug-androidTest.apk"
adb logcat -c

echo "== A tone"
result=$(adb shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner)
echo "$result"
adb logcat -d | grep 'SoundTest flat' || true
grep -q "OK (" <<< "$result" || fail "the curve does not change the sound"

echo "== Page"
adb shell am start -W -n $app/.SoundActivity | grep -E 'TotalTime|Error' || true
shot sound-flat 2
tap "Sound"; sleep 1
# The switch has the name of the app, and so has the title. Only the switch is on the right.
adb shell input tap 640 190
sleep 2
for point in "85 330 85 260" "200 330 200 290" "360 330 360 380" "500 330 500 300" "640 330 640 240"; do
    adb shell input swipe $point 250
done
shot sound-curve 2
adb shell dumpsys activity services $app | grep -E 'isForeground|SoundService' | head -n 3
adb shell dumpsys media.audio_flinger | grep -iE 'dynamics|session +0|Effect Chains' | head -n 8 || true
adb shell input swipe 600 1400 600 500 300
shot sound-more 2
adb shell cmd uimode night yes
shot sound-night 2
adb shell input swipe 600 500 600 1400 300
shot sound-night-curve 2
finish CentumSound
