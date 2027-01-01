#!/usr/bin/env bash
# Takes pictures and films with the cameras of the emulator and checks the files.
# Usage: APKS=<folder with the APKs> bash scripts/camera-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"

failed=0
fail() { echo "FAILED: $1"; failed=1; }
app=org.centumos.camera
dir=/sdcard/DCIM/Camera
count() { adb shell "ls $dir 2> /dev/null | grep -c '$1'" | tr -d '\r' || true; }
# Taps the thing with this text or description.
tap() {
    adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null
    adb pull -q /data/local/tmp/ui.xml "$shots/ui.xml"
    local at
    at=$(python3 - "$shots/ui.xml" "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
for node in ET.parse(sys.argv[1]).iter("node"):
    if sys.argv[2] in (node.get("text"), node.get("content-desc")):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
)
    [ -n "$at" ] || { fail "there is no \"$1\""; return 0; }
    adb shell input tap $at
}
take() { adb shell input keyevent CAMERA; }

adb install -r -g "$APKS/camera-debug.apk"
adb shell rm -rf $dir
adb shell dumpsys media.camera > "$shots/cameras.txt" || true
adb logcat -c
echo "== Start"
adb shell am start -W -n $app/.CameraActivity | grep -E 'TotalTime|Error' || true
shot camera-photo 5

echo "== A sum of pictures"
take; sleep 1; shot camera-taking 0; sleep 9
[ "$(count jpg)" = 1 ] || fail "no picture, files: $(count .)"

echo "== A single picture, grid and manual settings"
tap "Clean shot"; sleep 3
take; sleep 4
[ "$(count jpg)" = 2 ] || fail "no single picture, files: $(count .)"
adb shell am start -W -n $app/.OptionsActivity > /dev/null
shot camera-options 2
tap "Thirds"; sleep 1
tap "Histogram"; sleep 1
adb shell input keyevent BACK
sleep 3
tap "Manual settings"
shot camera-manual 3
adb shell input swipe 420 1180 300 1180 300
shot camera-manual-set 2
adb shell input tap 360 600
shot camera-focus 1
tap "Manual settings"; sleep 1

echo "== Shapes"
tap "Shape of the picture: 4:3"
shot camera-long 4
take; sleep 4
tap "Shape of the picture: 16:9"
shot camera-square 4
take; sleep 4
tap "Shape of the picture: 1:1"; sleep 3
[ "$(count jpg)" = 4 ] || fail "no pictures of other shapes, files: $(count .)"

echo "== Front camera"
tap "Other camera"
shot camera-front 5
take; sleep 4
[ "$(count jpg)" = 5 ] || fail "no picture of the front camera, files: $(count .)"
tap "Other camera"; sleep 3

echo "== Night"
tap "Night"; sleep 4
take; sleep 12
[ "$(count jpg)" = 6 ] || fail "no picture at night, files: $(count .)"

echo "== Film"
tap "Video"
shot camera-video 4
take; sleep 4
shot camera-filming 1
tap "Picture while filming"; sleep 2
tap "Pause"; sleep 2; tap "Go on"; sleep 2
take; sleep 4
[ "$(count mp4)" = 1 ] || fail "no film, files: $(count .)"

echo "== Time lapse"
tap "Time lapse"; sleep 4
take; sleep 12; take; sleep 4
[ "$(count mp4)" = 2 ] || fail "no time lapse, files: $(count .)"

echo "== Codes"
tap "Code"
shot camera-code 4

echo "== A picture for another app"
adb shell am start -W -S -a android.media.action.IMAGE_CAPTURE -n $app/.CameraActivity > /dev/null
sleep 5
take
shot camera-ask 9

echo "== Files"
mkdir -p "$shots/files"
adb pull -q $dir "$shots/files" || true
python3 - "$shots/files" <<'PY' || fail "a file is broken"
import glob, sys
from PIL import Image
bad = 0
for path in sorted(glob.glob(sys.argv[1] + "/**/*.jpg", recursive=True)):
    picture = Image.open(path)
    picture.load()
    tags = picture.getexif()
    print(path.rsplit("/", 1)[1], picture.size, "turn", tags.get(274), "date", tags.get(306), "mean", picture.convert("L").resize((1, 1)).getpixel((0, 0)))
    bad |= tags.get(274) is None
sys.exit(bad)
PY
for film in "$shots"/files/Camera/*.mp4; do
    ffprobe -v error -show_entries stream=codec_name,width,height,nb_frames,duration -of csv "$film" || fail "a film is broken"
done

echo "== Log"
adb logcat -d -s CentumCamera:V AndroidRuntime:E | tail -n 60
adb logcat -d | grep -E "FATAL EXCEPTION|Fatal signal" && fail "errors in the log"
adb shell dumpsys meminfo $app | grep -E 'TOTAL PSS|Native Heap|Java Heap' | head -n 4 || true
exit "$failed"
