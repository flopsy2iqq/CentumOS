# Sourced by the tests of the apps, after emulator-prepare.sh.
failed=0
fail() { echo "FAILED: $1"; failed=1; }
# Writes what is on the screen into ui.xml on the emulator. On a page that never stands still uiautomator sometimes gets one
# more event while it closes, crashes with "Bad file descriptor" and kills itself with code 137. Then it gets another try.
read_screen() {
    local code
    for _ in 1 2 3 4 5; do
        adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null && return
        code=$?
        echo "Reading the screen ended with $code"
        sleep 1
    done
    fail "the screen cannot be read"
}
# Taps the thing with this text or description.
tap() {
    read_screen
    adb pull -q /data/local/tmp/ui.xml "$shots/ui.xml"
    local at
    at=$(python3 - "$shots/ui.xml" "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
# A field where the same word was just typed is not what is meant.
nodes = sorted(ET.parse(sys.argv[1]).iter("node"), key=lambda node: node.get("class") == "android.widget.EditText")
for node in nodes:
    if sys.argv[2] in (node.get("text"), node.get("content-desc")):
        x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds")))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
)
    [ -n "$at" ] || { fail "there is no \"$1\""; return 0; }
    adb shell input tap $at
}
# Prints what the app wrote and ends the test.
finish() { # log tag
    echo "== Log"
    adb logcat -d -s "$1:V" AndroidRuntime:E | tail -n 60
    # The thread UiAutomation belongs to the program that reads the screen, never to an app.
    adb logcat -d | grep -E "FATAL EXCEPTION|Fatal signal" | grep -v "FATAL EXCEPTION: UiAutomation" && fail "errors in the log"
    exit "$failed"
}
