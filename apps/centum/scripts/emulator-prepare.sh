# Sourced by the test scripts. Expects a running emulator that allows "adb root" and the built APKs in $APKS.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."
shots=$1
mkdir -p "$shots"
# The connection breaks for a moment while adbd starts again as root.
as_root() {
    for _ in $(seq 20); do
        adb root || true
        sleep 2
        [ "$(adb shell id -u 2> /dev/null | tr -d '\r')" = 0 ] && return
    done
    echo "No root on the emulator"
    return 1
}
as_root
adb shell setenforce 0
# The size of the OnePlus Nord N100 screen.
adb shell wm size 720x1600
adb shell wm density 300
adb shell settings put global hidden_api_policy 1
# Android explains the full screen once, right over the first picture.
adb shell settings put secure immersive_mode_confirmations confirmed
# The emulator starts with animations off, but the light along the edges is one.
for scale in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $scale 1; done
# A root shell on a local port of the emulator, because its su does not serve apps.
adb shell "nohup toybox nc -s 127.0.0.1 -p 8765 -L sh > /dev/null 2>&1 &"
adb install -r -g "$APKS/app-debug.apk"
adb install -r -g "$APKS/app-debug-androidTest.apk"
adb install -r "$APKS/bar-test.apk"
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "$shots/$1.png"; }
instrument() { adb shell am instrument -w -e class "org.centumos.centum.$1" org.centumos.centum.test/androidx.test.runner.AndroidJUnitRunner; }
