#!/usr/bin/env bash
# Only in the disposable x86_64 build job. Never alter the runner's dpkg architectures.
set -euo pipefail
: "${BUILD_ROOT:?}"
case "$VARIANT" in verify|debug|release|both) ;; *) exit 1 ;; esac
[[ $(dpkg --print-architecture) == amd64 ]]
root=()
if (( EUID != 0 )); then root=(sudo -n); fi
"${root[@]}" apt-get install -y --no-install-recommends gcc-aarch64-linux-gnu bzip2
. /etc/os-release
case "$ID" in
    ubuntu) mirror=https://ports.ubuntu.com/ubuntu-ports; areas="main universe" ;;
    debian) mirror=https://deb.debian.org/debian; areas=main ;;
    *) echo "Use a Debian or Ubuntu job image" >&2; exit 1 ;;
esac
repo=$BUILD_ROOT/arm-packages
mkdir -p "$repo/lists/partial"
printf 'deb [arch=arm64] %s %s %s\n' "$mirror" "$VERSION_CODENAME" "$areas" > "$repo/sources.list"
(
    cd "$repo"
    apt=(apt-get -o APT::Architecture=arm64 -o Dir::Etc::sourcelist="$repo/sources.list"
        -o Dir::Etc::sourceparts=- -o Dir::State::lists="$repo/lists" -o Dir::Cache="$repo/cache"
        -o Debug::NoLocking=true)
    "${apt[@]}" update -qq
    "${apt[@]}" download musl-dev:arm64 linux-libc-dev:arm64
    for package in *.deb; do dpkg-deb -x "$package" "$repo/target"; done
)
MUSL_SYSROOT="$repo/target" bash scripts/droidspaces/build.sh "$BUILD_ROOT/engine"
