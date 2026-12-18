#!/system/bin/sh
# Invoked with the bundled BusyBox in a private mount namespace. No host paths from the archive.
set -eu
umask 077
bin=$1
archive=$2
expected=$3
projects=$4
owner=$5
size=$6
bind=$7
mode=$8
bb=$bin/busybox
base=/data/local/antigem/droidspaces
name=$9
system=${10}
bytes=${11}
format=${12}
case "$name" in [a-z]*) ;; *) exit 46 ;; esac
case "$name" in *[!a-z0-9-]*|*-) exit 46 ;; esac
[ "${#name}" -le 32 ] || exit 46
case "$system" in ubuntu-22.04|ubuntu-24.04|ubuntu-26.04|debian-12|debian-13) ;; *) exit 46 ;; esac
login=${system%-*}
case "$bytes" in ''|*[!0-9]*|0*) exit 50 ;; esac
[ "${#bytes}" -le 10 ] || exit 50
# Android mksh uses signed 32-bit arithmetic even on ARM64. Do both the 2 GiB
# comparison and the rounding in the bundled awk to avoid wrapping around.
blocks=$("$bb" awk -v n="$bytes" 'BEGIN {
    if (n > 2147483648) exit 1
    print int((n + 65535) / 65536)
}') || exit 50
case "$format" in xz) extract=-xJpf ;; gz) extract=-xzpf ;; *) exit 50 ;; esac
dest=$base/Containers/$name
[ ! -e "$dest" ] && [ ! -L "$dest" ] || exit 46
[ -d "$base/Containers" ] && [ ! -L "$base/Containers" ] || exit 46
[ -d "$projects" ] && [ "$("$bb" readlink -f "$projects")" = "$projects" ] &&
    [ "$("$bb" stat -c %u "$projects")" = "$owner" ] || exit 49
case "$mode" in
    isolated)
        isolated=1
        account=1000
        [ "$bind" = "$projects:/home/$login/projects:rw:owner=1000" ] || exit 49 ;;
    privileged)
        isolated=0
        account=$owner
        [ "$owner" -ge 10000 ] && [ "$owner" -le 65533 ] || exit 49
        [ "$bind" = "$projects:/home/$login/projects:rw" ] || exit 49 ;;
    *) exit 46 ;;
esac
case "$size" in 0|16|32|64|128) ;; *) exit 46 ;; esac
if [ "$size" = 0 ] && [ "$isolated" = 1 ]; then
    # A mapped root must be able to walk to a directory rootfs. Do not change the chroot parent.
    case "$("$bb" stat -c %a "$base/..")" in 711|751|755) ;; *) exit 51 ;; esac
fi
# Stage on the same filesystem so publication is a single directory rename.
stage=$("$bb" mktemp -d "$base/.ubuntu.XXXXXX")
tree=$stage/rootfs
mounted=0
cleanup() {
    if [ "$mounted" = 1 ]; then "$bb" umount "$tree" || return 1; fi
    if [ -n "$stage" ]; then "$bb" rm -rf "$stage"; fi
}
trap cleanup EXIT
trap 'exit 1' INT TERM HUP
[ -f "$archive" ] && [ ! -L "$archive" ] || exit 50
copy=$stage/rootfs.tar.$format
[ "$("$bb" stat -c %s "$archive")" = "$bytes" ] || exit 50
"$bb" dd if="$archive" of="$copy" bs=65536 count="$blocks" 2>/dev/null
[ "$("$bb" stat -c %s "$copy")" = "$bytes" ] || exit 50
sum=$("$bb" sha256sum "$copy")
[ "${sum%% *}" = "$expected" ] || exit 50
export BUSYBOX_PATH="$bb"
sh "$bin/validate_rootfs.sh" "$copy" || exit 50
"$bb" mkdir -m 755 "$tree"
root=$dest/rootfs
if [ "$size" != 0 ]; then
    image=$stage/rootfs.img
    root=$dest/rootfs.img
    "$bb" truncate -s "${size}G" "$image" || exit 51
    # BusyBox also offers mke2fs, but builds ext2 only. Always use Android's formatter.
    if [ -x /system/bin/mke2fs ]; then
        /system/bin/mke2fs -t ext4 -F -m 0 -L rootfs "$image" >/dev/null || exit 51
    elif [ -x /system/bin/mkfs.ext4 ]; then
        /system/bin/mkfs.ext4 -F -m 0 -L rootfs "$image" >/dev/null || exit 51
    else
        exit 51
    fi
    "$bb" mount -t ext4 -o loop,rw,nosuid,nodev,noatime "$image" "$tree" || exit 51
    mounted=1
fi

jail() {
    sh "$bin/rootfs_jail.sh" "$tree" "$@"
}
# The upstream jail runs only the bundled BusyBox. No guest program runs during install.
jail tar "$extract" - --numeric-owner --exclude=container.config --exclude=./container.config \
    --exclude=container.env --exclude=./container.env < "$copy" || exit 52
"$bb" rm "$copy"
jail ash -c "$("$bb" cat "$bin/post_extract_fixes.sh")" fixes / "$("$bb" cat /proc/sys/kernel/random/uuid)" \
    >/dev/null || exit 52
jail ash -c '
    set -eu
    b=$BUSYBOX_PATH
    account=$1
    login=$2
    home=/home/$login
    "$b" grep -Fxq "ID=$login" /usr/lib/os-release
    "$b" grep -Fxq "VERSION_ID=\"$3\"" /usr/lib/os-release
    # There are no PATH tools in the jail. This BusyBox build has no ash test or echo builtins.
    "$b" test -x /usr/lib/systemd/systemd && "$b" test -x /usr/bin/su && "$b" test -x /usr/bin/bash || exit 1
    for tool in /usr/bin/apt-get /usr/bin/script /usr/bin/passwd /usr/bin/sudo /usr/sbin/visudo /usr/sbin/usermod; do
        "$b" test -x "$tool"
    done
    "$b" grep -q "^sudo:" /etc/group
    # LXC Ubuntu has a pre-created UID 1000 with a passwordless Incus rule. Only
    # replace the known empty image account, never an arbitrary account or UID.
    if "$b" grep -q "^$login:" /etc/passwd; then
        "$b" test "$login" = ubuntu
        "$b" grep -Fxq "ubuntu:x:1000:1000::/home/ubuntu:/bin/bash" /etc/passwd
        "$b" grep -Fxq "ubuntu:x:1000:" /etc/group
        "$b" rm -f /etc/sudoers.d/90-incus
        "$b" sed -i "/^ubuntu:/d" /etc/passwd /etc/shadow /etc/group /etc/gshadow
        "$b" sed -i "s/:ubuntu,/:/;s/:ubuntu$/:/;s/,ubuntu,/,/g;s/,ubuntu$//" /etc/group /etc/gshadow
        "$b" rm -rf /home/ubuntu
    fi
    for rule in /etc/sudoers /etc/sudoers.d/*; do
        if "$b" test -f "$rule" && "$b" grep -Eq "^[[:space:]]*[^#[:space:]].*NOPASSWD" "$rule"; then exit 1; fi
    done
    if "$b" grep -Eq "^($login:|[^:]+:[^:]*:$account:)" /etc/passwd /etc/group; then exit 1; fi
    if "$b" grep -q "^$login:" /etc/shadow /etc/gshadow; then exit 1; fi
    "$b" sed -i "s/^root:[^:]*:/root:!:/" /etc/shadow
    "$b" echo "$login:x:$account:$account:AntiGem:$home:/bin/bash" >> /etc/passwd
    "$b" echo "$login:!:::::::" >> /etc/shadow
    "$b" echo "$login:x:$account:" >> /etc/group
    "$b" echo "$login:!::" >> /etc/gshadow
    "$b" sed -i "/^aid_inet:/s/$/,$login/;s/:,$login$/:$login/" /etc/group
    "$b" mkdir -m 750 "$home"
    "$b" mkdir -m 755 "$home/projects"
    "$b" cp -a /etc/skel/. "$home/"
    "$b" chown -R "$account:$account" "$home"
    # The published image ships shared host keys and socket activation.
    "$b" rm -f /etc/ssh/ssh_host_* /etc/systemd/system/sockets.target.wants/ssh.socket
    for unit in ssh.service ssh.socket sshd.service; do
        "$b" ln -sf /dev/null "/etc/systemd/system/$unit"
    done
' setup "$account" "$login" "${system#*-}" || exit 52
# Only shift the newly extracted guest. The host workspace has not been mounted.
if [ "$isolated" = 1 ]; then
    "$bb" idshift 1024000000 "$tree" >/dev/null || exit 53
fi
if [ "$mounted" = 1 ]; then
    "$bb" umount "$tree" || exit 51
    mounted=0
fi
# The Android FUSE directory may still deny reads to mapped users. Never remount it writable.
if [ -d /storage/emulated/0 ]; then bind="$bind,/storage/emulated/0:/sdcard:ro"; fi
cat > "$stage/container.config" <<EOF
name=$name
hostname=$name
rootfs_path=$root
net_mode=nat
unprivileged=$isolated
enable_hw_access=0
enable_android_storage=0
selinux_permissive=0
run_at_boot=0
bind_mounts=$bind
EOF
printf '%s\n' "$projects" "$owner" "$isolated" > "$stage/.antigem-projects"
printf '%s\n' "$system" > "$stage/.antigem-system"
if [ "$size" = 0 ] && [ "$isolated" = 1 ]; then
    # Only the mapped root's GID gets search permission. Neither listings nor writes are shared.
    "$bb" chown 0:1024000000 "$base" "$base/Containers" "$stage" || exit 53
    "$bb" chmod 710 "$base" "$base/Containers" "$stage" || exit 53
fi
[ ! -e "$dest" ] && [ ! -L "$dest" ] || exit 46
"$bb" mv -T "$stage" "$dest"
stage=
