#!/usr/bin/env bash
# Build the independent AntiGem edition from a pinned dev snapshot, never the working tree.
set -euo pipefail
export LC_ALL=C TZ=UTC
here=$(cd "$(dirname "$0")" && pwd)
revision=863eed3ccdefc265566d8d11c3dcd48bad86b9d0
busybox=ce8fe28eb4dd696dff8f94410a62b1ca269199ca
out=$(realpath -m "${1:?Provide a new output directory}")
[[ ! -e $out && ! -L $out ]] || { echo "Output already exists: $out" >&2; exit 1; }
scratch=$(mktemp -d)
trap 'rm -rf -- "$scratch"' EXIT
source_tree=${DROIDSPACES_SOURCE:-"$here/../../../Droidspaces-OSS"}
helper_tree=${BUSYBOX_SOURCE:-"$source_tree/external/busybox"}

checkout() {
    local dest=$1 local_tree=$2 url=$3 commit=$4
    git init --quiet "$dest"
    if git -C "$local_tree" cat-file -e "$commit^{commit}" 2>/dev/null; then
        url=$(realpath "$local_tree")
    fi
    git -C "$dest" fetch --quiet --no-tags --depth=1 "$url" "$commit"
    git -C "$dest" checkout --quiet --detach FETCH_HEAD
    [[ $(git -C "$dest" rev-parse HEAD) == "$commit" ]]
}

# On Debian the musl specs and kernel headers can be used without installing
# wrappers in /usr/local. Keep glibc's headers out of the musl include path.
if ! command -v aarch64-linux-musl-gcc >/dev/null; then
    root=${MUSL_SYSROOT:-}
    specs=$root/usr/lib/aarch64-linux-musl/musl-gcc.specs
    [[ -s $specs ]] || { echo "Need aarch64-linux-musl-gcc or musl-dev:arm64" >&2; exit 1; }
    mkdir "$scratch/headers" "$scratch/bin"
    for d in linux asm-generic mtd rdma scsi sound video xen drm misc; do
        if [[ -d "$root/usr/include/$d" ]]; then ln -s "$root/usr/include/$d" "$scratch/headers/$d"; fi
    done
    ln -s "$root/usr/include/aarch64-linux-gnu/asm" "$scratch/headers/asm"
    if [[ -n $root ]]; then
        sed "s@/usr/@$root/usr/@g" "$specs" > "$scratch/target.specs"
        specs=$scratch/target.specs
    fi
    printf '#!/bin/sh\nexec aarch64-linux-gnu-gcc -specs "%s" -idirafter "%s" "$@"\n' \
        "$specs" "$scratch/headers" > "$scratch/bin/aarch64-linux-musl-gcc"
    chmod +x "$scratch/bin/aarch64-linux-musl-gcc"
    for tool in gcc-ar strip; do
        ln -s "$(command -v "aarch64-linux-gnu-$tool")" "$scratch/bin/aarch64-linux-musl-$tool"
    done
    export PATH="$scratch/bin:$PATH"
fi

checkout "$scratch/src" "$source_tree" https://github.com/kriz84/Droidspaces-OSS.git "$revision"
[[ $(git -C "$scratch/src" rev-parse HEAD:external/busybox) == "$busybox" ]]
checkout "$scratch/src/external/busybox" "$helper_tree" https://github.com/Droidspaces/busybox-droidspaces.git "$busybox"
cd "$scratch/src"
git apply "$here/antigem.patch"
export SOURCE_DATE_EPOCH=$(git log -1 --format=%ct)
make NPROC="${NPROC:-2}" aarch64 busybox-aarch64
dest="$scratch/assets"
mkdir "$dest"
for tool in droidspaces busybox; do
    binary="output/$tool-aarch64"
    readelf -h "$binary" | grep -q 'Machine:.*AArch64'
    if readelf -l "$binary" | grep -q INTERP; then echo "$tool needs a loader" >&2; exit 1; fi
    install -m 0644 "$binary" "$dest/$tool"
done
for script in rootfs_jail.sh post_extract_fixes.sh validate_rootfs.sh sparsemgr.sh; do
    sed 's@/data/local/Droidspaces/@/data/local/antigem/droidspaces/@g' \
        "Android/app/src/main/assets/$script" > "$dest/$script"
done
cp LICENSE "$dest/Droidspaces.LICENSE"
cp external/busybox/LICENSE "$dest/BusyBox.LICENSE"
patch=$(sha256sum "$here/antigem.patch")
cat > "$dest/sources.txt" <<EOF
Droidspaces 7.6.0 (GPL-3.0-or-later) https://github.com/kriz84/Droidspaces-OSS/tree/$revision
AntiGem changes: scripts/droidspaces/antigem.patch (${patch%% *})
BusyBox (GPL-2.0-only) https://github.com/Droidspaces/busybox-droidspaces/tree/$busybox
Build: scripts/droidspaces/build.sh
EOF
cp "$here/module.prop" "$here/service.sh" "$dest/"
(cd "$dest" && sha256sum droidspaces busybox *.sh module.prop > SHA256SUMS && sha256sum -c SHA256SUMS)
mkdir -p "$(dirname "$out")"
mv -T "$dest" "$out"
