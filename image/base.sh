# Sourced by the image scripts: downloads and unpacks the base image. Sets $image.
# shellcheck source=image/base.env
. "$(dirname "${BASH_SOURCE[0]}")/base.env"
tools=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 | sort -V | tail -n 1)
fetch_base() {
    # The mirrors sometimes cut the connection in the middle, and curl does not count that as a reason to try again.
    local try
    for try in 1 2 3 4 5 6; do
        curl -fsSL --retry 5 -C - -o base.7z "$BASE_URL" && break
        echo "Download stopped at $(stat -c %s base.7z 2> /dev/null || echo 0) bytes, going on (try $try)"
        sleep "${BASE_PAUSE:-15}"
    done
    echo "$BASE_SHA256  base.7z" | sha256sum -c -
    7z x -y base.7z > /dev/null
    rm base.7z
    image=$(find . -maxdepth 2 -name '*.img' -size +500M | head -n 1)
    if file "$image" | grep -q 'Android sparse'; then
        simg2img "$image" raw.img
        rm "$image"
        image=raw.img
    fi
}
