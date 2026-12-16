#!/usr/bin/env bash
set -euo pipefail
umask 077
variant=$1
case "$variant" in
  debug) owner=$DEBUG_ID ;;
  release) owner=$RELEASE_ID ;;
  *) exit 1 ;;
esac
: "${BUILD_ROOT:?}" "${ANDROID_HOME:?}"
export ANTIGEM_TEST_OWNER="$owner" ANTIGEM_TEST_VARIANT="$variant"
ANTIGEM_STORE_FILE=$(mktemp "$BUILD_ROOT/keystore-XXXXXXXX")
export ANTIGEM_STORE_FILE
trap 'rm -f -- "$ANTIGEM_STORE_FILE"' EXIT
if [[ $VARIANT == verify ]]; then
    rm -f -- "$ANTIGEM_STORE_FILE"
    ANTIGEM_STORE_PASSWORD=$(openssl rand -hex 20)
    export ANTIGEM_STORE_PASSWORD ANTIGEM_KEY_PASSWORD="$ANTIGEM_STORE_PASSWORD" ANTIGEM_KEY_ALIAS=test
    keytool -genkeypair -keystore "$ANTIGEM_STORE_FILE" -storepass:env ANTIGEM_STORE_PASSWORD \
      -keypass:env ANTIGEM_KEY_PASSWORD -alias test -keyalg RSA -keysize 2048 -validity 2 -dname "CN=CI Test"
else
    : "${KEYSTORE_BASE64:?Missing signing keystore for this variant}"
    : "${ANTIGEM_STORE_PASSWORD:?}" "${ANTIGEM_KEY_ALIAS:?}" "${ANTIGEM_KEY_PASSWORD:?}"
    printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$ANTIGEM_STORE_FILE"
    unset KEYSTORE_BASE64
fi
keytool -list -keystore "$ANTIGEM_STORE_FILE" -storepass:env ANTIGEM_STORE_PASSWORD \
  -alias "$ANTIGEM_KEY_ALIAS" >/dev/null

export GOMAXPROCS=2
gradle=(bash gradlew --no-daemon --no-configuration-cache --no-build-cache --max-workers=2
        -Pkotlin.compiler.execution.strategy=in-process)
x11="$BUILD_ROOT/termux-x11"
(
    cd "$x11"
    # Both variants produce the same loader filename. Rebuild its embedded certificate.
    rm -rf -- shell-loader/build
    "${gradle[@]}" -Px11DevArm64=true -Px11DevCommand=true \
        ":lorie-app:assembleSharedUid${variant^}" :shell-loader:buildCompanionPackage
)
server="$x11/lorie-app/build/outputs/apk/sharedUid/$variant/termux-x11-universal-sharedUid-$variant.apk"
debs=("$x11"/shell-loader/build/outputs/companion/antigem-termux-x11-dev-*-all.deb)
[[ -s $server && ${#debs[@]} == 1 && -s ${debs[0]} ]]
# A cold build compiles all Compose sources in this JVM. Keep the higher limit
# local to the CI app invocation so X11 and phone builds keep their own budgets.
engine=()
if [[ ${CANARY_ENGINE:-false} == true ]]; then
    [[ $VARIANT == verify && -s $BUILD_ROOT/engine/SHA256SUMS ]]
    engine=("-PdroidspacesAssetsDir=$BUILD_ROOT/engine")
fi
"${gradle[@]}" "-Dorg.gradle.jvmargs=-Xmx10240m -XX:ActiveProcessorCount=4 -XX:+UseG1GC -Dfile.encoding=UTF-8" \
    "${engine[@]}" \
    -Pchroot=true -Pnetcap=bundle -Pabi=arm64 \
    "-PforkVariant=$variant" "-PforkApplicationId=$owner" \
    "-PandroidDevScriptsDir=$BUILD_ROOT/antigem_plugins/android-dev/skills/android-dev/scripts" \
    "-PdevGermanPack=$BUILD_ROOT/antigem_languages/languages/de/de.json" \
    "-Px11DevApk=$server" "-Px11DevDeb=${debs[0]}" ":app:assemble${variant^}"
unset ANTIGEM_STORE_PASSWORD ANTIGEM_KEY_ALIAS ANTIGEM_KEY_PASSWORD
rm -f -- "$ANTIGEM_STORE_FILE"

tools="$ANDROID_HOME/build-tools/36.0.0"
export AAPT2="$tools/aapt2" APKSIGNER="$tools/apksigner" ZIPALIGN="$tools/zipalign"
apps=(app/build/outputs/apk/"$variant"/*.apk)
[[ ${#apps[@]} == 1 && -s ${apps[0]} ]]
python3 scripts/tests/test_x11_pair.py "${apps[0]}" "$server" "${debs[0]}"
if (( ${#engine[@]} )); then
    python3 scripts/tests/check_droidspaces_apk.py "${apps[0]}" "$BUILD_ROOT/engine"
fi
out="$BUILD_ROOT/dist"
suffix="$(python3 scripts/release_version.py name)-$variant-arm64"
cp "${apps[0]}" "$out/AntiGem-$suffix.apk"
cp "$server" "$out/Termux-X11-$suffix.apk"
cp "${debs[0]}" "$out/termux-x11-$suffix.deb"
