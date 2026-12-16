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
name=ubuntu-2404
dest=$base/Containers/$name
[ ! -e "$dest" ] && [ ! -L "$dest" ] || exit 46
[ -d "$base/Containers" ] && [ ! -L "$base/Containers" ] || exit 46
[ -d "$projects" ] && [ "$("$bb" readlink -f "$projects")" = "$projects" ] &&
    [ "$("$bb" stat -c %u "$projects")" = "$owner" ] || exit 49
case "$mode" in
    isolated)
        isolated=1
        account=1000
        [ "$bind" = "$projects:/home/ubuntu/projects:rw:owner=1000" ] || exit 49 ;;
    privileged)
        isolated=0
        account=$owner
        [ "$owner" -ge 10000 ] && [ "$owner" -le 65533 ] || exit 49
        [ "$bind" = "$projects:/home/ubuntu/projects:rw" ] || exit 49 ;;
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
"$bb" dd if="$archive" of="$stage/ubuntu.tar.xz" bs=65536 count=1084 2>/dev/null
sum=$("$bb" sha256sum "$stage/ubuntu.tar.xz")
[ "${sum%% *}" = "$expected" ] || exit 50
export BUSYBOX_PATH="$bb"
sh "$bin/validate_rootfs.sh" "$stage/ubuntu.tar.xz" || exit 50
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
jail tar -xJpf - --numeric-owner --exclude=container.config --exclude=./container.config \
    --exclude=container.env --exclude=./container.env < "$stage/ubuntu.tar.xz" || exit 52
"$bb" rm "$stage/ubuntu.tar.xz"
jail ash -c "$("$bb" cat "$bin/post_extract_fixes.sh")" fixes / "$("$bb" cat /proc/sys/kernel/random/uuid)" \
    >/dev/null || exit 52
jail ash -c '
    set -eu
    b=$BUSYBOX_PATH
    account=$1
    "$b" grep -qx "ID=ubuntu" /usr/lib/os-release
    "$b" grep -qx "VERSION_ID=\"24.04\"" /usr/lib/os-release
    # There are no PATH tools in the jail. This BusyBox build has no ash test or echo builtins.
    "$b" test -x /usr/lib/systemd/systemd && "$b" test -x /usr/bin/su && "$b" test -x /usr/bin/bash || exit 1
    # The pinned minimal image has no regular account. Never take over an existing UID.
    if "$b" grep -Eq "^(ubuntu:|[^:]+:[^:]*:$account:)" /etc/passwd /etc/group; then exit 1; fi
    "$b" sed -i "s/^root:[^:]*:/root:!:/" /etc/shadow
    "$b" echo "ubuntu:x:$account:$account:Ubuntu:/home/ubuntu:/bin/bash" >> /etc/passwd
    "$b" echo "ubuntu:!:::::::" >> /etc/shadow
    "$b" echo "ubuntu:x:$account:" >> /etc/group
    "$b" echo "ubuntu:!::" >> /etc/gshadow
    "$b" sed -i "/^aid_inet:/s/$/,ubuntu/;s/:,ubuntu$/:ubuntu/" /etc/group
    "$b" mkdir -m 750 /home/ubuntu
    "$b" mkdir -m 755 /home/ubuntu/projects
    "$b" cp -a /etc/skel/. /home/ubuntu/
    "$b" chown -R "$account:$account" /home/ubuntu
    # The published image ships shared host keys and socket activation.
    "$b" rm -f /etc/ssh/ssh_host_* /etc/systemd/system/sockets.target.wants/ssh.socket
    for unit in ssh.service ssh.socket sshd.service; do
        "$b" ln -sf /dev/null "/etc/systemd/system/$unit"
    done
' setup "$account" || exit 52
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
hostname=antigem-ubuntu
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
if [ "$size" = 0 ] && [ "$isolated" = 1 ]; then
    # Only the mapped root's GID gets search permission. Neither listings nor writes are shared.
    "$bb" chown 0:1024000000 "$base" "$base/Containers" "$stage" || exit 53
    "$bb" chmod 710 "$base" "$base/Containers" "$stage" || exit 53
fi
[ ! -e "$dest" ] && [ ! -L "$dest" ] || exit 46
"$bb" mv -T "$stage" "$dest"
stage=
