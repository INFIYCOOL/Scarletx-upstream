#!/usr/bin/env bash
# Private offline checkpoint for AntiGem, its plugins, languages and the optional Termux:X11 checkout.
set -euo pipefail
umask 077

app=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)
plugins="$app/../antigem_plugins"
x11="$app/../termux-x11"
languages="$app/../antigem_languages"
parent=${1:-"$HOME/AntiGem-Sicherungen"}
fail() { printf '%s\n' "$*" >&2; exit 1; }

check_repo() {
    local dir=$1 branch=$2
    [ "$(git -C "$dir" branch --show-current)" = "$branch" ] || fail "In $dir wird $branch erwartet."
    git -C "$dir" diff --quiet HEAD -- || fail "In $dir gibt es Änderungen außerhalb des letzten Commits. Siehe git status."
    if [ -n "$(git -C "$dir" ls-files --others --exclude-standard | sed -n 1p)" ]; then
        printf 'Hinweis für %s. Unversionierte Dateien bleiben draußen. Bitte git status prüfen.\n' "$dir" >&2
    fi
}

app_branch=$(git -C "$app" branch --show-current)
case "$app_branch" in
    standalone|standalone-dev|antigem-canary) check_repo "$app" "$app_branch" ;;
    *) fail "Unerwarteter App-Zweig in $app." ;;
esac
plugin_branch=$(git -C "$plugins" branch --show-current)
case "$plugin_branch" in
    toolchain-dev|android-tools-dev) check_repo "$plugins" "$plugin_branch" ;;
    *) fail "In $plugins wird toolchain-dev oder android-tools-dev erwartet." ;;
esac
if [ -d "$languages" ]; then
    language_branch=$(git -C "$languages" branch --show-current)
    case "$language_branch" in
        languages-dev|antigem-canary) check_repo "$languages" "$language_branch" ;;
        *) fail "Unerwarteter Sprachzweig in $languages." ;;
    esac
fi
if [ -d "$x11" ]; then check_repo "$x11" antigem-x11-dev; fi
# Keep private reference images out of exports, including through older commits.
sensitive=$(git -C "$app" log --full-history -1 --format=%H HEAD -- ':(top,icase)Screenshots/')
[ -z "$sensitive" ] || fail 'Dateien aus Screenshots/ in der Git-Historie gefunden. Sicherung abgebrochen.'
mkdir -p -- "$parent"
out=$(mktemp -d "$(realpath "$parent")/$(date -u +%Y%m%d-%H%M%SZ)-XXXXXXXX")
dest="$out/entwicklungsstand"
tmp=$(mktemp -d "$out/.pruefung-XXXXXXXX")
trap 'rm -rf -- "$tmp"' EXIT
mkdir "$dest"

bundle() {
    local repo=$1 dir=$2 branch=$3 base=$4 oid
    oid=$(git -C "$dir" rev-parse "refs/heads/$branch")
    git -C "$dir" bundle create "$dest/$repo.bundle" "refs/heads/$branch"
    git -C "$dir" bundle verify "$dest/$repo.bundle" >/dev/null
    printf '%s  %s  %s\n' "$repo" "$branch" "$oid" >> "$dest/Commits.txt"
    git -C "$dir" log --reverse --format='%h  %s%n%b' "$base..$oid" > "$dest/$repo-Aenderungen.txt"
}

bundle antigem "$app" "$app_branch" 464aa0b818cd2ecfd58323ebf70f7d8f94e1fd1d
bundle antigem_plugins "$plugins" "$plugin_branch" 35ebc3545923ffccf90d130c3259b553763f058e
if [ -d "$languages" ]; then
    bundle antigem_languages "$languages" "$language_branch" 3282c890c40c1cea0dab920439ab7995c3da6a2a
fi
if [ -d "$x11" ]; then
    bundle termux-x11 "$x11" antigem-x11-dev 3b7cc0a6258dbce483de4b20bc62161ad8ef3e87
fi
app_id=$(awk '$1 == "antigem" {print $3}' "$dest/Commits.txt")
git -C "$app" show "$app_id:docs/antigem-sichern.md" > "$dest/WEITER.md"
git -C "$app" show "$app_id:scripts/restore_development.sh" > "$dest/wiederherstellen.sh"

# These checkouts can be shallow. Keep only the gitlink commit and its trees and blobs.
# Do not archive .git/config, local hooks, working files or credentials from the host.
pin_module() {
    local dir=$1 parent_id=$2 path=$3 module=$4 pin repo bare
    pin=$(git -C "$dir" rev-parse "$parent_id:$path")
    repo="$dir/$path"
    [ "$(git -C "$repo" rev-parse HEAD)" = "$pin" ] || fail "Bitte die festgelegte Revision von $module initialisieren."
    if [ -n "$(git -C "$repo" status --porcelain | sed -n 1p)" ]; then
        printf 'Hinweis für %s. Nur der festgelegte Commit wird gesichert. Lokale Änderungen und CMake-Patches bleiben draußen.\n' "$module" >&2
    fi
    bare="$tmp/$module.git"
    git init --quiet --bare --template= -b pinned "$bare"
    {
        git -C "$repo" rev-parse "$pin" "$pin^{tree}"
        git -C "$repo" ls-tree -r -t --format='%(objectname)' "$pin"
    } | sort -u | git -C "$repo" pack-objects --stdout | git --git-dir="$bare" index-pack --stdin >/dev/null
    printf '%s\n' "$pin" > "$bare/shallow"
    git --git-dir="$bare" update-ref refs/heads/pinned "$pin"
    tar -czf "$dest/$module.git.tar.gz" -C "$tmp" "$module.git"
    printf '%s  pinned  %s\n' "$module" "$pin" >> "$dest/Commits.txt"
}
for module in termux-am termux-terminal-emulator; do
    pin_module "$app" "$app_id" "$module" "$module"
done
if [ -f "$dest/termux-x11.bundle" ]; then
    x11_id=$(awk '$1 == "termux-x11" {print $3}' "$dest/Commits.txt")
    git -C "$x11" ls-tree -r "$x11_id" | awk '$1 == "160000" {print $4}' > "$tmp/x11-paths"
    [ -s "$tmp/x11-paths" ] || fail 'Keine X11-Unterprojekte gefunden.'
    while IFS= read -r path; do
        [[ $path =~ ^lorie/src/main/cpp/[A-Za-z0-9_-]+$ ]] || fail "Unbekannter X11-Pfad $path"
        pin_module "$x11" "$x11_id" "$path" "x11-${path##*/}"
    done < "$tmp/x11-paths"
fi

cd "$dest"
sha256sum *.bundle *.git.tar.gz *.txt WEITER.md wiederherstellen.sh > SHA256SUMS
cd "$out"
tar -czf "$tmp/test.tar.gz" entwicklungsstand
tar -xzf "$tmp/test.tar.gz" -C "$tmp"
# Publish only after a successful offline restore of the actual compressed archive.
GIT_ALLOW_PROTOCOL=file bash "$tmp/entwicklungsstand/wiederherstellen.sh" "$tmp" > "$tmp/pruefung.log" ||
    { cat "$tmp/pruefung.log" >&2; fail 'Die Wiederherstellungsprüfung ist fehlgeschlagen.'; }
mv "$tmp/test.tar.gz" entwicklungsstand.tar.gz
sha256sum entwicklungsstand.tar.gz > entwicklungsstand.tar.gz.sha256
cat "$dest/Commits.txt"
printf 'Offline wiederhergestellt und geprüft. Die Sicherung liegt unter\n%s/entwicklungsstand.tar.gz\n' "$out"
