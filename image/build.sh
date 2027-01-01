#!/usr/bin/env bash
# Turns the base image into CentumOS. Usage: bash image/build.sh <work dir> <folder with the built APKs>
# Needs Linux, sudo, 7z, Python with NumPy and Pillow, and the Android build tools.
#
# CENTUM_KEY and CENTUM_CERT point to the signing key (PK8 and PEM, RSA 4096). Without them a new key is made for this
# build only. Android refuses to update apps when their key changes, so sign.sh puts the final signature in later.
#
# Results: system.img and centum.patch. The image contains Google apps, it is for your own phone and must not be published.
# The patch only holds what the base image does not have. Together with the base image it gives the same system.img.
set -euo pipefail
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
apks=$(realpath "$2")
version=$(cat "$here/VERSION")
mkdir -p "$1"
cd "$1"
. "$here/base.sh"

if [ -z "${CENTUM_KEY:-}" ]; then
    echo "== No signing key given, making one for this build"
    openssl req -x509 -newkey rsa:4096 -nodes -days 10000 -subj /CN=CentumOS -keyout key.pem -out cert.pem 2> /dev/null
    openssl pkcs8 -topk8 -nocrypt -in key.pem -outform DER -out key.pk8
    CENTUM_KEY=$PWD/key.pk8
    CENTUM_CERT=$PWD/cert.pem
fi
# Without the old JAR signature (v1), which Android 14 does not need. It would store the name of the key file and the
# certificate as files inside the APK, and then its size would change with the key.
sign() { # source target
    # Code for the processor is read straight out of the APK, so it has to start at a page of memory (-p).
    "$tools/zipalign" -p -f 4 "$1" aligned.apk
    "$tools/zipalign" -c -p 4 aligned.apk
    "$tools/apksigner" sign --min-sdk-version 34 --v1-signing-enabled false --key "$CENTUM_KEY" --cert "$CENTUM_CERT" --out "$2" aligned.apk
}

echo "== Base image"
fetch_base
cp --sparse=always "$image" base.img
truncate -s +128M "$image"
e2fsck -fy "$image" > /dev/null || [ $? -le 1 ]
resize2fs "$image" 2> /dev/null
mkdir -p root
sudo mount -o loop,rw "$image" root
trap 'mountpoint -q root && sudo umount root' EXIT
s=root/system
find_apk() { sudo find "$s" -name "$1" -print -quit; }
# The new file takes the owner, the mode and the SELinux label of a file that is already there.
put() { # source target pattern
    sudo mkdir -p "$(dirname "$2")"
    sudo cp "$1" "$2"
    sudo chown --reference="$3" "$2"
    sudo chmod --reference="$3" "$2"
    sudo setfattr -n security.selinux -v "$(sudo getfattr -n security.selinux --only-values --absolute-names "$3" | tr -d '\0')" "$2"
}
put_dir() { # directory pattern
    sudo mkdir -p "$1"
    sudo chown --reference="$2" "$1"
    sudo chmod --reference="$2" "$1"
    sudo setfattr -n security.selinux -v "$(sudo getfattr -n security.selinux --only-values --absolute-names "$2" | tr -d '\0')" "$1"
}

echo "== Name, mark, boot animation, wallpaper"
python3 "$here/../brand/make.py" brand
python3 "$here/../brand/wallpaper.py" brand/walls brand/wallpaper.png
python3 "$here/../brand/icons.py" icons
python3 "$here/../brand/fonts.py" fonts
list=$s/product/etc/fonts_customization.xml
old=-
if sudo test -f "$list"; then sudo cat "$list" > fonts-old.xml; old=fonts-old.xml; fi
python3 "$here/add_fonts.py" fonts/families.xml "$old" fonts-new.xml
put fonts-new.xml "$list" "$(sudo find "$s/product/etc" -maxdepth 1 -type f -print -quit)"
font=$(sudo find "$s/fonts" -name 'Roboto*.ttf' -print -quit)
put_dir "$s/product/fonts" "$s/fonts"
for file in fonts/*.ttf; do put "$file" "$s/product/fonts/$(basename "$file")" "$font"; done
for name in bootanimation.zip bootanimation-dark.zip; do
    put brand/bootanimation.zip "$s/product/media/$name" "$s/product/media/bootanimation.zip"
done
mapfile -t branded < <(for name in framework-res org.lineageos.platform-res Settings LineageParts LineageSetupWizard \
    LineageSettingsProvider TrebuchetQuickStep SystemUI; do find_apk "$name.apk"; done)
python3 "$here/brand.py" "$tools/aapt2" "$(find_apk framework-res.apk)" brand/wallpaper.png icons overlays "${branded[@]}"
for overlay in overlays/*.apk; do
    sign "$overlay" signed.apk
    put signed.apk "$s/product/overlay/$(basename "$overlay")" "$(sudo find "$s/product/overlay" -maxdepth 1 -name '*__*.apk' -print -quit)"
done
prop=$(sudo grep -lE '^ro.lineage.display.version=' "$s/build.prop" "$s/product/etc/build.prop" "$s/system_ext/etc/build.prop" 2> /dev/null | head -n 1)
sudo sed -i -E "s/^ro.lineage.display.version=.*/ro.lineage.display.version=CentumOS $version/; s/^ro.build.display.id=.*/ro.build.display.id=CentumOS $version/" "$prop"

echo "== Centum"
pattern=$(find_apk SystemUI.apk)
: > resting.txt
files=()
while read -r name file place others; do
    case "$name" in "" | "#"*) continue ;; esac
    sign "$apks/$file-release-unsigned.apk" signed.apk
    put_dir "$s/system_ext/$place/$name" "$(dirname "$pattern")"
    put signed.apk "$s/system_ext/$place/$name/$name.apk" "$pattern"
    mv signed.apk "$name.apk"
    files+=("$name=$name.apk")
    for other in $others; do echo "$other" >> resting.txt; done
done < "$here/apps.txt"
permissions=$(sudo find "$s/system_ext/etc/permissions" -maxdepth 1 -name 'privapp*.xml' -print -quit)
put "$here/privapp-centum.xml" "$s/system_ext/etc/permissions/privapp-centum.xml" "$permissions"
rc=$(sudo find "$s/system_ext/etc/init" -maxdepth 1 -name '*.rc' -print -quit)
put "$here/centum.rc" "$s/system_ext/etc/init/centum.rc" "$rc"
put_dir "$s/system_ext/etc/centum" "$(dirname "$rc")"
put "$here/first.sh" "$s/system_ext/etc/centum/first.sh" "$rc"
put resting.txt "$s/system_ext/etc/centum/resting.txt" "$rc"
sudo cp "$pattern" SystemUI.apk
sudo chown "$(id -u)" SystemUI.apk
python3 "$here/allow_plugin.py" SystemUI.apk SystemUI-new.apk
put SystemUI-new.apk "$pattern" "$pattern"

echo "== Check"
for file in "$pattern" "$s/system_ext/priv-app/Centum/Centum.apk" "$s/product/media/bootanimation.zip"; do
    sudo ls -lZ "$file"
done
"$tools/aapt2" dump xmltree --file AndroidManifest.xml SystemUI-new.apk | grep -A4 'permission.PLUGIN"' | head -n 5
sudo grep -hE 'display' "$prop"
df -m root | tail -n 1
sudo umount root
e2fsck -fy "$image" > /dev/null || [ $? -le 1 ]
mv "$image" system.img
ls -l system.img

echo "== Patch"
python3 "$here/patch.py" make base.img system.img centum.patch "${files[@]}"
sha256sum system.img centum.patch | tee SHA256SUMS
