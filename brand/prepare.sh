#!/usr/bin/env bash
# Makes the wallpapers that the app needs before it can be built. Usage: bash brand/prepare.sh
# Needs Python with NumPy and Pillow.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
python3 "$here/wallpaper.py" "$here/../apps/centum/app/src/main/res/drawable-nodpi" "$here/out/default_wallpaper.png"
