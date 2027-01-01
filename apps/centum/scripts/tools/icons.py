"""Writes thin line icons of 24 units from one table: python icons.py <folder of drawables> <table>.

Every line of the table: name, a tab, the path. A second path after "|" is filled and not drawn as a line.
"""
import sys

folder, table = sys.argv[1:]
for row in open(table, encoding="utf-8"):
    if not row.strip() or row.startswith("#"):
        continue
    name, paths = row.rstrip("\n").split("\t")
    line, _, fill = paths.partition("|")
    parts = []
    if line:
        parts.append(f'    <path android:pathData="{line}" android:strokeWidth="1.5" android:strokeColor="#FFFFFFFF" android:strokeLineCap="round" android:strokeLineJoin="round" />')
    if fill:
        parts.append(f'    <path android:pathData="{fill}" android:fillColor="#FFFFFFFF" />')
    with open(f"{folder}/ic_{name}.xml", "w", encoding="utf-8", newline="\n") as file:
        file.write('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n' + "\n".join(parts) + "\n</vector>\n")
