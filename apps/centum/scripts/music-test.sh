#!/usr/bin/env bash
# Plays a few songs made by ffmpeg and looks at every page of the music app.
# Usage: APKS=<folder with the APKs> bash scripts/music-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
app=org.centumos.music
adb install -r -g "$APKS/music-debug.apk"
songs=$(mktemp -d)
python3 - "$songs" <<'PY'
import sys
from PIL import Image, ImageDraw
for i, (a, b) in enumerate((((40, 44, 52), (150, 158, 170)), ((90, 40, 36), (224, 150, 120)), ((20, 50, 60), (120, 190, 190)))):
    p = Image.new("RGB", (600, 600), a); d = ImageDraw.Draw(p)
    for k in range(0, 600, 24): d.line((k, 600, 300 + k // 2, 120), fill=b, width=3)
    p.save(f"{sys.argv[1]}/cover{i}.jpg")
PY
make_song() { # number title artist album seconds hertz
    ffmpeg -v error -f lavfi -i "sine=frequency=$6:duration=$5" -i "$songs/cover$(($1 % 3)).jpg" -map 0 -map 1 -c:a libmp3lame -b:a 128k -c:v copy -disposition:v attached_pic \
        -metadata title="$2" -metadata artist="$3" -metadata album="$4" -metadata track="$1" -metadata lyrics-eng="$(printf '[00:00.00]The first line\n[00:03.00]The second line\n[00:06.00]The third line goes on\n[00:09.00]And the last one')" -id3v2_version 3 "$songs/$1 - $2.mp3"
}
make_song 1 "Morning" "Paper Boats" "Slow River" 40 440 & make_song 2 "Low Tide" "Paper Boats" "Slow River" 35 330 & make_song 3 "Graphite" "Nine Lines" "Pencil" 45 550 &
make_song 4 "Short Walk" "Nine Lines" "Pencil" 31 494 & make_song 5 "Long Way Home Along The Old Coast Road" "Someone With A Rather Long Name" "Roads" 50 392 & wait
adb shell mkdir -p /sdcard/Music/Live
adb push "$songs"/[1-4]*.mp3 /sdcard/Music/ > /dev/null
adb push "$songs"/5*.mp3 /sdcard/Music/Live/ > /dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
adb logcat -c
state() { adb shell dumpsys media_session | grep -A12 "music $app" | grep -oE 'state=(PLAYING|PAUSED|NONE|STOPPED)[^,]*|description=[^,]*' | tr '\n' ' '; }

adb shell am start -W -n $app/.MusicActivity | grep -E 'TotalTime|Error' || true
shot music-songs 4
tap "Graphite"; sleep 2
state; state | grep -q "PLAYING" || fail "nothing plays"
shot music-bar 1
adb shell input tap 300 1310; sleep 2
shot music-player 1
tap "Words"; sleep 2
adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null; adb shell grep -q "The.second.line" /data/local/tmp/ui.xml || fail "the words are not there"
shot music-words 1
tap "What comes next"; sleep 1
shot music-coming 1
tap "Next"; sleep 2
state | grep -q "Long Way\|Low Tide\|Morning\|Short Walk" || fail "the next song does not come"
tap "Fall asleep"; sleep 1
shot music-sleep 0
tap "Do not end"; sleep 1
adb shell input keyevent BACK; sleep 1
for page in Albums Artists Folders Lists; do tap "$page"; shot "music-${page,,}" 2; done
tap "Albums"; sleep 1
tap "Slow River"; shot music-album 2
adb shell input keyevent BACK
adb shell input keyevent HOME
adb shell cmd statusbar expand-notifications
shot music-shade 2
adb shell cmd statusbar collapse

# What has to play or wait now, and what is wrong otherwise.
expect() { local now; now=$(state || true); echo "$now"; case "$now" in *"$1"*"$2"*) ;; *) fail "$3" ;; esac; }
# Starts a song from the list and opens its page. A song that plays by chance already would only open its page.
page_of() {
    adb shell am force-stop $app
    adb shell am start -n $app/.MusicActivity > /dev/null; sleep 3
    tap "Songs"; sleep 1
    tap "$1"; sleep 2
    expect PLAYING "$1" "a song from the list does not play"
    adb shell input tap 300 1310; sleep 2
}

echo "== The last seconds of a song, and the next one without a page"
page_of "Low Tide"
adb shell input tap 655 1160; sleep 1
adb shell input keyevent HOME
sleep 6
expect PLAYING Morning "the music stops between two songs"

echo "== The keys of the headphones, far from the page"
adb shell input keyevent MEDIA_PAUSE; sleep 8
expect PAUSED Morning "the key for a pause does not work"
adb shell input keyevent MEDIA_PLAY; sleep 2
expect PLAYING Morning "the music does not go on from the background"

echo "== Asleep after a song, and awake again"
page_of "Graphite"
tap "Fall asleep"; sleep 1; tap "After this song"; sleep 1
adb shell input tap 655 1160; sleep 6
expect PAUSED "Long Way" "it does not fall asleep after the song"
tap "Play"; sleep 2
expect PLAYING "Long Way" "the page does not play after the sleep"
tap "Pause"; sleep 1
adb shell input keyevent BACK; sleep 1
tap "Long Way Home Along The Old Coast Road"; sleep 2
expect PLAYING "Long Way" "a tap on a song that waits does not play it"
adb shell input tap 300 1310; sleep 2
adb shell input tap 655 1160; sleep 1
adb shell input keyevent HOME; sleep 7
expect PLAYING "Low Tide" "the song after the sleep is the last one"
adb shell input keyevent MEDIA_PAUSE; sleep 1
adb shell cmd uimode night yes
adb shell am start -n $app/.PlayerActivity > /dev/null
shot music-night 3
finish CentumMusic
