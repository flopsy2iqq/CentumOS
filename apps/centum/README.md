# Centum

The settings app of CentumOS. It gathers the options of Android and LineageOS in one place and adds its own.

- `core/Catalog.kt` is the list of all settings. The screens, the backup file and the tests are built from it.
- `core/Store.kt` knows how to read, write and undo each kind of setting.
- `core/Engine.kt` remembers the original value before the first change, applies the new one and reads it back.

Rules for a new setting:

1. It costs nothing while it is off. If it uses battery while it is on, mark it with `Cost.SMALL` and leave it off.
2. Android or LineageOS must really read it. Check the source of the branch in use, not a list from a forum.
3. It can be undone.

The app has no runtime libraries, so it starts fast on a phone with 4 GB of memory. It needs root.

`gradle testDebugUnitTest` runs the unit tests. `scripts/emulator-test.sh` changes every setting on an Android 15
emulator, reads it back and undoes it. LineageOS options and kernel files do not exist on that emulator, so the test
lists them as missing. They have to be checked on a phone.
