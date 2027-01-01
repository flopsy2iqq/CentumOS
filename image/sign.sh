#!/usr/bin/env bash
# Makes the final system image from the base image and the patch, and signs the Centum apps with your own key.
# Usage: bash image/sign.sh <base.img> <patch dir> <key.pk8> <cert.pem> <new image>
# The patch dir holds centum.patch, the APKs that apps.txt names and apksigner.jar. Works in Git Bash on Windows too.
# JAVA and PYTHON can name other programs than java and python3. The key has to be RSA 4096, so that all sizes stay equal.
# The old JAR signature (v1) stays off for the same reason, see build.sh.
set -euo pipefail
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
base=$1 dir=$2 key=$3 cert=$4 new=$5
signed=$(mktemp -d "$(dirname "$new")/signed.XXXXXX")
files=()
while read -r name _; do
    case "$name" in "" | "#"*) continue ;; esac
    "${JAVA:-java}" -jar "$dir/apksigner.jar" sign --min-sdk-version 34 --v1-signing-enabled false --v4-signing-enabled false \
        --key "$key" --cert "$cert" --out "$signed/$name.apk" "$dir/$name.apk" < /dev/null
    files+=("$name=$signed/$name.apk")
done < "$here/apps.txt"
"${PYTHON:-python3}" "$here/patch.py" apply "$base" "$dir/centum.patch" "$new" "${files[@]}"
