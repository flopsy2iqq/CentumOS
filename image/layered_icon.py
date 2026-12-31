#!/usr/bin/env python3
"""Only for the emulator test: gives an old app a layered icon, so that the launcher can use its line drawing.

Usage: layered_icon.py <aapt2> <framework-res.apk> <apk> <output.apk>
"""
import re
import sys
from pathlib import Path

from brand import MANIFEST, run

ICON = (
    '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">'
    '<background><color android:color="#FF202226"/></background>'
    '<foreground><color android:color="#FF8A8F98"/></foreground></adaptive-icon>'
)


def main():
    aapt2, framework, apk, output = sys.argv[1:]
    work = Path(output).with_suffix("")
    target = re.search(r"package: name='([^']+)'", run(aapt2, "dump", "badging", apk))[1]
    tree = run(aapt2, "dump", "xmltree", "--file", "AndroidManifest.xml", apk)
    ids = set(re.findall(r"android:(?:icon|roundIcon)\(0x[0-9a-f]+\)=@(0x[0-9a-f]+)", tree))
    table = run(aapt2, "dump", "resources", apk)
    names = [name for number, name in re.findall(r"resource (0x[0-9a-f]+) ((?:mipmap|drawable)/[A-Za-z0-9_]+)", table) if number in ids]
    for name in names:
        kind, name = name.split("/")
        place = work / "res" / f"{kind}-anydpi-v26" / f"{name}.xml"
        place.parent.mkdir(parents=True, exist_ok=True)
        place.write_text(ICON, encoding="utf-8")
    (work / "AndroidManifest.xml").write_text(MANIFEST.format(id="t" + work.name.replace("-", ""), target=target), encoding="utf-8")
    run(aapt2, "compile", "--dir", str(work / "res"), "-o", str(work / "res.zip"))
    run(aapt2, "link", "-I", framework, "--manifest", str(work / "AndroidManifest.xml"), "-o", output, str(work / "res.zip"))
    print(target, "layered:", ", ".join(names))


if __name__ == "__main__":
    main()
