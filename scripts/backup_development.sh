#!/usr/bin/env bash
# Private offline source checkpoint for AntiGem and its companion plugin, run by hand in Ubuntu.
set -euo pipefail
umask 077

app=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)
plugins="$app/../antigem_plugins"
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

check_repo "$app" standalone-dev
check_repo "$plugins" android-tools-dev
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

bundle antigem "$app" standalone-dev 464aa0b818cd2ecfd58323ebf70f7d8f94e1fd1d
bundle antigem_plugins "$plugins" android-tools-dev 35ebc3545923ffccf90d130c3259b553763f058e
app_id=$(awk '$1 == "antigem" {print $3}' "$dest/Commits.txt")
git -C "$app" show "$app_id:docs/antigem-sichern.md" > "$dest/WEITER.md"
git -C "$app" show "$app_id:scripts/restore_development.sh" > "$dest/wiederherstellen.sh"

# The two checkouts can be shallow. Keep only the gitlink commit and its trees and blobs.
# Do not archive .git/config, local hooks, working files or credentials from the host.
for module in termux-am termux-terminal-emulator; do
    pin=$(git -C "$app" rev-parse "$app_id:$module")
    repo="$app/$module"
    [ "$(git -C "$repo" rev-parse HEAD)" = "$pin" ] || fail "Bitte die festgelegte Revision von $module initialisieren."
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
done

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
