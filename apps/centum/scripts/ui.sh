# Sourced by the tests of the apps, after emulator-prepare.sh.
failed=0
fail() { echo "FAILED: $1"; failed=1; }
# Taps the thing with this text or description.
tap() {
    adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null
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
    adb logcat -d | grep -E "FATAL EXCEPTION|Fatal signal" && fail "errors in the log"
    exit "$failed"
}
