# The apps of CentumOS

| Module | What it is |
|---|---|
| `app` | The settings. They keep the package name `org.centumos.centum` |
| `bar`, `pluginapi` | The part that runs inside SystemUI |
| `kit` | The common look: rows, rings of a hundred lines, tabs, search fields |
| `camera` `sound` `recorder` `notes` `clock` `calculator` `music` `gallery` `files` `calendar` | One app each |

No module uses a library at run time, except the camera, which reads QR codes with ZXing. No app asks for the network.
The texts of the ten apps are in `<module>/strings.tsv`, those of the newer pages of the settings in `app/front.tsv`.
`python scripts/tools/strings.py <module> [table]` turns them into resources and finds missing and unused ones.
The line drawings that the home screen shows for the apps are in `scripts/tools/logos.tsv`. `python scripts/tools/logos.py` writes them into the apps.
Every app has `scripts/<name>-test.sh`, which runs it on an Android 15 emulator and takes screenshots.

## Settings

The app gathers the options of Android and LineageOS in one place and adds its own.

- `core/Catalog.kt` is the list of all settings. The screens, the backup file and the tests are built from it.
- `core/Store.kt` knows how to read, write and undo each kind of setting.
- `core/Engine.kt` remembers the original value before the first change, applies the new one and reads it back.
- `ui/Places.kt` is the list of all pages, own ones and those of Android. The first page and the search are built from it.
- `core/Find.kt` is the search.

Rules for a new setting:

1. It costs nothing while it is off. If it uses battery while it is on, mark it with `Cost.SMALL` and leave it off.
2. Android or LineageOS must really read it. Check the source of the branch in use, not a list from a forum.
3. It can be undone.

The app starts fast on a phone with 4 GB of memory. It needs root.

`gradle testDebugUnitTest` runs the unit tests. `scripts/emulator-test.sh` changes every setting on an Android 15
emulator, reads it back and undoes it. LineageOS options and kernel files do not exist on that emulator, so the test
lists them as missing. They have to be checked on a phone.
