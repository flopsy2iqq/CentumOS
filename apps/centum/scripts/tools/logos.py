"""Writes the line drawings that the launcher shows for the apps, from logos.tsv: python scripts/tools/logos.py

They are as thin and as large as the line icons of brand/icons.py, so that all apps on the home screen look like one set.
"""
from pathlib import Path

WIDTH, DOT = 0.84, 1.6
root = Path(__file__).resolve().parents[2]
ICON = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/icon_back" />
    <foreground android:drawable="@drawable/ic_launcher_front" />
    <monochrome android:drawable="@drawable/ic_launcher_line" />
</adaptive-icon>
"""


def path(data, width):
    return (f'        <path android:pathData="{data}" android:strokeWidth="{width}" android:strokeColor="#FFFFFFFF" '
            'android:strokeLineCap="round" android:strokeLineJoin="round" />\n')


for row in Path(__file__).with_name("logos.tsv").read_text(encoding="utf-8").splitlines():
    if not row or row.startswith("#"):
        continue
    app, outline, lines, *dots = row.split("\t")
    res = root / app / "src/main/res"
    with open(res / "drawable/ic_launcher_line.xml", "w", encoding="utf-8", newline="\n") as file:
        file.write(
            '<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" '
            'android:viewportWidth="108" android:viewportHeight="108">\n'
            '    <group android:scaleX="1.75" android:scaleY="1.75" android:translateX="33" android:translateY="33">\n'
            + path(outline + lines, WIDTH) + (path(dots[0], DOT) if dots else "") + "    </group>\n</vector>\n")
    with open(res / "mipmap-anydpi/ic_launcher.xml", "w", encoding="utf-8", newline="\n") as file:
        file.write(ICON)
