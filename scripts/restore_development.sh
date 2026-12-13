#!/usr/bin/env bash
# Run in Bash from the extracted development archive. Existing working copies are left alone.
set -euo pipefail
umask 077

parent=$(realpath "${1:-$HOME}")
cd "$(dirname "${BASH_SOURCE[0]}")"
source_dir=$(pwd -P)
sha256sum -c SHA256SUMS
target=$(mktemp -d "$parent/antigem-wiederhergestellt.XXXXXXXX")
export GIT_ALLOW_PROTOCOL=file
git clone --quiet -b standalone-dev ./antigem.bundle "$target/antigem"
git clone --quiet -b android-tools-dev ./antigem_plugins.bundle "$target/antigem_plugins"
tar -xzf termux-am.git.tar.gz -C "$target"
tar -xzf termux-terminal-emulator.git.tar.gz -C "$target"
cd "$target/antigem"
git submodule init
git -c submodule.termux-am.url="file://$target/termux-am.git" \
    -c submodule.termux-terminal-emulator.url="file://$target/termux-terminal-emulator.git" \
    submodule update --init --recursive
git submodule sync

for name in antigem antigem_plugins termux-am termux-terminal-emulator; do
    case "$name" in
        antigem|antigem_plugins) dir="$target/$name" ;;
        *) dir="$target/antigem/$name" ;;
    esac
    wanted=$(awk -v n="$name" '$1 == n {print $3}' "$source_dir/Commits.txt")
    git -C "$dir" fsck --full --no-dangling
    actual=$(git -C "$dir" rev-parse HEAD)
    [ "$actual" = "$wanted" ] && [ -z "$(git -C "$dir" status --porcelain)" ] ||
        { printf 'Prüfung fehlgeschlagen für %s\n' "$name" >&2; exit 1; }
    printf '%s geprüft bei %s\n' "$name" "$actual"
done
printf 'Wiederhergestellt unter %s\n' "$target"
