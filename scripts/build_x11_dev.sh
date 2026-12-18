#!/usr/bin/env bash
# Build the ARM debug pair only. No device, root, installation or publishing steps.
set -euo pipefail

app=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)
cd "$app"
server=$(realpath ../termux-x11)
plugin=$(realpath ../antigem_plugins/android-dev/skills/android-dev/scripts)
app_sdk=$(realpath "${ANDROID_HOME:?Set ANDROID_HOME to the prepared AntiGem SDK}")
server_sdk=$(realpath "${X11_ANDROID_HOME:-$app_sdk}")
bt="$app_sdk/build-tools/36.0.0"
export AAPT2=${AAPT2:-$bt/aapt2} ZIPALIGN=${ZIPALIGN:-$bt/zipalign} APKSIGNER=${APKSIGNER:-$bt/apksigner}
export ANTIGEM_TEST_PROJECT="$app" ANTIGEM_TEST_X11_PROJECT="$server"
for tool in "$AAPT2" "$ZIPALIGN" "$APKSIGNER" java go python3; do
    command -v "$tool" >/dev/null || { echo "Missing tool $tool" >&2; exit 1; }
done
AAPT2=$(realpath "$(command -v "$AAPT2")")
options=(--no-daemon --max-workers=1 --console=plain -Pandroid.builder.sdkDownload=false
    -Dorg.gradle.java.installations.auto-download=false "-Pandroid.aapt2FromMavenOverride=$AAPT2")
if [ "${GRADLE_OFFLINE:-0}" = 1 ]; then options+=(--offline); fi
command_package=${X11_WITH_COMMAND:-1}
[[ $command_package = 0 || $command_package = 1 ]] || { echo 'Set X11_WITH_COMMAND to 0 or 1' >&2; exit 1; }
if [ "$command_package" = 1 ]; then command -v dpkg-deb >/dev/null; fi

(
    cd "$server"
    export ANDROID_HOME="$server_sdk" ANDROID_SDK_ROOT="$server_sdk"
    ./gradlew "${options[@]}" -Px11DevArm64=true :lorie-app:assembleSharedUidDebug
    if [ "$command_package" = 1 ]; then
        # The previous task creates the local debug certificate on a first build.
        ./gradlew "${options[@]}" -Px11DevCommand=true :shell-loader:buildCompanionPackage
    fi
)
apk="$server/lorie-app/build/outputs/apk/sharedUid/debug/termux-x11-universal-sharedUid-debug.apk"
test -s "$apk" || { echo "Missing ARM64 APK $apk" >&2; exit 1; }
companion=("-Px11DevApk=$apk")
verify=("$apk")
if [ "$command_package" = 1 ]; then
    shopt -s nullglob
    packages=("$server"/shell-loader/build/outputs/companion/antigem-termux-x11-dev-*-all.deb)
    [ "${#packages[@]}" = 1 ] || { echo "Expected one Dev .deb in the X11 companion output directory" >&2; exit 1; }
    companion+=("-Px11DevDeb=${packages[0]}")
    verify+=("${packages[0]}")
fi
export ANDROID_HOME="$app_sdk" ANDROID_SDK_ROOT="$app_sdk"
./gradlew "${options[@]}" "-PandroidDevScriptsDir=$plugin" "${companion[@]}" \
    :app:testDebugUnitTest \
    --tests 'ai.antigem.data.androiddev.*' \
    --tests 'ai.antigem.data.ide.*' \
    --tests 'ai.antigem.data.x11.*' \
    --tests 'ai.antigem.data.local.chroot.ChrootShareTest' \
    :app:assembleDebug
host="$app/app/build/outputs/apk/debug/antiGem-debug.apk"
python3 scripts/tests/test_x11_pair.py "$host" "${verify[@]}"
printf 'AntiGem Dev with bundled Termux:X11 Dev\n%s\n' "$host"
