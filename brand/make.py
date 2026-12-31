#!/usr/bin/env python3
"""Draws everything that carries the CentumOS mark: boot animation, wallpaper and the vector files.

The mark is a ring of one hundred ticks. Eighty are lit and form the letter C, the Roman numeral for one hundred.
Small sizes use a solid C with the same proportions.

Usage: python3 brand/make.py <output folder>. Needs Pillow.
"""
import io
import math
import sys
import zipfile
from pathlib import Path
from random import Random

from PIL import Image, ImageDraw

TICKS = 100
GAP = 20  # unlit ticks, centred on the right side
SILVER = (215, 217, 220)
SCALE = 4  # supersampling


def tick_angle(i):
    """Tick 0 is the first lit one, at the lower end of the C. The ticks run clockwise."""
    return math.radians(360 / TICKS * (GAP / 2 + 0.5 + i))


def draw_ring(size, light, inner=0.335, outer=0.45, width=0.0125, background=(0, 0, 0)):
    """light(i) gives the brightness of tick i from 0 to 1."""
    big = size * SCALE
    image = Image.new("RGB", (big, big), background)
    draw = ImageDraw.Draw(image)
    centre = big / 2
    half = big * width / 2
    for i in range(TICKS):
        level = max(0.0, min(1.0, light(i)))
        if level < 0.004:
            continue
        color = tuple(round(b + (s - b) * level) for s, b in zip(SILVER, background))
        a = tick_angle(i)
        dx, dy = math.cos(a), math.sin(a)
        corners = [
            (centre + dx * r * big + side * half * -dy, centre + dy * r * big + side * half * dx)
            for r, side in ((inner, -1), (outer, -1), (outer, 1), (inner, 1))
        ]
        draw.polygon(corners, fill=color)
    return image.resize((size, size), Image.LANCZOS)


LIT = TICKS - GAP
DIM = 0.10


def base(i):
    return 1.0 if i < LIT else DIM


def counting(frame, frames):
    """All hundred ticks light up one after another, then the gap of the C goes dim."""
    head = frame / (frames * 0.72) * TICKS
    closing = max(0.0, (frame / frames - 0.80) / 0.20)

    def light(i):
        on = max(0.0, min(1.0, (head - i) / 4))
        end = base(i)
        return on * (1 + (end - 1) * closing)

    return light


def waiting(frame, frames):
    """A soft highlight travels along the C. The first and the last frame match."""
    head = frame / frames * TICKS

    def light(i):
        behind = (head - i) % TICKS
        wave = math.exp(-((min(behind, TICKS - behind)) / 9) ** 2)
        return base(i) * (0.62 + 0.38 * wave) if frames else base(i)

    return light


def boot_animation(path, size=480, fps=30):
    count, wait, blend = 54, 72, 14
    parts = {
        "part0": [counting(f, count) for f in range(count)],
        "part1": [waiting(f, wait) for f in range(wait)],
    }
    full = counting(count, count)
    first = waiting(0, wait)
    parts["part0"] += [
        (lambda i, k=k: full(i) + (first(i) - full(i)) * k / blend) for k in range(1, blend)
    ]
    with zipfile.ZipFile(path, "w", zipfile.ZIP_STORED) as archive:
        archive.writestr("desc.txt", f"{size} {size} {fps}\nc 1 0 part0\np 0 0 part1\n")
        for name, frames in parts.items():
            for n, light in enumerate(frames):
                data = io.BytesIO()
                draw_ring(size, light).quantize(64).save(data, "PNG", optimize=True)
                archive.writestr(f"{name}/{n:04d}.png", data.getvalue())


def wallpaper(path, width=1080, height=2400):
    """Plain graphite, a little lighter at the top. The clock and the icons are the only things to look at."""
    top, bottom = (27, 29, 33), (13, 14, 16)
    random = Random(100)
    image = Image.new("RGB", (width, height))
    pixels = image.load()
    for y in range(height):
        share = y / (height - 1)
        exact = [a + (b - a) * share for a, b in zip(top, bottom)]
        for x in range(width):
            # Rounding with a little chance hides the steps between neighbouring shades.
            chance = random.random()
            pixels[x, y] = tuple(int(value + chance) for value in exact)
    image.save(path, "PNG", optimize=True)


def solid_c(size=24.0, outer=9.5, inner=6.6):
    """Path of the small mark: a ring with an opening of 20%, cut along the radii."""
    c = size / 2
    a = math.pi * GAP / TICKS
    x, y = math.cos(a), math.sin(a)
    p = lambda r, s: f"{c + r * x:.2f},{c + s * r * y:.2f}"
    return f"M{p(outer, 1)}A{outer},{outer} 0 1,1 {p(outer, -1)}L{p(inner, -1)}A{inner},{inner} 0 1,0 {p(inner, 1)}Z"


def mark_svg():
    lines = []
    for i in range(TICKS):
        a = tick_angle(i)
        x, y = math.cos(a), math.sin(a)
        opacity = "" if i < LIT else ' opacity="0.25"'
        lines.append(
            f'<line x1="{50 + 33.5 * x:.2f}" y1="{50 + 33.5 * y:.2f}" x2="{50 + 45 * x:.2f}" y2="{50 + 45 * y:.2f}"{opacity}/>'
        )
    return (
        '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100" role="img" aria-label="CentumOS">'
        '<style>g{stroke:#4b4f56}@media(prefers-color-scheme:dark){g{stroke:#d7d9dc}}</style>'
        '<g stroke-width="1.25">' + "".join(lines) + "</g></svg>\n"
    )


def main():
    out = Path(sys.argv[1])
    out.mkdir(parents=True, exist_ok=True)
    boot_animation(out / "bootanimation.zip")
    wallpaper(out / "wallpaper.png")
    (out / "mark.svg").write_text(mark_svg(), encoding="utf-8", newline="\n")
    print("small mark:", solid_c())


if __name__ == "__main__":
    main()
