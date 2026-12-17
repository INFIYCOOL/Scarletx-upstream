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
app_branch=$(awk '$1 == "antigem" {print $2}' Commits.txt)
case "$app_branch" in
    standalone|standalone-dev|antigem-canary) ;;
    *) printf 'Unbekannter App-Zweig in Commits.txt\n' >&2; exit 1 ;;
esac
git clone --quiet -b "$app_branch" ./antigem.bundle "$target/antigem"
plugin_branch=$(awk '$1 == "antigem_plugins" {print $2}' Commits.txt)
case "$plugin_branch" in
    toolchain-dev|android-tools-dev) git clone --quiet -b "$plugin_branch" ./antigem_plugins.bundle "$target/antigem_plugins" ;;
    *) printf 'Unbekannter Plugin-Zweig in Commits.txt\n' >&2; exit 1 ;;
esac
declare -A locations=([antigem]=antigem [antigem_plugins]=antigem_plugins)
if [ -f ./antigem_languages.bundle ]; then
    language_branch=$(awk '$1 == "antigem_languages" {print $2}' Commits.txt)
    case "$language_branch" in
        languages-dev|antigem-canary) ;;
        *) printf 'Unbekannter Sprachzweig in Commits.txt\n' >&2; exit 1 ;;
    esac
    git clone --quiet -b "$language_branch" ./antigem_languages.bundle "$target/antigem_languages"
    locations[antigem_languages]=antigem_languages
fi
restore_modules() {
    local project=$1 dir="$target/$1" key path archive
    local -a overrides=()
    # X11's submodule keys still start with app/ even though their paths now start with lorie/.
    while read -r key path; do
        if [ "$project" = termux-x11 ]; then
            [[ $path =~ ^lorie/src/main/cpp/[A-Za-z0-9_-]+$ ]] || exit 1
            archive="x11-${path##*/}"
        else
            [[ $path = termux-am || $path = termux-terminal-emulator ]] || exit 1
            archive=$path
        fi
        locations[$archive]="$project/$path"
        tar -xzf "$source_dir/$archive.git.tar.gz" -C "$target"
        overrides+=(-c "${key%.path}.url=file://$target/$archive.git")
    done < <(git -C "$dir" config -f .gitmodules --get-regexp '^submodule\..*\.path$')
    [ "${#overrides[@]}" -gt 0 ] || exit 1
    git -C "$dir" "${overrides[@]}" submodule update --quiet --init --recursive
    git -C "$dir" submodule sync --quiet
}
restore_modules antigem
if [ -f ./termux-x11.bundle ]; then
    git clone --quiet -b antigem-x11-dev ./termux-x11.bundle "$target/termux-x11"
    locations[termux-x11]=termux-x11
    restore_modules termux-x11
fi

[ "${#locations[@]}" -eq "$(wc -l < "$source_dir/Commits.txt")" ] || exit 1
while read -r name branch wanted; do
    dir="$target/${locations[$name]}"
    git -C "$dir" fsck --full --no-dangling
    actual=$(git -C "$dir" rev-parse HEAD)
    if [ "$branch" != pinned ]; then [ "$(git -C "$dir" branch --show-current)" = "$branch" ] || exit 1; fi
    [ "$actual" = "$wanted" ] && [ -z "$(git -C "$dir" status --porcelain)" ] ||
        { printf 'Prüfung fehlgeschlagen für %s\n' "$name" >&2; exit 1; }
    printf '%s geprüft bei %s\n' "$name" "$actual"
done < "$source_dir/Commits.txt"
printf 'Wiederhergestellt unter %s\n' "$target"
