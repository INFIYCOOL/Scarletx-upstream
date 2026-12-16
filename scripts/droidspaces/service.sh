#!/system/bin/sh
# The module contains no container configuration or auto-start list.
set -eu
PATH=/system/bin:/system/xbin
export PATH
umask 077
cd /data/local/antigem/droidspaces
[ -f .antigem-engine ] && [ ! -L .antigem-engine ] || exit 1
cd bin
[ -x ./droidspaces ] && [ ! -L ./droidspaces ] || exit 1
sha256sum -c SHA256SUMS >/dev/null || exit 1
exec ./droidspaces daemon </dev/null >/dev/null 2>&1
