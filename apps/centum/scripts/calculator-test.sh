#!/usr/bin/env bash
# Works out a few sums with the keys and looks at every page of the calculator.
# Usage: APKS=<folder with the APKs> bash scripts/calculator-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
app=org.centumos.calculator
adb install -r -g "$APKS/calculator-debug.apk"
adb logcat -c
adb shell am start -W -n $app/.CalculatorActivity | grep -E 'TotalTime|Error' || true
sleep 2
press() { for key in "$@"; do tap "$key"; done; }
shown() { adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null; adb exec-out cat /data/local/tmp/ui.xml | grep -q "text=\"$1\"" || fail "$1 is not there"; }
press 2 0 0 + 1 0 %
shot calculator-soon 1
shown "= 220"
press =
press 3 ÷ 8 =
shown "= 3/8"
press "√" 2 × 1 2 3 4 5
press =
press 5 ÷ 0 =
shot calculator-past 1
shown "Nobody can divide by zero"
tap "Units"
shot calculator-units 2
tap "Temperature"; sleep 1
shot calculator-heat 1
adb shell cmd uimode night yes
shot calculator-heat-night 2
tap "Sums"
shot calculator-night 2
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
shot calculator-wide 3
finish CentumCalculator
