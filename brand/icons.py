#!/usr/bin/env python3
"""Turns line drawings of the Arcticons project into icons for the home screen.

The launcher of Android has a place for them: a table of packages with one-colour drawings. This writes the table and the
drawings as resources of an overlay. The drawings are by the Arcticons Team, CC BY-SA 4.0, https://arcticons.com. They are
changed: the lines are thicker and the margin is smaller.

Usage: python3 brand/icons.py <res folder of the overlay>
"""
import re
import sys
import xml.etree.ElementTree as ET
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import urlopen

SOURCE = "https://raw.githubusercontent.com/Arcticons-Team/Arcticons/459a0113a626fa22c74929e544ef93844b2dba51"
THICKER = 1.35
VIEW = 41  # the visible part of the 48 units
MARK = "M19.69,17.58A9.5,9.5 0 1,1 19.69,6.42L17.34,8.12A6.6,6.6 0 1,0 17.34,15.88Z"
NUMBER = re.compile(r"[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?")
ARGUMENTS = dict(M=2, L=2, T=2, H=1, V=1, C=6, S=4, Q=4, A=7, Z=0)


class Unsupported(Exception):
    pass


def fetch(path):
    with urlopen(f"{SOURCE}/{path}", timeout=60) as answer:
        return answer.read().decode("utf-8")


def tidy(path):
    """Writes the path with clear separators. SVG allows arc flags without any, Android does not."""
    out, at, command, count = [], 0, None, 0
    while at < len(path):
        c = path[at]
        if c in " ,\t\r\n":
            at += 1
        elif c.isalpha():
            command, count, at = c, 0, at + 1
            out.append(c)
            if c.upper() not in ARGUMENTS:
                raise Unsupported(f"path command {c}")
        else:
            if command.upper() == "A" and count % 7 in (3, 4):
                if c not in "01":
                    raise Unsupported("arc flag")
                out.append(c)
                at += 1
            else:
                number = NUMBER.match(path, at)
                if not number:
                    raise Unsupported(f"path near {path[at:at + 8]}")
                out.append(number[0])
                at = number.end()
            count += 1
    return " ".join(out)


def shape(tag, a):
    n = lambda name, default=0.0: float(re.sub("px$", "", a.get(name, str(default))))
    if tag == "path":
        return tidy(a["d"])
    if tag in ("circle", "ellipse"):
        x, y = n("cx"), n("cy")
        rx, ry = (n("r"), n("r")) if tag == "circle" else (n("rx"), n("ry"))
        return f"M {x - rx} {y} a {rx} {ry} 0 1 0 {2 * rx} 0 a {rx} {ry} 0 1 0 {-2 * rx} 0 Z"
    if tag == "line":
        return f"M {n('x1')} {n('y1')} L {n('x2')} {n('y2')}"
    if tag == "rect":
        x, y, w, h = n("x"), n("y"), n("width"), n("height")
        rx = n("rx", n("ry"))
        ry = n("ry", rx)
        rx, ry = min(rx, w / 2), min(ry, h / 2)
        if not rx:
            return f"M {x} {y} h {w} v {h} h {-w} Z"
        arc = f"a {rx} {ry} 0 0 1"
        return (f"M {x + rx} {y} h {w - 2 * rx} {arc} {rx} {ry} v {h - 2 * ry} {arc} {-rx} {ry} "
                f"h {2 * rx - w} {arc} {-rx} {-ry} v {2 * ry - h} {arc} {rx} {-ry} Z")
    if tag in ("polyline", "polygon"):
        points = NUMBER.findall(a["points"])
        return "M " + " ".join(points[:2]) + " L " + " ".join(points[2:]) + (" Z" if tag == "polygon" else "")
    raise Unsupported(tag)


def group(transform):
    """Attributes of an Android group for a simple transform."""
    result = {}
    for name, values in re.findall(r"(\w+)\(([^)]*)\)", transform):
        v = [float(x) for x in NUMBER.findall(values)]
        if name == "translate" and not result:
            result |= {"translateX": v[0], "translateY": v[1] if len(v) > 1 else 0}
        elif name == "rotate" and "rotation" not in result:
            result |= {"rotation": v[0]} | ({"pivotX": v[1], "pivotY": v[2]} if len(v) == 3 else {})
        else:
            raise Unsupported(f"transform {transform}")
    return " ".join(f'android:{key}="{value}"' for key, value in result.items())


def convert(svg):
    root = ET.fromstring(svg)
    rules = {}
    for style in root.iter("{http://www.w3.org/2000/svg}style"):
        for names, body in re.findall(r"([^{}]+)\{([^}]*)\}", style.text or ""):
            for name in names.split(","):
                rules.setdefault(name.strip().lstrip("."), {}).update(declarations(body))
    lines = []

    def walk(node, inherited):
        tag = node.tag.split("}")[-1]
        if tag in ("defs", "style", "title", "desc", "metadata", "namedview"):
            return
        style = dict(inherited)
        style |= {k: node.get(k) for k in ("fill", "stroke", "stroke-width", "display") if node.get(k)}
        for name in node.get("class", "").split():
            style |= rules.get(name, {})
        style |= declarations(node.get("style", ""))
        if style.get("display") == "none":
            return
        transform = node.get("transform")
        if transform:
            lines.append(f"<group {group(transform)}>")
        if tag in ("svg", "g"):
            for child in node:
                walk(child, style)
        else:
            paint = ['android:pathData="%s"' % shape(tag, node.attrib)]
            if style.get("fill", "#000") not in ("none", "transparent"):
                paint.append('android:fillColor="#FFFFFFFF"')
            if style.get("stroke", "none") != "none":
                width = float(re.sub("px$", "", style.get("stroke-width", "1"))) * THICKER
                paint.append(f'android:strokeColor="#FFFFFFFF" android:strokeWidth="{width:g}" '
                             'android:strokeLineCap="round" android:strokeLineJoin="round"')
            lines.append(f"<path {' '.join(paint)}/>")
        if transform:
            lines.append("</group>")

    walk(root, {})
    return vector("".join(lines), VIEW, (VIEW - 48) / 2)


def declarations(text):
    return dict(part.strip().split(":", 1) for part in text.replace(" ", "").split(";") if ":" in part)


def vector(content, view, shift=0.0):
    if shift:
        content = f'<group android:translateX="{shift}" android:translateY="{shift}">{content}</group>'
    return ('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="48dp" android:height="48dp" '
            f'android:viewportWidth="{view}" android:viewportHeight="{view}">{content}</vector>\n')


def main():
    out = Path(sys.argv[1])
    for folder in ("drawable", "xml"):
        (out / folder).mkdir(parents=True, exist_ok=True)
    known = {}
    for package, drawing in re.findall(r'ComponentInfo\{([^/}]+)/[^}]*\}"\s+drawable="([^"]+)"', fetch("newicons/appfilter.xml")):
        known.setdefault(package, drawing)
    wanted = {}
    for line in (Path(__file__).parent / "apps.txt").read_text(encoding="utf-8").splitlines():
        if line and not line.startswith("#"):
            package, _, drawing = line.partition(" ")
            wanted[package] = [d for d in (drawing, known.get(package)) if d]

    def make(drawing):
        try:
            return drawing, convert(fetch(f"icons/black/{drawing}.svg")), None
        except (HTTPError, Unsupported, ET.ParseError, KeyError, ValueError) as error:
            return drawing, None, f"{drawing}: {error}"

    with ThreadPoolExecutor(24) as pool:
        made = {d: (xml, error) for d, xml, error in pool.map(make, {d for ds in wanted.values() for d in ds if d != "-"})}
    rows, missing = [], []
    (out / "drawable/centum_mark.xml").write_text(vector(f'<path android:fillColor="#FFFFFFFF" android:pathData="{MARK}"/>', 24), encoding="utf-8")
    for package, drawings in wanted.items():
        if drawings[:1] == ["-"]:
            rows.append((package, "centum_mark"))
            continue
        drawing = next((d for d in drawings if made[d][0]), None)
        if drawing is None:
            missing.append(package)
            continue
        (out / f"drawable/line_{drawing}.xml").write_text(made[drawing][0], encoding="utf-8")
        rows.append((package, f"line_{drawing}"))
    table = "".join(f'<icon package="{p}" drawable="@drawable/{d}"/>' for p, d in rows)
    (out / "xml/grayscale_icon_map.xml").write_text(f"<icons>{table}</icons>\n", encoding="utf-8")
    print(f"{len(rows)} apps with a line icon")
    print("without:", ", ".join(missing) or "none")
    print("problems:", "; ".join(error for _, error in made.values() if error) or "none")


if __name__ == "__main__":
    main()
