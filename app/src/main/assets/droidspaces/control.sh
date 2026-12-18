#!/system/bin/sh
# Invoked from the signed APK with positional arguments, never sourced from shared storage.
set -eu
umask 077
PATH=/system/bin:/system/xbin
export PATH
parent=/data/local/antigem
base=$parent/droidspaces
modules=/data/adb/modules
module=$modules/antigem_droidspaces
action=$1
digest=$2
source_dir=$3
projects=$4
owner=$5
files='droidspaces busybox rootfs_jail.sh post_extract_fixes.sh validate_rootfs.sh sparsemgr.sh service.sh module.prop'
release=$base/releases/$digest
stage=
link=
cleanup() {
    if [ -n "$stage" ]; then rm -rf "$stage"; fi
    if [ -n "$link" ]; then rm -f "$link"; fi
}
trap cleanup EXIT
trap 'exit 1' INT TERM HUP

safe_dir() {
    [ -d "$1" ] && [ ! -L "$1" ] && [ "$(readlink -f "$1")" = "$1" ] || return 1
    case "$(stat -c '%u:%a' "$1")" in
        0:700|0:710|0:750|0:755|0:711|0:751) return 0 ;;
        *) return 1 ;;
    esac
}

owned_tree() {
    safe_dir "$parent" && safe_dir "$base" && safe_dir "$base/releases" &&
        [ -f "$base/.antigem-engine" ] && [ ! -L "$base/.antigem-engine" ] &&
        [ "$(cat "$base/.antigem-engine")" = "antigem-v1" ]
}

verify() {
    safe_dir "$1" || return 1
    for name in SHA256SUMS $files; do
        [ -f "$1/$name" ] && [ ! -L "$1/$name" ] || return 1
    done
    sum=$(sha256sum "$1/SHA256SUMS") || return 1
    [ "${sum%% *}" = "$digest" ] || return 1
    (cd "$1" && sha256sum -c SHA256SUMS >/dev/null) || return 1
    [ -x "$1/droidspaces" ] && [ -x "$1/busybox" ]
}

installed() {
    [ -e "$base" ] || [ -L "$base" ] || exit 44
    owned_tree || exit 46
    [ -L "$base/bin" ] || exit 44
    [ "$(readlink "$base/bin")" = "releases/$digest" ] || exit 47
    verify "$release" || exit 46
}

deploy() {
    if [ ! -e "$parent" ]; then mkdir -m 755 "$parent"; fi
    safe_dir "$parent" || exit 46
    if [ ! -e "$base" ]; then
        mkdir "$base"
        mkdir "$base/releases" "$base/Containers"
        echo antigem-v1 > "$base/.antigem-engine"
    fi
    owned_tree || exit 46
    if [ -L "$base/bin" ]; then
        old=$(readlink "$base/bin")
        case "$old" in releases/*) ;; *) exit 46 ;; esac
        key=${old#releases/}
        case "$key" in *[!0-9a-f]*) exit 46 ;; esac
        [ "${#key}" = 64 ] && safe_dir "$base/$old" || exit 46
    elif [ -e "$base/bin" ]; then
        exit 46
    fi
    if [ ! -e "$release" ]; then
        stage=$(mktemp -d "$base/releases/.stage.XXXXXX")
        for name in SHA256SUMS $files; do
            [ -f "$source_dir/$name" ] && [ ! -L "$source_dir/$name" ] || exit 46
            dd if="$source_dir/$name" of="$stage/$name" bs=65536 count=64 2>/dev/null
        done
        chmod 700 "$stage/busybox" "$stage/droidspaces"
        verify "$stage" || exit 46
        [ "$("$stage/droidspaces" --version)" = v7.6.0 ] || exit 46
        "$stage/busybox" --list | grep -qx idshift || exit 46
        "$stage/busybox" mv -T "$stage" "$release"
        stage=
    fi
    verify "$release" || exit 46
    if [ -L "$base/bin" ] && [ "$old" != "releases/$digest" ]; then
        [ "$("$release/droidspaces" mode)" = direct ] || exit 48
        "$release/droidspaces" --json show | grep -Eq '"running"[[:space:]]*:[[:space:]]*\[[[:space:]]*\]' || exit 48
    fi
    # BusyBox mv -T replaces a link to a directory rather than following it.
    link=$base/.bin.$$
    ln -s "releases/$digest" "$link"
    "$release/busybox" mv -Tf "$link" "$base/bin"
    link=
}

module_state() {
    if [ ! -e "$modules" ]; then echo unavailable
    elif ! safe_dir "$modules" || [ -L "$module" ]; then echo conflict
    elif [ ! -e "$module" ]; then echo absent
    elif ! safe_dir "$module" || [ -L "$module/module.prop" ] || [ -L "$module/service.sh" ] ||
        ! cmp -s "$release/module.prop" "$module/module.prop" ||
        ! cmp -s "$release/service.sh" "$module/service.sh"; then echo conflict
    elif [ -e "$module/disable" ] || [ -e "$module/remove" ]; then echo disabled
    else echo installed
    fi
}

case "$action" in
    deploy) deploy ;;
    status|probe|module) ;;
    *) exit 46 ;;
esac
installed
if [ "$action" = module ]; then
    [ "$(module_state)" = absent ] || exit 46
    stage=$(mktemp -d "$modules/.antigem.XXXXXX")
    cp "$release/module.prop" "$release/service.sh" "$stage/"
    chmod 644 "$stage/module.prop"
    chmod 755 "$stage/service.sh" "$stage"
    "$release/busybox" mv -T "$stage" "$module"
    stage=
fi
"$release/droidspaces" --version
"$release/droidspaces" mode
module_state
# This is a path/owner check only. Verify a real write as the guest after binding.
if [ -n "$projects" ] && [ -d "$projects" ] && [ "$(readlink -f "$projects")" = "$projects" ] &&
    [ "$(stat -c %u "$projects")" = "$owner" ]; then echo projects
else echo unavailable
fi
if [ "$action" = probe ] || [ "$action" = deploy ]; then
    # check reports kernel support. An unprivileged start also needs a live v2 hierarchy.
    report=$("$release/droidspaces" --json check)
    if grep -q ' - cgroup2 ' /proc/self/mountinfo; then
        printf '%s\n' "$report"
    else
        printf '%s\n' "$report" | sed 's/"cgroup2":1/"cgroup2":0/'
    fi
fi
