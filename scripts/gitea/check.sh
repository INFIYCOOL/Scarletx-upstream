#!/usr/bin/env bash
set -euo pipefail

case "$VARIANT" in check|verify|debug|release|both) ;; *) echo "Invalid build selection" >&2; exit 1 ;; esac
[[ $(uname -sm) == 'Linux x86_64' ]] || { echo "Use a Linux x86_64 runner for the Android NDK"; exit 1; }
export LC_ALL=C
for id in "$DEBUG_ID" "$RELEASE_ID"; do
  [[ $id =~ ^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$ && ${#id} == 10 && $id != com.termux && $id != ai.antigem ]] ||
    { echo "Use a separate ten-byte lowercase Android package for the fork"; exit 1; }
done
[[ $RELEASE_ID != "$DEBUG_ID" && $RELEASE_ID != ai.antidev ]] ||
  { echo "Choose distinct package IDs and reserve ai.antidev for Debug"; exit 1; }
for script in scripts/gitea/*.sh; do bash -n "$script"; done
python3 scripts/changelog_dev.py --check
python3 scripts/tests/test_changelog_history.py
python3 scripts/tests/test_gitea.py
if [[ ${CANARY_ENGINE:-false} == true ]]; then
    bash -n scripts/droidspaces/build.sh
    sh -n app/src/main/assets/droidspaces/control.sh
    sh -n app/src/main/assets/droidspaces/ubuntu.sh
    sh -n scripts/droidspaces/service.sh
    python3 scripts/tests/test_droidspaces.py
    python3 scripts/tests/test_ubuntu_guest.py
fi
echo "Checked $VARIANT on $(git rev-parse --short HEAD) for $DEBUG_ID and $RELEASE_ID"
df -h .
