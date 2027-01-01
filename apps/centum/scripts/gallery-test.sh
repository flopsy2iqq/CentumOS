#!/usr/bin/env bash
# Fills the emulator with pictures and films and looks at every page of the gallery.
# Usage: APKS=<folder with the APKs> bash scripts/gallery-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
app=org.centumos.gallery
adb install -r -g "$APKS/gallery-debug.apk"
adb install -r -g "$APKS/gallery-debug-androidTest.apk"
adb shell appops set $app MANAGE_MEDIA allow
made=$(mktemp -d)
python3 - "$made" <<'PY'
import math, os, random, sys
from PIL import Image, ImageDraw, ImageFilter
out = sys.argv[1]
random.seed(4)
def scene(n, shift=0):
    sky, land = [((96, 140, 190), (40, 60, 50)), ((230, 150, 90), (60, 40, 50)), ((40, 50, 70), (20, 22, 28)), ((190, 205, 215), (110, 130, 90))][n % 4]
    p = Image.new("RGB", (1200, 1600) if n % 3 == 0 else (1600, 1200)); d = ImageDraw.Draw(p); w, h = p.size
    for y in range(h): d.line((0, y, w, y), fill=tuple(int(c * (0.7 + 0.5 * y / h)) for c in sky))
    d.ellipse((w * 0.6 + shift, h * 0.15, w * 0.6 + 180 + shift, h * 0.15 + 180), fill=(250, 240, 210))
    for k in range(3):
        points = [(x, h * (0.45 + 0.15 * k) + 70 * math.sin(x / (110 + 40 * k) + n * 2 + k)) for x in range(0, w + 20, 20)]
        d.polygon(points + [(w, h), (0, h)], fill=tuple(int(c * (1.3 - 0.35 * k)) for c in land))
    return p.filter(ImageFilter.GaussianBlur(1))
days = ["20270101", "20270101", "20270101", "20261231", "20261231", "20261230", "20261224", "20261224", "20261020", "20261020", "20260705", "20260705", "20260705", "20250814", "20250814"]
for i, day in enumerate(days): scene(i).save(f"{out}/IMG_{day}_{8 + i:02d}0000.jpg", quality=92)
for k in range(3): scene(21, k * 6).save(f"{out}/IMG_20261110_1200{k}0.jpg", quality=90 - 6 * k)
for k in range(4):
    p = Image.new("RGB", (720, 1600), (245, 245, 245)); d = ImageDraw.Draw(p)
    for y in range(200 + k * 60, 1500, 90): d.rounded_rectangle((60, y, 660 - (y * 7 + k * 50) % 300, y + 46), 20, fill=(205, 210, 216))
    p.save(f"{out}/Screenshot_2026090{k + 1}-101500.png")
PY
ffmpeg -v error -f lavfi -i testsrc2=size=1280x720:rate=30:duration=12 -f lavfi -i sine=frequency=440:duration=12 -c:v libx264 -preset veryfast -g 30 -pix_fmt yuv420p -c:a aac -shortest "$made/VID_20261231_180000.mp4"
adb shell mkdir -p /sdcard/DCIM/Camera /sdcard/Pictures/Screenshots /sdcard/Pictures/Holiday
# The day comes from the name, because these pictures have no notes of a camera.
for file in "$made"/*; do
    name=$(basename "$file"); day=$(grep -oE '20[0-9]{6}' <<< "$name"); time=$(sed -E 's/.*[_-]([0-9]{4}).*/\1/' <<< "$name")
    touch -d "${day:0:4}-${day:4:2}-${day:6:2} ${time:0:2}:${time:2:2}" "$file"
done
mkdir "$made/holiday"; cp -p "$made"/IMG_20260705* "$made/holiday/"; rm "$made"/IMG_20260705*
adb push "$made"/IMG_* "$made"/VID_* /sdcard/DCIM/Camera/ > /dev/null
adb push "$made"/Screenshot* /sdcard/Pictures/Screenshots/ > /dev/null
adb push "$made"/holiday/* /sdcard/Pictures/Holiday/ > /dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
adb logcat -c
count() { adb shell "content query --uri content://media/external/images/media --projection _id:_display_name" | grep -c "$1" || true; }

echo "== Cutting, colours, files"
result=$(adb shell am instrument -w $app.test/androidx.test.runner.AndroidJUnitRunner)
echo "$result"
grep -q "OK (" <<< "$result" || fail "pictures"

echo "== Pages"
adb shell am start -W -n $app/.GalleryActivity | grep -E 'TotalTime|Error' || true
shot gallery-feed 4
adb shell input swipe 360 1100 360 400 300
shot gallery-feed-older 2
adb shell input swipe 360 400 360 1300 200; sleep 1
adb shell input swipe 120 250 120 250 900; sleep 1
adb shell input tap 360 250; adb shell input tap 600 250
shot gallery-chosen 1
tap "Cancel"; sleep 1
tap "Albums"
shot gallery-albums 2
tap "Holiday"
shot gallery-album 2
adb shell input keyevent BACK
tap "Tidy up"
shot gallery-tidy 2
tap "Pictures that look the same"
shot gallery-alike 6
adb shell input keyevent BACK; sleep 1
tap "Old screenshots"
shot gallery-screens 3
before=$(count Screenshot)
adb shell input tap 360 1470; sleep 3
[ "$(count Screenshot)" -lt "$before" ] || fail "the old screenshots are still there ($before)"
adb shell input keyevent BACK; sleep 1
tap "Bin"
shot gallery-bin 3
adb shell input keyevent BACK; sleep 1

echo "== One picture"
tap "Pictures"; sleep 1
adb shell input swipe 360 400 360 1300 200; sleep 1
adb shell input tap 120 250
shot gallery-view 3
adb shell input swipe 600 800 100 800 200
shot gallery-view-next 2
# Android takes two taps for one when less than 40 ms or more than 300 ms lie between them.
twice() { adb shell "input tap $1 $2; sleep 0.12; input tap $1 $2"; }
twice 360 800
shot gallery-zoomed 2
twice 360 800; sleep 1
tap "About this picture"
shot gallery-about 2
adb shell input keyevent BACK; sleep 1
tap "Edit"
shot gallery-edit 4
tap "1:1"; sleep 1
adb shell input swipe 420 1180 360 1180 400; sleep 1
shot gallery-edit-cut 1
tap "Light"; sleep 1; tap "By itself"
shot gallery-edit-light 2
tap "Draw"; sleep 1
adb shell input swipe 250 560 470 580 500
shot gallery-edit-hide 2
tap "Save a copy"; sleep 5
[ "$(count edited)" = 1 ] || fail "the copy is not there"
adb shell input keyevent BACK; sleep 1

echo "== A film"
adb shell am start -a android.intent.action.VIEW -d "$(adb shell "content query --uri content://media/external/video/media --projection _id" | grep -oE '_id=[0-9]+' | head -n 1 | sed 's|_id=|content://media/external/video/media/|')" -t video/mp4 -n $app/.ViewActivity > /dev/null
shot gallery-film 3
tap "Play"; sleep 1
shot gallery-film-plays 0
sleep 3
shot gallery-film-alone 0
adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null; adb shell cat /data/local/tmp/ui.xml | grep -q 'content-desc="Edit"' && fail "the bars stay over the film"
adb shell cmd uimode night yes
adb shell am force-stop $app
adb shell am start -n $app/.GalleryActivity > /dev/null
shot gallery-night 3
tap "Tidy up"; shot gallery-tidy-night 2
finish CentumGallery
