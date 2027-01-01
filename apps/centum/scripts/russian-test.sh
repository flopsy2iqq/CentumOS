#!/usr/bin/env bash
# Opens every app in Russian, because its words are longer than the English ones, and presses what leads to other pages.
# Usage: APKS=<folder with the APKs> bash scripts/russian-test.sh <folder for screenshots>
. "$(dirname "$0")/emulator-prepare.sh"
. scripts/ui.sh
adb logcat -c
# A few pictures to look at.
adb shell 'mkdir -p /sdcard/DCIM/Camera; for day in 20261224 20261231 20270101; do screencap -p /sdcard/DCIM/Camera/IMG_${day}_100000.png; done'
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null

start() { # app, page, file, seconds
    adb shell am start -W -n "org.centumos.$1/.$2" | grep Error || true
    shot "$3" "${4:-2}"
}
install() {
    adb install -r -g "$APKS/$1-debug.apk" > /dev/null
    adb shell cmd locale set-app-locales "org.centumos.$1" --user 0 --locales ru
}
press() { tap "$1"; shot "$2" "${3:-1}"; }
down() { adb shell input swipe 360 1200 360 400 300; shot "$1" 1; }
back() { adb shell input keyevent BACK; sleep 1; }

install camera; start camera CameraActivity ru-camera 5; start camera OptionsActivity ru-camera-options; down ru-camera-options-more
install sound; start sound SoundActivity ru-sound; down ru-sound-more; press "Кривые" ru-sound-curves
install recorder; start recorder RecorderActivity ru-recorder; start recorder SettingsActivity ru-recorder-settings; down ru-recorder-settings-more
install notes; start notes NotesActivity ru-notes; press "Новая заметка" ru-note 2
install clock; start clock ClockActivity ru-clock; press "Мир" ru-clock-world; press "Таймеры" ru-clock-timers; press "Секундомер" ru-clock-watch
start clock AlarmActivity ru-alarm; down ru-alarm-more
install calculator; start calculator CalculatorActivity ru-calculator; press "Величины" ru-calculator-units
install music; start music MusicActivity ru-music; start music SettingsActivity ru-music-settings
install gallery; start gallery GalleryActivity ru-gallery 3; press "Альбомы" ru-gallery-albums; press "Уборка" ru-gallery-tidy 3
install files; adb shell appops set org.centumos.files MANAGE_EXTERNAL_STORAGE allow
start files FilesActivity ru-files 3; press "Папки" ru-files-folders; press "Место" ru-files-space 4
install calendar; start calendar CalendarActivity ru-calendar 3; press "Неделя" ru-calendar-week; press "Список" ru-calendar-list
start calendar EventActivity ru-event; press "Повтор" ru-event-often; back; press "Напомнить" ru-event-remind
finish CentumTest
