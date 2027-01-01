#!/usr/bin/env bash
# Copies, packs, deletes and brings back files by hand, and looks at every page of the file manager.
# Usage: APKS=<folder with the APKs> bash scripts/files-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
app=org.centumos.files
adb install -r -g "$APKS/files-debug.apk"
made=$(mktemp -d)
python3 - "$made" <<'PY'
import os, random, sys, tarfile, zipfile
from PIL import Image, ImageDraw
out = sys.argv[1]
for folder in ("Download", "Documents/Flat", "DCIM/Camera", "Movies"): os.makedirs(f"{out}/{folder}", exist_ok=True)
random.seed(2)
pages = []
for n in range(1, 6):
    p = Image.new("RGB", (1240, 1754), "white"); d = ImageDraw.Draw(p)
    d.text((120, 120), f"Page {n}", fill="black", font_size=64)
    for y in range(260, 1600, 44): d.rectangle((120, y, 120 + random.randint(500, 1000), y + 14), fill=(60, 60, 60))
    d.rectangle((120, 900, 620, 1200), fill=(70, 110, 170)); pages.append(p)
pages[0].save(f"{out}/Documents/Flat/contract.pdf", save_all=True, append_images=pages[1:], resolution=150)
for i, color in enumerate(((120, 150, 190), (200, 130, 90), (70, 110, 90))): Image.new("RGB", (1200, 900), color).save(f"{out}/DCIM/Camera/IMG_{i}.jpg")
open(f"{out}/Documents/old letter.txt", "wb").write("Привет, мир!\r\nЭто старое письмо из прошлого века.\r\n".encode("cp1251"))
open(f"{out}/Documents/list 10.txt", "w").write("ten\n"); open(f"{out}/Documents/list 2.txt", "w").write("two\n")
open(f"{out}/Movies/long film.mp4", "wb").write(os.urandom(180_000_000)); open(f"{out}/Download/data.bin", "wb").write(os.urandom(40_000_000))
with zipfile.ZipFile(f"{out}/Download/photos.zip", "w") as z:
    for i in range(3): z.write(f"{out}/DCIM/Camera/IMG_{i}.jpg", f"trip/day {i}/photo.jpg")
    z.writestr("readme.txt", "hello\n")
PY
adb push "$made"/. /sdcard/ > /dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
adb logcat -c
has() { adb shell "[ -e '/sdcard/$1' ]"; }

adb shell am start -W -n $app/.FilesActivity | grep -E 'TotalTime|Error' || true
shot files-closed 2
adb shell appops set $app MANAGE_EXTERNAL_STORAGE allow
adb shell am force-stop $app
adb shell am start -W -n $app/.FilesActivity | grep -E 'TotalTime|Error' || true
shot files-home 3
tap "Documents"
shot files-folder 2
adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null
adb shell cat /data/local/tmp/ui.xml | tr '>' '\n' | grep -o 'text="list [0-9]*.txt"' | tr '\n' ' ' | grep -q 'list 2.txt.*list 10.txt' || fail "2 does not stand before 10"

echo "== Take a file to another folder"
hold() { adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null; adb pull -q /data/local/tmp/ui.xml "$shots/ui.xml"; local at; at=$(python3 -c "
import re,sys,xml.etree.ElementTree as E
for n in E.parse(sys.argv[1]).iter('node'):
    if n.get('text')==sys.argv[2]:
        a=list(map(int,re.findall(r'\d+',n.get('bounds'))));print((a[0]+a[2])//2,(a[1]+a[3])//2);break" "$shots/ui.xml" "$1"); [ -n "$at" ] || { fail "there is no $1"; return 0; }; adb shell input swipe $at $at 900; }
hold "list 2.txt"; sleep 1
tap "list 10.txt"
shot files-chosen 1
tap "Take along"; sleep 1
tap "Flat"
shot files-basket 2
tap "Move here"; sleep 2
has "Documents/Flat/list 2.txt" && has "Documents/Flat/list 10.txt" && ! has "Documents/list 2.txt" || fail "the files did not move"

echo "== The bin"
hold "list 2.txt"; sleep 1
tap "Delete"; sleep 3
has "Documents/Flat/list 2.txt" && fail "the file is still there"
tap "Room"
shot files-space 5
adb shell input swipe 360 1100 360 300 300; sleep 1
tap "Bin"
shot files-bin 2
tap "list 2.txt
/storage/emulated/0/Documents/Flat"; sleep 1
tap "Put back"; sleep 2
has "Documents/Flat/list 2.txt" || fail "the bin does not give back"

echo "== PDF, text, archive"
tap "Folders"; sleep 1
tap "contract.pdf"
shot files-pdf 4
adb shell input swipe 360 1200 360 300 200
tap "Dark pages"
shot files-pdf-dark 3
adb shell input keyevent BACK; sleep 1
adb shell input keyevent BACK; sleep 1
tap "old letter.txt"
shot files-text 3
adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null; adb shell cat /data/local/tmp/ui.xml | grep -q "старое письмо" || fail "old Russian letters are not recognised"
adb shell input tap 600 1100; sleep 1; adb shell input text "ABC"; sleep 1
tap "Save"; sleep 1
[ "$(adb shell "tail -c 3 '/sdcard/Documents/old letter.txt'")" = ABC ] || fail "the text is not saved"
adb shell "head -c 12 '/sdcard/Documents/old letter.txt'" | xxd -p | grep -q '^cff0e8e2e5f2' || fail "the letters changed"
adb shell input keyevent BACK; sleep 1; adb shell input keyevent BACK; sleep 1
adb shell am start -n $app/.FilesActivity > /dev/null; sleep 1
tap "Start"; sleep 1; tap "Download"; sleep 1
tap "photos.zip"
shot files-archive 3
tap "trip"; sleep 1
tap "Unpack everything"; sleep 4
has "Download/photos/trip/day 1/photo.jpg" || fail "the archive is not unpacked"

echo "== A large copy in the background"
hold "data.bin"; sleep 1; tap "Take along"; sleep 1; tap "photos"; sleep 1
tap "Copy here"
shot files-copying 0
sleep 6
has "Download/photos/data.bin" || fail "the copy is missing"
tap "Search in this folder"; adb shell input text "photo"; sleep 2
shot files-search 1
adb shell cmd uimode night yes
adb shell am force-stop $app
adb shell am start -n $app/.FilesActivity > /dev/null
shot files-night 3
tap "Room"; shot files-space-night 5
finish CentumFiles
