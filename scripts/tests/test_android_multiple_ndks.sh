#!/usr/bin/env bash
# Run only against an existing Android SDK prepared by the ARM64 plugin.
# Requires SDK Platform 36, Build Tools 36.0.0, NDKs r27b & r28c, CMake 3.22.1 & 3.31.6.
# Builds four libraries in one AGP invocation. No Android device or SDK package downloads.
set -euo pipefail
umask 077
cd "$(dirname "${BASH_SOURCE[0]}")/../.."
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
export ANDROID_SDK_ROOT=${ANDROID_HOME:?Point ANDROID_HOME at a prepared SDK}
unset ANDROID_NDK_HOME ANDROID_NDK_ROOT NDK_HOME NDK_HOST_PYTHON NDK_DEBUG
agp=$(awk -F'"' '/^androidGradlePlugin =/ {print $2}' gradle/libs.versions.toml)
[[ "$agp" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]
cat > "$work/settings.gradle" <<'GRADLE'
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = 'AntiGem-ndk-test'
include ':cm27', ':cm28', ':mk27', ':mk28'
GRADLE
echo "plugins { id 'com.android.library' version '$agp' apply false }" > "$work/build.gradle"
add_library() {
    local module=$1 revision=$2 clang=$3 version=$4 pkg path="$work/$1"
    for pkg in "ndk/$revision" "cmake/$version"; do
        grep -Fq "path=\"${pkg/\//;}\"" "$ANDROID_HOME/$pkg/package.xml" ||
            { echo "Missing or incorrect SDK package metadata for $pkg" >&2; exit 1; }
    done
    mkdir -p "$path"/{src/main,jni}
    echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" />' > "$path/src/main/AndroidManifest.xml"
    cat > "$path/jni/verify.c" <<C
#include <android/ndk-version.h>
#if __NDK_MAJOR__ != ${revision%%.*} || __NDK_BUILD__ != ${revision##*.} || __clang_major__ != $clang
#error Wrong NDK headers or Clang version
#endif
int toolchain_check_$module(void) { return __NDK_BUILD__; }
C
    cat > "$path/build.gradle" <<GRADLE
plugins { id 'com.android.library' }
android {
    namespace 'ai.antigem.$module'
    compileSdk 36
    buildToolsVersion '36.0.0'
    ndkVersion '$revision'
    defaultConfig {
        minSdk 24
        ndk { abiFilters 'arm64-v8a' }
    }
GRADLE
    if [[ "$module" == cm* ]]; then
        cat >> "$path/build.gradle" <<GRADLE
    externalNativeBuild { cmake { version '$version'; path file('CMakeLists.txt') } }
}
GRADLE
        cat > "$path/CMakeLists.txt" <<CMAKE
cmake_minimum_required(VERSION 3.20)
project($module LANGUAGES C)
if(NOT CMAKE_VERSION VERSION_EQUAL "$version")
    message(FATAL_ERROR "Incorrect CMake version")
endif()
add_library($module SHARED jni/verify.c)
CMAKE
    else
        cat >> "$path/build.gradle" <<'GRADLE'
    externalNativeBuild { ndkBuild { path file('jni/Android.mk') } }
}
GRADLE
        cat > "$path/jni/Android.mk" <<MK
LOCAL_PATH := \$(call my-dir)
include \$(CLEAR_VARS)
LOCAL_MODULE := $module
LOCAL_SRC_FILES := verify.c
include \$(BUILD_SHARED_LIBRARY)
MK
    fi
}
add_library cm27 27.1.12297006 18 3.22.1
add_library cm28 28.2.13676358 19 3.31.6
add_library mk27 27.1.12297006 18 3.22.1
add_library mk28 28.2.13676358 19 3.31.6
./gradlew --no-daemon --max-workers=1 --console=plain -p "$work" \
    -Pandroid.builder.sdkDownload=false -Dorg.gradle.java.installations.auto-download=false \
    :cm27:externalNativeBuildDebug :cm28:externalNativeBuildDebug \
    :mk27:externalNativeBuildDebug :mk28:externalNativeBuildDebug --continue
for module in cm27 cm28 mk27 mk28; do
    lib=$(find "$work/$module/build" -path "*/arm64-v8a/lib$module.so" -print -quit)
    test -s "$lib"
    readelf -h "$lib" | grep 'Machine:.*AArch64'
    readelf -Ws "$lib" | grep "toolchain_check_$module$"
    echo "PASS $module"
done
