#!/usr/bin/env python3
"""Draws the wallpapers: folds of black pearl, computed from smooth noise. No photo and no foreign picture is used.

Usage: python3 brand/wallpaper.py <folder for the app resources> <default_wallpaper.png>. Needs NumPy and Pillow.
"""
import sys
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path

import numpy as np
from PIL import Image

W, H = 720, 1600
# Chosen out of about eighty: calm behind the clock, light in the lower half. The first one is the default.
PEARLS = [
    (139, dict(folds=2.486, warp=1.165, turn=0.882, sat=0.223)),
    (138, dict(folds=3.470, warp=1.058, turn=0.895, sat=0.145)),
    (21, dict(folds=2.6, warp=1.5, turn=0.5)),
    (12, dict(folds=4.2, turn=1.25)),
    (58, dict(folds=3.0, warp=1.2, turn=1.0, sat=0.26)),
    (148, dict(folds=2.949, warp=1.144, turn=1.238, sat=0.16)),
    (110, dict(folds=3.297, warp=1.299, turn=0.688, sat=0.172)),
    (45, dict(folds=3.0, warp=1.1, turn=2.2)),
]


def smooth(cell, rng):
    """A small random grid enlarged with cubic curves."""
    rows, columns = int(H / cell) + 4, int(W / cell) + 4
    grid = rng.random((rows, columns)).astype(np.float32) * 2 - 1
    field = np.asarray(Image.fromarray(grid).resize((int(columns * cell), int(rows * cell)), Image.BICUBIC))
    return field[cell:cell + H, cell:cell + W]


def pearl(seed, folds, warp=1.0, turn=0.9, sat=0.16):
    rng = np.random.default_rng(seed)
    y, x = np.mgrid[0:H, 0:W].astype(np.float32)
    u, v = x / W, y / W
    n1, n2, n3, n4 = smooth(420, rng), smooth(420, rng), smooth(200, rng), smooth(700, rng)
    p = u * np.cos(turn) + v * np.sin(turn) + 0.42 * warp * n1 + 0.10 * warp * n3
    q = -u * np.sin(turn) + v * np.cos(turn) + 0.36 * warp * n2
    phase = 2 * np.pi * p * folds * 0.42 + 1.8 * n4 + 1.1 * np.sin(q * 2.1 + n1 * 2)
    # Sharp crests and wide soft valleys.
    height = np.exp(1.25 * np.sin(phase)) * 0.30 + 0.12 * np.sin(phase * 0.5 + q * 3)
    gy, gx = np.gradient(height * 78)
    nz = 1 / np.sqrt(gx * gx + gy * gy + 1)
    nx, ny = -gx * nz, -gy * nz
    light = np.array([-0.5, -0.75, 0.62])
    light /= np.linalg.norm(light)
    half = light + np.array([0, 0, 1])
    half /= np.linalg.norm(half)
    diffuse = np.clip(nx * light[0] + ny * light[1] + nz * light[2], 0, 1)
    shine = np.clip(nx * half[0] + ny * half[1] + nz * half[2], 0, 1)
    rim = 1 - nz
    brightness = 0.030 * diffuse**3 + 0.62 * (0.40 * shine**22 + 0.62 * shine**80) + 0.10 * rim**1.8
    # The colours of a thin film, only where light falls.
    film = phase * 0.16 + rim * 2.2 + 0.7 * n2
    tint = np.stack([0.5 + 0.5 * np.cos(2 * np.pi * (film + shift)) for shift in (0.0, 0.33, 0.67)], -1)
    color = brightness[..., None] * (1 - sat + 2 * sat * tint) + np.array([0.006, 0.0065, 0.0085])
    # Quieter at the top and at the bottom, where text and icons are.
    middle = np.clip(np.sin(np.pi * np.clip((v / (H / W) - 0.02) / 0.96, 0, 1)), 0, 1) ** 0.8
    color = 1 - np.exp(-color * (0.5 + 0.5 * middle)[..., None] * 1.5)
    color = np.sqrt(np.clip(color, 0, 1))
    # A little grain hides the steps between dark shades.
    color += (rng.random((H, W, 1)) - 0.5) / 255 * 2.2
    return Image.fromarray((np.clip(color, 0, 1) * 255 + 0.5).astype(np.uint8))


def draw(job):
    number, (seed, options), out, default = job
    image = pearl(seed, **options)
    image.save(out / f"pearl_{number}.webp", quality=98, method=4)
    image.resize((180, 400), Image.LANCZOS).save(out / f"pearl_{number}_small.webp", quality=88)
    if number == 1:
        image.save(default)


def main():
    out, default = Path(sys.argv[1]), Path(sys.argv[2])
    out.mkdir(parents=True, exist_ok=True)
    default.parent.mkdir(parents=True, exist_ok=True)
    with ProcessPoolExecutor(4) as pool:
        list(pool.map(draw, [(i, p, out, default) for i, p in enumerate(PEARLS, 1)]))


if __name__ == "__main__":
    main()
