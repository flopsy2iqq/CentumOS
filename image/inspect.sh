#!/usr/bin/env bash
# Prints facts about the base image: size, signatures, plugin support and every place with a foreign logo or name.
# Usage: bash image/inspect.sh <work dir>. Needs Linux, sudo, 7z and the Android build tools.
set -euo pipefail
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=image/base.env
. "$here/base.env"
mkdir -p "$1"; cd "$1"
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -n 1)

curl -fsSL --retry 5 -o base.7z "$BASE_URL"
sha256sum base.7z
7z x -y base.7z > /dev/null
rm base.7z
image=$(find . -name '*.img' -size +500M | head -n 1)
if file "$image" | grep -q 'Android sparse'; then simg2img "$image" raw.img; rm "$image"; image=raw.img; fi
mkdir -p root
sudo mount -o loop,ro "$image" root
trap 'sudo umount root' EXIT
s=root/system
[ -d "$s/app" ] || s=root
echo "== Size"; ls -l "$image"; df -m root | tail -n 1; sudo du -sm "$s"/* 2>/dev/null | sort -rn | head -n 12
echo "== Properties"; sudo cat "$s/build.prop" | grep -iE 'lineage|build.type|build.tags|debuggable|display.id|security_patch|version.release|zygote|flavor' | grep -viE 'user@|host=' || true

find_apk() { sudo find "$s" -name "$1" | head -n 1; }
echo "== Signatures"
for name in SystemUI.apk framework-res.apk Settings.apk LineageParts.apk; do
    apk=$(find_apk "$name"); [ -n "$apk" ] || { echo "$name missing"; continue; }
    echo "$apk $(sudo "$tools/apksigner" verify --min-sdk-version 35 --print-certs "$apk" 2>/dev/null | grep -m1 'SHA-256')"
done
curl -fsSL 'https://android.googlesource.com/platform/build/+/refs/heads/main/target/product/security/platform.x509.pem?format=TEXT' | base64 -d > platform.pem
echo "public platform key $(openssl x509 -in platform.pem -outform DER | sha256sum | cut -d' ' -f1)"

echo "== Plugin list of SystemUI"
"$tools/aapt2" dump resources "$(find_apk SystemUI.apk)" 2>/dev/null | grep -A4 'array/config_pluginAllowlist' || true
echo "== Foreign logos and names"
sudo find "$s" \( -iname '*lineage*' -o -iname '*bootanim*' -o -iname '*wallpaper*' -o -iname '*updater*' -o -iname '*treble*' \) | sed "s#^$s/##" | grep -vE '/oat/|fsv_meta|treble-overlay|sysconfig|etc/permissions' | sort | head -n 90
for name in framework-res.apk org.lineageos.platform-res.apk Settings.apk LineageParts.apk SystemUI.apk LineageSetupWizard.apk TrebuchetQuickStep.apk TrebleApp.apk Updater.apk; do
    apk=$(find_apk "$name"); [ -n "$apk" ] || { echo "-- $name is not in the image"; continue; }
    echo "-- $name"
    "$tools/aapt2" dump resources "$apk" > dump.txt 2>/dev/null || true
    grep -oE 'resource 0x[0-9a-f]+ (drawable|mipmap|raw|string|array|color)/[A-Za-z0-9_.]*(lineage|logo)[A-Za-z0-9_.]*' dump.txt | cut -d' ' -f3 | sort -u | head -n 60 || true
    grep -oE '"[^"]*LineageOS[^"]*"' dump.txt | sort -u | head -n 25 || true
    grep -A3 -E 'drawable(-[a-z]+)?/default_wallpaper|bool/config_[a-z_]*plugin' dump.txt | head -n 8 || true
done
sudo find "$s" -name '*.apk' | while read -r apk; do
    label=$("$tools/aapt2" dump badging "$apk" 2>/dev/null | grep -m1 -oE "application-label:'[^']*'" || true)
    case "$label" in *[Ll]ineage*|*Trebuchet*|*Treble*|*MisterZ*) echo "label $label $(basename "$apk")" ;; esac
done
