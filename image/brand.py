#!/usr/bin/env python3
"""Builds the overlays that put the CentumOS name and mark everywhere the base image shows its own.

For every app it reads all texts that name LineageOS, in every language, and replaces the name. Legal pages keep the
original name, because the licenses require it.

Usage: brand.py <aapt2> <framework-res.apk> <wallpaper.png> <output dir> <apk>...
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
FIXED = {"lineageos_app_name": "Centum Home"}
MARK = (
    '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="96dp" android:height="96dp" '
    'android:viewportWidth="24" android:viewportHeight="24"><path android:fillColor="#FF9BA0A8" '
    'android:pathData="M19.69,17.58A9.5,9.5 0 1,1 19.69,6.42L17.34,8.12A6.6,6.6 0 1,0 17.34,15.88Z"/></vector>'
)
EMPTY = '<shape xmlns:android="http://schemas.android.com/apk/res/android"><solid android:color="#00000000"/></shape>'
LAUNCHER = "http://schemas.android.com/apk/res-auto/com.android.launcher3"
DOCK = [
    "#Intent;action=android.intent.action.DIAL;end",
    "#Intent;action=android.intent.action.MAIN;category=android.intent.category.APP_MESSAGING;end",
    "#Intent;action=android.intent.action.MAIN;category=android.intent.category.APP_CONTACTS;end",
    "#Intent;action=android.intent.action.MAIN;category=android.intent.category.APP_BROWSER;end",
    "#Intent;action=android.media.action.STILL_IMAGE_CAMERA;end",
]
MANIFEST = """<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.centumos.brand.{id}">
    <uses-sdk android:minSdkVersion="28" android:targetSdkVersion="28"/>
    <application android:hasCode="false"/>
    <overlay android:targetPackage="{target}" android:isStatic="true" android:priority="900"/>
</manifest>
"""


def run(*command):
    return subprocess.run(command, check=True, capture_output=True, text=True, encoding="utf-8").stdout


def home(columns, rows):
    """The first home screen: the ring with the clock in the middle and the dock below. Nothing else."""
    dock = DOCK if columns >= 5 else [DOCK[0], DOCK[1], DOCK[3], DOCK[4]][:columns]
    items = [
        f'<resolve l:container="-101" l:screen="{i}" l:x="{i}" l:y="0"><favorite l:uri="{uri}"/></resolve>'
        for i, uri in enumerate(dock)
    ]
    height = 3 if rows >= 5 else rows - 1
    items.append(
        '<appwidget l:packageName="org.centumos.centum" l:className="org.centumos.centum.RingWidget" '
        f'l:screen="0" l:x="0" l:y="1" l:spanX="{columns}" l:spanY="{height}"/>'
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


def build(aapt2, framework, apk, out, wallpaper):
    target = re.search(r"package: name='([^']+)'", run(aapt2, "dump", "badging", apk))[1]
    ident = re.sub(r"[^a-z0-9]", "", Path(apk).stem.lower())
    ident = ident if ident[0].isalpha() else "a" + ident
    work = out / ident
    texts, count = {}, 0
    files = {}
    for kind, name, values in read(run(aapt2, "dump", "resources", apk)):
        if kind == "string" and name in FIXED:
            texts.setdefault("", {})[name] = FIXED[name]
        elif kind == "string" and not KEEP.search(name):
            for config, text in values.items():
                if text and FOREIGN.search(text) and "<" not in text:
                    texts.setdefault(config, {})[name] = FOREIGN.sub(OURS, text)
        elif kind in ("drawable", "mipmap") and name in MARK_NAMES and (name != "logo" or "wizard" in ident):
            files[f"{kind}/{name}.xml"] = MARK
        elif kind == "drawable" and name in EMPTY_NAMES:
            files[f"{kind}/{name}.xml"] = EMPTY
        elif kind == "xml" and (size := re.fullmatch(r"default_workspace_(\d)x(\d)", name)):
            files[f"xml/{name}.xml"] = home(int(size[1]), int(size[2]))
        elif kind == "drawable" and name == "default_wallpaper" and target == "android":
            for config in values:
                files[f"drawable-{config}/default_wallpaper.png"] = wallpaper
    # A text without a default language would be missing in the other languages.
    if texts:
        texts.setdefault("", {})
    for config, strings in texts.items():
        lines = [f'<string name="{n}" formatted="false">{quote(t)}</string>' for n, t in sorted(strings.items())]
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
    others = sorted(p for p in files if not p.startswith("values"))
    print(f"{target}: {count} texts in {len(texts)} languages, files: {', '.join(others) or 'none'}")


def main():
    aapt2, framework, wallpaper, out, *apks = sys.argv[1:]
    out = Path(out)
    out.mkdir(parents=True, exist_ok=True)
    picture = Path(wallpaper).read_bytes()
    for apk in apks:
        build(aapt2, framework, apk, out, picture)


if __name__ == "__main__":
    main()
