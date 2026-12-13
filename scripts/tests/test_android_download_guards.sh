#!/usr/bin/env bash
# Real AGP regression test for the build flags used by RunTemplates. No install or device required.
# ANDROID_HOME must already contain Android 36 and build-tools 36.0.0. On Linux ARM64 pass a native aapt2.
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
source_sdk=${ANDROID_HOME:?Point ANDROID_HOME at a prepared SDK}
sdk="$work/sdk"
mkdir -p "$sdk"/{platforms,build-tools} "$work"/{apk/src/main,java}
cp -a "$source_sdk/platforms/android-36" "$sdk/platforms/"
cp -a "$source_sdk/build-tools/36.0.0" "$sdk/build-tools/"
for dir in licenses platform-tools; do
    if [ -d "$source_sdk/$dir" ]; then cp -a "$source_sdk/$dir" "$sdk/"; fi
done
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
options=()
if [ "$#" -gt 0 ]; then
    [ -x "$1" ] || { echo "Not executable: $1" >&2; exit 1; }
    options+=("-Pandroid.aapt2FromMavenOverride=$(realpath "$1")")
fi

cat > "$work/settings.gradle" <<'GRADLE'
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = 'AntiGem-guard-test'
include ':apk', ':java'
GRADLE
# Deliberately conflicting project defaults. Only the copied SDK is in use.
printf '%s\n' android.builder.sdkDownload=true org.gradle.java.installations.auto-download=true > "$work/gradle.properties"
echo "plugins { id 'java' }" > "$work/java/build.gradle"
echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application /></manifest>' > "$work/apk/src/main/AndroidManifest.xml"
agp=$(awk -F'"' '/^androidGradlePlugin =/ {print $2}' gradle/libs.versions.toml)
[[ "$agp" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
echo "plugins { id 'com.android.application' version '$agp' }" > "$work/apk/build.gradle"
cat >> "$work/apk/build.gradle" <<'GRADLE'
android {
    namespace 'ai.antigem.guardfixture'
    compileSdk providers.gradleProperty('testSdk').get().toInteger()
    buildToolsVersion '36.0.0'
    defaultConfig { minSdk 26; targetSdk 35; versionCode 1; versionName '1' }
}
tasks.register('guardProperties') {
    def sdkDownload = providers.gradleProperty("android.builder.sdkDownload")
    doLast { assert sdkDownload.get() == 'false' }
}
GRADLE

packages() { find "$sdk" -name package.xml -print0 | sort -z | xargs -0 sha256sum; }
build() {
    local api=$1
    shift
    ./gradlew --no-daemon --max-workers=1 --console=plain -p "$work" "${options[@]}" \
        -Pandroid.builder.sdkDownload=false -Dorg.gradle.java.installations.auto-download=false "-PtestSdk=$api" "$@"
}
packages > "$work/before"
build 36 :java:javaToolchains :apk:guardProperties :apk:processDebugResources > "$work/present" 2>&1 ||
    { tail -40 "$work/present"; exit 1; }
grep -E 'Auto-download:[[:space:]]+Disabled' "$work/present"
if build 35 :apk:processDebugResources > "$work/missing" 2>&1; then
    echo "Missing API 35 unexpectedly succeeded" >&2
    exit 1
fi
grep -F "Failed to find target with hash string 'android-35'" "$work/missing" ||
    { tail -40 "$work/missing"; exit 1; }
[ ! -e "$sdk/platforms/android-35" ]
packages > "$work/after"
diff -u "$work/before" "$work/after"
echo 'AGP used API 36, refused missing API 35 and left all registered SDK packages unchanged.'
