#!/usr/bin/env python3
"""Builds the overlays that put the CentumOS name and mark everywhere the base image shows its own.

For every app it reads all texts that name LineageOS, in every language, and replaces the name. Legal pages keep the
original name, because the licenses require it.

The launcher also gets its first home screen, the line icons and their colours.

Usage: brand.py <aapt2> <framework-res.apk> <wallpaper.png> <icons res dir> <output dir> <apk>...
"""
import re
import subprocess
import sys
from pathlib import Path
from xml.sax.saxutils import escape

FOREIGN = re.compile(r"Lineage\s?OS")
OURS = "CentumOS"
KEEP = re.compile(r"legal|licen[sc]e|copyright|contributor|privacy|url|uri")
MARK_NAMES = {"logo_lineage", "platlogo_lineage", "ic_launcher_lineageos", "logo"}
EMPTY_NAMES = {"octo_bg_lineage"}
# The double press of the power key opens the camera that SystemUI names here.
FIXED = {"lineageos_app_name": "Centum Home", "config_cameraGesturePackage": "org.centumos.camera"}
# The settings of Android stay, but under a name that tells them from ours.
SETTINGS = {"": "Android settings", "ru": "Настройки Android"}
MARK = (
    '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="96dp" android:height="96dp" '
    'android:viewportWidth="24" android:viewportHeight="24"><path android:fillColor="#FF9BA0A8" '
    'android:pathData="M19.69,17.58A9.5,9.5 0 1,1 19.69,6.42L17.34,8.12A6.6,6.6 0 1,0 17.34,15.88Z"/></vector>'
)
EMPTY = '<shape xmlns:android="http://schemas.android.com/apk/res/android"><solid android:color="#00000000"/></shape>'
LAUNCHER = "http://schemas.android.com/apk/res-auto/com.android.launcher3"
# An app is named as package/class. Words of an intent would also fit the apps that go to rest after the first start, and the
# launcher looks at them before that.
CAMERA, GALLERY, CALENDAR, CLOCK_APP = (f"org.centumos.{name}/org.centumos.{name}.{name.title()}Activity" for name in ("camera", "gallery", "calendar", "clock"))
SETTINGS_APP = "org.centumos.centum/org.centumos.centum.ui.MainActivity"
STORE = "com.android.vending/com.android.vending.AssetBrowserActivity"
DOCK = [
    "#Intent;action=android.intent.action.DIAL;end",
    "#Intent;action=android.intent.action.MAIN;category=android.intent.category.APP_MESSAGING;end",
    "#Intent;action=android.intent.action.MAIN;category=android.intent.category.APP_CONTACTS;end",
    "#Intent;action=android.intent.action.MAIN;category=android.intent.category.APP_BROWSER;end",
    CAMERA,
]
CATEGORY = "#Intent;action=android.intent.action.MAIN;category=android.intent.category.{};end"
ROW = [
    [GALLERY, CATEGORY.format("APP_GALLERY")],
    [CALENDAR, CATEGORY.format("APP_CALENDAR")],
    [SETTINGS_APP, "#Intent;action=android.settings.SETTINGS;end"],
    [STORE, CATEGORY.format("APP_CONTACTS")],
]
# Five columns have room for one more app.
CLOCK = [CLOCK_APP, "#Intent;action=android.intent.action.SHOW_ALARMS;end"]
# Icons are cut along this path in a square of 100.
SHAPE = "M50,0C84,0 100,16 100,50C100,84 84,100 50,100C16,100 0,84 0,50C0,16 16,0 50,0Z"
FONT = "centum-onest"
FONT_NAMES = ["config_bodyFontFamily", "config_bodyFontFamilyMedium", "config_headlineFontFamily", "config_headlineFontFamilyMedium"]
LOCK_FONT = "centum-time"
# Some apps keep a name of their own for the font of their headings.
HEADINGS = "settingslib_config_headlineFontFamily"
COLORS = {"themed_icon_background_color": "#00000000", "themed_icon_color": "#FFE6E8EC"}
# Takes the place of an app that is missing.
SPARE = CLOCK_APP
MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.centumos.brand.{id}">
    <uses-sdk android:minSdkVersion="28" android:targetSdkVersion="28"/>
    <application android:hasCode="false"/>
    <overlay android:targetPackage="{target}" android:isStatic="true" android:priority="900"/>
</manifest>
"""


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True, encoding="utf-8").stdout


def favorite(app):
    package, _, name = app.partition("/")
    return f'<favorite l:uri="{app}"/>' if app.startswith("#") else f'<favorite l:packageName="{package}" l:className="{name}"/>'


def home(columns, top):
    """The first home screen: the clock, one row of apps and the dock. The rest belongs to the wallpaper.

    top is the first row that may hold something.
    """
    dock = DOCK if columns >= 5 else [DOCK[0], DOCK[1], DOCK[3], DOCK[4]][:columns]
    row = ROW[:2] + [CLOCK] + ROW[2:] if columns >= 5 else ROW[:columns]
    items = [
        f'<resolve l:container="-101" l:screen="{i}" l:x="{i}" l:y="0">{favorite(app)}{favorite(SPARE)}</resolve>'
        for i, app in enumerate(dock)
    ]
    items += [
        f'<resolve l:screen="0" l:x="{i}" l:y="-1">' + "".join(map(favorite, apps)) + "</resolve>"
        for i, apps in enumerate(row)
    ]
    items.append(
        '<appwidget l:packageName="org.centumos.centum" l:className="org.centumos.centum.ClockWidget" '
        f'l:screen="0" l:x="0" l:y="{top}" l:spanX="{columns}" l:spanY="2"/>'
    )
    return f'<favorites xmlns:l="{LAUNCHER}">' + "".join(items) + "</favorites>"


def quote(text):
    return '"' + escape(text).replace("\\", "\\\\").replace('"', '\\"').replace("\n", "\\n") + '"'


def read(dump):
    """Yields (type, name, {configuration: text or None})."""
    kind = name = None
    values = {}
    for line in dump.splitlines():
        head = re.match(r"\s+resource 0x[0-9a-f]+ ([a-z-]+)/([A-Za-z0-9_.]+)", line)
        if head:
            if name:
                yield kind, name, values
            kind, name, values = head[1], head[2], {}
            continue
        value = re.match(r"\s+\(([^)]*)\) (.*)$", line)
        if value and name:
            text = re.fullmatch(r'"(.*)"', value[2])
            values[value[1]] = text[1] if text else None
    if name:
        yield kind, name, values


def build(aapt2, framework, apk, out, wallpaper, icons):
    target = re.search(r"package: name='([^']+)'", run(aapt2, "dump", "badging", apk))[1]
    ident = re.sub(r"[^a-z0-9]", "", Path(apk).stem.lower())
    ident = ident if ident[0].isalpha() else "a" + ident
    work = out / ident
    texts, count = {}, 0
    files = {}
    colors = {}
    screens = {}
    for kind, name, values in read(run(aapt2, "dump", "resources", apk)):
        if kind == "string" and name in FIXED:
            texts.setdefault("", {})[name] = FIXED[name]
        elif kind == "string" and target == "com.android.settings" and name in ("settings_label", "settings_label_launcher"):
            for config, text in SETTINGS.items():
                texts.setdefault(config, {})[name] = text
        elif kind == "string" and name == HEADINGS:
            for config in values:
                texts.setdefault(config, {})[name] = "@*android:string/config_headlineFontFamily"
        elif kind == "string" and not KEEP.search(name):
            for config, text in values.items():
                if text and FOREIGN.search(text) and "<" not in text:
                    texts.setdefault(config, {})[name] = FOREIGN.sub(OURS, text)
        elif kind == "color" and name in COLORS and target == "com.android.launcher3":
            # An overlay only wins with a configuration that is at least as exact as the one of the app.
            for config in values:
                folder = "values" + (f"-{config}" if config else "")
                colors.setdefault(folder, []).append(f'<color name="{name}">{COLORS[name]}</color>')
        elif kind in ("drawable", "mipmap") and name in MARK_NAMES and (name != "logo" or "wizard" in ident):
            files[f"{kind}/{name}.xml"] = MARK
        elif kind == "drawable" and name in EMPTY_NAMES:
            files[f"{kind}/{name}.xml"] = EMPTY
        elif kind == "xml" and (size := re.fullmatch(r"default_workspace_(\d)x(\d)", name)):
            screens[name] = int(size[1])
        elif kind == "drawable" and name == "default_wallpaper" and target == "android":
            for config in values:
                files[f"drawable-{config}/default_wallpaper.png"] = wallpaper
    if target == "android":
        texts.setdefault("", {})["config_icon_mask"] = SHAPE
        texts[""] |= {name: FONT for name in FONT_NAMES} | {"config_clockFontFamily": LOCK_FONT}
    # The launcher of LineageOS has a grid of 4x5. The one of the emulator does not, and keeps its first row for a search bar.
    top = 0 if "default_workspace_4x5" in screens else 1
    for name, columns in screens.items():
        files[f"xml/{name}.xml"] = home(columns, top)
    if target == "com.android.launcher3":
        for file in sorted(icons.glob("*/*.xml")):
            files[f"{file.parent.name}/{file.name}"] = file.read_text(encoding="utf-8")
        for folder, lines in colors.items():
            files[f"{folder}/colors.xml"] = "<resources>" + "".join(lines) + "</resources>"
    # A text without a default language would be missing in the other languages.
    if texts:
        texts.setdefault("", {})
    for config, strings in texts.items():
        lines = [f'<string name="{n}" formatted="false">{t if t.startswith("@") else quote(t)}</string>' for n, t in sorted(strings.items())]
        folder = "values" + (f"-{config}" if config else "")
        files[f"{folder}/strings.xml"] = "<resources>" + "".join(lines) + "</resources>"
        count += len(lines)
    if not files:
        print(f"{target}: nothing to change")
        return
    for path, content in files.items():
        place = work / "res" / path
        place.parent.mkdir(parents=True, exist_ok=True)
        if isinstance(content, bytes):
            place.write_bytes(content)
        else:
            place.write_text('<?xml version="1.0" encoding="utf-8"?>\n' + content, encoding="utf-8")
    (work / "AndroidManifest.xml").write_text(MANIFEST.format(id=ident, target=target), encoding="utf-8")
    run(aapt2, "compile", "--dir", str(work / "res"), "-o", str(work / "res.zip"))
    run(aapt2, "link", "--auto-add-overlay", "--no-resource-deduping", "-I", framework, "--manifest",
        str(work / "AndroidManifest.xml"), "-o", str(out / f"CentumBrand-{ident}.apk"), str(work / "res.zip"))
    others = sorted(p for p in files if not p.startswith("values") and "/line_" not in p)
    print(f"{target}: {count} texts in {len(texts)} languages, files: {', '.join(others) or 'none'}")


def main():
    aapt2, framework, wallpaper, icons, out, *apks = sys.argv[1:]
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    picture = Path(wallpaper).read_bytes()
    for apk in apks:
        build(aapt2, framework, apk, out, picture, Path(icons))


if __name__ == "__main__":
    main()
