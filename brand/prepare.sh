#!/usr/bin/env bash
# Makes the pictures and fonts that the app needs before it can be built. Usage: bash brand/prepare.sh
# Needs Python with NumPy, Pillow and fontTools, and the internet for the two free fonts.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
res="$here/../apps/centum/app/src/main/res"
python3 "$here/fonts.py" "$res/font"
python3 "$here/wallpaper.py" "$res/drawable-nodpi" "$here/out/default_wallpaper.png"
