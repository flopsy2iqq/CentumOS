#!/usr/bin/env bash
# Build the CentumOS kernel for the OnePlus Nord N100 (billie2).
# Usage: bash kernel/build.sh <work dir> <output dir> [make targets, "Image dtbs" by default]
# Needs an x86-64 Linux host; see .github/workflows/kernel.yml for the packages.
set -euo pipefail

here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
mkdir -p "$1" "$2"
read -ra targets <<< "${3:-Image dtbs}"
work=$(cd "$1" && pwd)
dist=$(cd "$2" && pwd)
# shellcheck source=kernel/source.env
. "$here/source.env"

if [ ! -x "$work/$CLANG_VERSION/bin/clang" ]; then
    echo "== Compiler $CLANG_VERSION"
    mkdir -p "$work/$CLANG_VERSION"
    curl -fsSL --retry 5 --retry-delay 10 -o "$work/clang.tar.gz" "$CLANG_URL"
    tar -xzf "$work/clang.tar.gz" -C "$work/$CLANG_VERSION"
    rm "$work/clang.tar.gz"
fi

if [ ! -d "$work/linux/.git" ]; then
    echo "== Kernel source $KERNEL_COMMIT"
    git init -q "$work/linux"
    git -C "$work/linux" fetch -q --depth=1 "$KERNEL_REPO" "$KERNEL_COMMIT"
    git -C "$work/linux" checkout -q FETCH_HEAD
    for patch in "$here"/patches/*.patch; do
        [ -e "$patch" ] || continue
        echo "== Patch $(basename "$patch")"
        git -C "$work/linux" apply --verbose "$patch"
    done
fi

export PATH="$work/$CLANG_VERSION/bin:$PATH"
export KBUILD_BUILD_USER=centum KBUILD_BUILD_HOST=builder
make_kernel() {
    make -C "$work/linux" O="$work/out" ARCH=arm64 LLVM=1 LLVM_IAS=1 \
        HOSTCC=gcc HOSTCXX=g++ DTC_EXT="$(command -v dtc)" \
        CROSS_COMPILE=aarch64-linux-gnu- \
        CROSS_COMPILE_ARM32=arm-linux-gnueabi- \
        CROSS_COMPILE_COMPAT=arm-linux-gnueabi- \
        OEM_TARGET_PRODUCT="$KERNEL_PRODUCT" "$@"
}

echo "== Configure"
make_kernel "$KERNEL_DEFCONFIG"
"$work/linux/scripts/kconfig/merge_config.sh" -m -O "$work/out" "$work/out/.config" "$here/centum.config"
make_kernel olddefconfig

# olddefconfig silently drops options whose dependencies are missing, so check every one.
while IFS= read -r option; do
    case "$option" in CONFIG_*=*) ;; *) continue ;; esac
    grep -qxF "$option" "$work/out/.config" || { echo "Option was not accepted: $option" >&2; exit 1; }
done < "$here/centum.config"

echo "== Build"
make_kernel -j"$(nproc)" "${targets[@]}"

boot="$work/out/arch/arm64/boot"
cp "$work/out/.config" "$dist/kernel.config"
for target in "${targets[@]}"; do
    case "$target" in
        Image) cp "$boot/Image" "$dist/" ;;
        dtbs)
            mkdir -p "$dist/dts"
            find "$boot/dts" \( -name '*.dtb' -o -name '*.dtbo' \) -exec cp -t "$dist/dts" {} +
            [ -n "$(find "$dist/dts" -name '*.dtbo')" ] || { echo "No device tree overlay was built" >&2; exit 1; }
            ;;
    esac
done
make_kernel -s kernelrelease | tail -n 1 > "$dist/kernel.release"
(cd "$dist" && find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS)

echo "== Done: $(cat "$dist/kernel.release")"
find "$dist" -type f -exec ls -la {} +
