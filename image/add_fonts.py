#!/usr/bin/env python3
"""Adds our font families to the list of additional fonts, which may already have fonts of Google in it.

Usage: add_fonts.py <families.xml> <old fonts_customization.xml or -> <new fonts_customization.xml>
"""
import sys
from pathlib import Path

families, old, new = sys.argv[1:]
text = '<?xml version="1.0" encoding="utf-8"?>\n<fonts-modification version="1">\n</fonts-modification>\n'
if old != "-":
    text = Path(old).read_text(encoding="utf-8")
end = "</fonts-modification>"
if text.count(end) != 1:
    raise SystemExit("Unexpected list of fonts")
Path(new).write_text(text.replace(end, Path(families).read_text(encoding="utf-8") + end), encoding="utf-8")
