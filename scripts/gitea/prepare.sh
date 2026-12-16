#!/usr/bin/env bash
# Only run in the disposable x86_64 Gitea job container.
set -euo pipefail
: "${BUILD_ROOT:?}" "${ANDROID_HOME:?}"
install_as_root=()
if (( EUID != 0 )); then install_as_root=(sudo -n); fi
"${install_as_root[@]}" apt-get update -qq
"${install_as_root[@]}" env DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
    bison flex gcc g++ make patch pkg-config python3 python3-mako dpkg xz-utils unzip
sdkmanager --sdk_root="$ANDROID_HOME" --install \
    'platforms;android-34' 'platforms;android-36' 'platforms;android-37.0' 'platforms;android-37.1' \
    'build-tools;36.0.0' 'ndk;27.1.12297006' 'ndk;29.0.14206865' 'cmake;3.22.1'

git submodule update --init --depth 1 termux-am termux-terminal-emulator
fetch_pinned() {
    local dir="$BUILD_ROOT/$1"
    git init -q "$dir"
    git -C "$dir" remote add origin "https://github.com/kriz84/$1.git"
    git -C "$dir" fetch --no-tags --depth 1 origin "$2"
    git -C "$dir" checkout -q --detach FETCH_HEAD
    [[ $(git -C "$dir" rev-parse HEAD) == "$2" ]]
}
if [[ ${CANARY_ENGINE:-false} == true ]]; then
    fetch_pinned antigem_languages 73fd28b2458032a07e4645d241209803ebea2ea7
else
    fetch_pinned antigem_languages 2f243c9a700c4f9cb764d7d3afd423574953e33f
fi
fetch_pinned antigem_plugins 0eb0d6eddf1eef45e765041cc25d72b63fa27389
fetch_pinned termux-x11 991b4302d2e35693ff71c6c8c0e18ef7ec38815a
git -C "$BUILD_ROOT/termux-x11" apply "$PWD/scripts/gitea/x11-owner.patch"
git -C "$BUILD_ROOT/termux-x11" submodule update --init --recursive --depth 1 --jobs 3
mkdir "$BUILD_ROOT/dist"
