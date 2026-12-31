#!/usr/bin/env python3
"""Makes the fonts of the system out of free fonts (SIL Open Font License).

centum-time   thin digits for the clock
centum-pearl  digits with a gradient of pearl inside the font, so that the system can draw the clock without help
centum-...    whole fonts with Latin and Cyrillic for the setting "Font"

They have to be fonts of the system, because Android does not let a widget bring its own.

Usage: python3 brand/fonts.py <output folder>. Needs fontTools.
"""
import sys
from io import BytesIO
from pathlib import Path
from urllib.request import urlopen

from fontTools.colorLib.builder import buildCOLR, buildCPAL
from fontTools.subset import Options, Subsetter
from fontTools.ttLib import TTFont
from fontTools.ttLib.tables.otTables import PaintFormat
from fontTools.varLib.instancer import instantiateVariableFont

SOURCE = "https://raw.githubusercontent.com/google/fonts/d50d12f162efc7bde4ce60f64b03949c56c9f317/ofl"
DIGITS = "0123456789: "
SYSTEM = {
    "Onest": "onest/Onest%5Bwght%5D.ttf",
    "Manrope": "manrope/Manrope%5Bwght%5D.ttf",
    "Golos": "golostext/GolosText%5Bwght%5D.ttf",
    "Geologica": "geologica/Geologica%5BCRSV,SHRP,slnt,wght%5D.ttf",
    "Unbounded": "unbounded/Unbounded%5Bwght%5D.ttf",
    "Mono": "jetbrainsmono/JetBrainsMono%5Bwght%5D.ttf",
}
PEARL = [(0.0, "FFFFFF"), (0.30, "BFC3D0"), (0.48, "EFE4EC"), (0.70, "9AA0AF"), (1.0, "DCE8E4")]


def load(path):
    with urlopen(f"{SOURCE}/{path}", timeout=60) as answer:
        return TTFont(BytesIO(answer.read()))


def cut(font, weight, characters, name):
    instantiateVariableFont(font, {"wght": weight}, inplace=True)
    options = Options()
    options.layout_features = ["kern", "mark", "ccmp", "locl"]
    options.name_IDs = [0, 1, 2, 3, 4, 5, 6, 13, 14]
    subsetter = Subsetter(options)
    subsetter.populate(text=characters)
    subsetter.subset(font)
    for record in font["name"].names:
        if record.nameID in (1, 4, 6):
            record.string = name
    return font


def paint(font):
    """Gives every digit a gradient from the upper left to the lower right corner."""
    top, right = font["OS/2"].sCapHeight, max(width for width, _ in font["hmtx"].metrics.values())
    stops = [(place, index) for index, (place, _) in enumerate(PEARL)]
    glyphs = {}
    for name in {font.getBestCmap()[ord(c)] for c in DIGITS if c != " "}:
        gradient = {
            "Format": PaintFormat.PaintLinearGradient,
            "ColorLine": {"ColorStop": stops, "Extend": "pad"},
            "x0": 0, "y0": top, "x1": right, "y1": 0, "x2": -top, "y2": top - right,
        }
        glyphs[name] = {"Format": PaintFormat.PaintGlyph, "Glyph": name, "Paint": gradient}
    font["COLR"] = buildCOLR(glyphs, version=1, glyphMap=font.getReverseGlyphMap())
    colors = [tuple(int(value[i:i + 2], 16) / 255 for i in (0, 2, 4)) + (1.0,) for _, value in PEARL]
    font["CPAL"] = buildCPAL([colors])


def system(path, name, out):
    """A whole font for the system. Returns its family with the weights that Android asks for."""
    file = f"Centum{name}.ttf"
    load(path).save(out / file)
    fonts = "".join(
        f'<font weight="{w}" style="normal">{file}<axis tag="wght" stylevalue="{w}"/></font>' for w in (300, 400, 500, 600, 700)
    )
    return f'<family customizationType="new-named-family" name="centum-{name.lower()}">{fonts}</family>'


def main():
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    cut(load("unbounded/Unbounded%5Bwght%5D.ttf"), 200, DIGITS, "CentumTime").save(out / "CentumTime.ttf")
    pearl = cut(load("unbounded/Unbounded%5Bwght%5D.ttf"), 300, DIGITS, "CentumPearl")
    paint(pearl)
    pearl.save(out / "CentumPearl.ttf")
    families = [
        f'<family customizationType="new-named-family" name="centum-{name.lower()}">'
        f'<font weight="400" style="normal">Centum{name}.ttf</font></family>' for name in ("Time", "Pearl")
    ]
    families += [system(path, name, out) for name, path in SYSTEM.items()]
    # The builder puts these lines into the list of additional fonts of the system.
    (out / "families.xml").write_text("\n".join(families) + "\n", encoding="utf-8")
    for file in sorted(out.glob("*.ttf")):
        print(file.name, file.stat().st_size, "bytes")


if __name__ == "__main__":
    main()
