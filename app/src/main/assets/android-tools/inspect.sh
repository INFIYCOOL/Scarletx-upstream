#!/bin/bash
# Called only by the explicit environment / package inspection, as the build user.
# Only development paths cross into the app. A never-exported name or a secret value is never printed.
emit() {
    local col
    for col in "$@"; do
        case "$col" in *$'\t'*|*$'\r'*|*$'\n'*|*://*) return 0 ;; esac
        [ "${#col}" -le 4096 ] || return 0
    done
    printf 'AGV'
    printf '\t%s' "$@"
    printf '\n'
}

dir_state() { if [ -d "$1" ]; then printf dir; else printf absent; fi; }
emit META arch "$(uname -m)"
emit META user "$(id -un 2>/dev/null || id -u)"
emit META cwd "$PWD"
while IFS= read -r name; do
    [[ "$name" =~ ^[a-zA-Z_][a-zA-Z_0-9]{0,127}$ ]] && emit NAME "$name"
done < <(compgen -e)
for name in HOME PREFIX JAVA_HOME ANDROID_HOME ANDROID_SDK_ROOT ANDROID_USER_HOME ANDROID_NDK_HOME \
        ANDROID_NDK_ROOT NDK_HOME GRADLE_HOME GRADLE_USER_HOME CMAKE_HOME FLUTTER_ROOT GOPATH GOROOT CARGO_HOME TMPDIR \
        XDG_RUNTIME_DIR DISPLAY; do
    if ! [[ -v "$name" ]]; then
        emit VAR "$name" unset
    elif [ -z "${!name}" ]; then
        emit VAR "$name" empty
    elif [ "$name" = DISPLAY ]; then
        if [[ "$DISPLAY" =~ ^:[0-9]{1,5}(\.[0-9]{1,5})?$ ]]; then emit VAR DISPLAY present "$DISPLAY"
        else emit VAR DISPLAY hidden; fi
    elif [[ "${!name}" = /* && "${!name}" != *://* && "${!name}" != *[$'\t\r\n']* ]]; then
        emit VAR "$name" "$(dir_state "${!name}")" "${!name}"
    else
        emit VAR "$name" hidden
    fi
done

search="${PATH:-}:"
if [[ "$search" == *://* ]]; then search=""; fi
while [ -n "$search" ]; do
    dir=${search%%:*}
    search=${search#*:}
    dir=${dir:-.}
    emit PATH "$(dir_state "$dir")" "$dir"
    [ -d "$dir" ] || continue
    for name in java javac sdkmanager adb fastboot aapt2 zipalign apksigner ndk-build clang cmake ninja gradle \
            adev flutter node go kotlinc git; do
        file="$dir/$name"
        if [ -x "$file" ] && [ -f "$file" ]; then
            emit TOOL "$name" "$file" "$(readlink -f "$file" 2>/dev/null || echo "$file")"
        fi
    done
done
if [ -z "${1:-}" ]; then emit END; exit 0; fi

# Only the managed SDK, never a project-provided sdk.dir. No sudo, sdkmanager, Gradle, profiles or apt update.
sdk=$1
jvm=${2:-/usr/lib/jvm}
gh="$HOME/.gradle"
user_gradle=${GRADLE_USER_HOME:-$gh}
export PATH=/usr/local/bin:/usr/bin:/bin
arch=$(uname -m)
emit META sdk "$sdk"
[ ! -d "$sdk" ] || emit META sdkDirectory present
[ ! -x "${sdk%/*}/tools/flutter/bin/flutter" ] || emit META flutter present
[ ! -x "${sdk%/*}/tools/node/bin/node" ] || emit META node present
if [ -x /usr/bin/adb ] && [ -x /usr/bin/fastboot ]; then emit META adb present; fi
if [ -x /usr/bin/qemu-x86_64 ] && [ -d /usr/x86_64-linux-gnu ] && [ -x "${sdk%/*}/tools/flutter/bin/flutter" ]; then
    emit META flutter-release present
fi
if [ -x /usr/bin/git ] && [ -x /usr/bin/curl ] && [ -x /usr/bin/unzip ] && [ -x /usr/bin/zip ] &&
    [ -x /usr/bin/python3 ] && [ -x /usr/bin/xz ] && [ -x /usr/bin/objdump ] && [ -x /usr/bin/file ] &&
    [ -x /usr/bin/ps ] && [ -s /etc/ssl/certs/ca-certificates.crt ]; then emit META base present; fi
if [ -x /usr/bin/cmake ]; then
    version=$(timeout 2 /usr/bin/cmake --version 2>/dev/null | sed -n '1s/^cmake version \([0-9.]*\).*/\1/p')
    [ -z "$version" ] || emit META systemCmake "$version"
fi
# Only report our tool IDs and an edit token. Never print the contents of a user's login file.
if [ -x /usr/bin/python3 ]; then
    profile=.profile
    case "${SHELL##*/}" in
        zsh) profile=.zprofile ;;
        bash|"")
            if [ -e "$HOME/.bash_profile" ]; then profile=.bash_profile
            elif [ -e "$HOME/.bash_login" ]; then profile=.bash_login; fi ;;
        sh|dash) ;;
        *) profile= ;;
    esac
    managed="$HOME/.antigem-build-env.sh"
    stamp=none
    if [ -L "$managed" ]; then stamp=conflict
    elif [ -e "$managed" ]; then
        stamp=conflict
        if [ -f "$managed" ] && [ "$(stat -c %s "$managed")" -le 1048576 ] &&
                [ "$(head -1 "$managed")" = "# AntiGem build environment v1" ]; then
            stamp=$(sha256sum < "$managed" | cut -d' ' -f1)
            read -ra saved <<< "$(sed -n '4s/^# selected //p' "$managed")"
            for id in "${saved[@]}"; do
                case "$id" in sdk|node|flutter|platform-tools|jdk\;*|cmdline-tools\;*|build-tools\;*|cmake\;*|ndk\;*) emit SAVED "$id" ;; esac
            done
        fi
    fi
    [ -z "$profile" ] || emit META profile "$profile"
    emit META profileDigest "$stamp"
fi
emit META gradle "$user_gradle"
if [[ "${3:-}" =~ ^[0-9][0-9a-z.-]*$ ]]; then
    wrapper=absent
    for gradle in "$user_gradle/wrapper/dists/gradle-$3-"{bin,all}/*/"gradle-$3/bin/gradle"; do
        if [ -f "$gradle" ]; then wrapper=present; break; fi
    done
    emit META wrapper "$wrapper"
fi
if command -v adev >/dev/null; then emit META launcher present; fi
if [ "$(printenv ORG_GRADLE_PROJECT_android.builder.sdkDownload 2>/dev/null)" = false ]; then emit META sdkDownload false; fi
case " ${GRADLE_OPTS:-} " in *" -Dorg.gradle.java.installations.auto-download=false "*) emit META javaDownload false ;; esac
free=$(df -Pk "$HOME" 2>/dev/null | awk 'END {print $4}')
[ ! -d "$sdk" ] || free=$(df -Pk "$sdk" 2>/dev/null | awk 'END {print $4}')
[[ "$free" =~ ^[0-9]+$ ]] && emit META freeKiB "$free"
if [ -r /etc/os-release ]; then
    emit META os "$(sed -n 's/^PRETTY_NAME="\(.*\)"/\1/p' /etc/os-release | head -1)"
    emit META osId "$(sed -n 's/^ID="\{0,1\}\([a-z0-9._-]*\)"\{0,1\}$/\1/p' /etc/os-release | head -1)"
    emit META osVersion "$(sed -n 's/^VERSION_ID="\{0,1\}\([0-9.]*\)"\{0,1\}$/\1/p' /etc/os-release | head -1)"
fi
# Only probe the distribution's tool. A Gradle override can point into an untrusted project.
if [ -x /usr/bin/aapt2 ]; then
    version=$(timeout 2 /usr/bin/aapt2 version 2>&1 | head -1)
    if [[ "$version" =~ ^Android\ Asset\ Packaging\ Tool\ \(aapt\)\ ([0-9][a-zA-Z0-9.-]{0,63})$ ]]; then
        emit META systemAapt2 "${BASH_REMATCH[1]}"
    fi
fi
if [ -e "$gh/init.d/antigem-arm64.gradle" ]; then
    init="$gh/init.d/antigem-arm64.gradle"
    if ! grep -q '^// AntiGem (android-setup.sh sdk)' "$init"; then emit META policy custom
    elif grep -q 'ext.ndkVersion' "$init"; then emit META policy legacy
    else emit META policy module; fi
fi
if [ -f "$user_gradle/gradle.properties" ]; then
    while IFS='=' read -r key value || [ -n "$key" ]; do
        key=${key//[[:space:]]/}
        case "$key" in
            android.builder.sdkDownload|org.gradle.java.installations.auto-download|org.gradle.vfs.watch)
                value=${value//[[:space:]]/}
                [[ "$value" = true || "$value" = false ]] && emit PROP "$key" "$value" ;;
            android.aapt2FromMavenOverride|org.gradle.java.home)
                [[ "$value" = /* ]] && emit PROP "$key" "$value" ;;
        esac
    done < "$user_gradle/gradle.properties"
fi

revision() {
    [ ! -r "$1/source.properties" ] || sed -n 's/^Pkg\.Revision[[:space:]]*=[[:space:]]*\([0-9A-Za-z. -]*\)$/\1/p' "$1/source.properties" | head -1
}
# Report native ELF host mismatch separately from Unix execute permissions. Never run a project binary.
host_state() {
    local file=$1 machine
    if [ ! -f "$file" ] || [ ! -x "$file" ]; then printf incomplete; return; fi
    if [ "$(od -An -tx1 -N4 "$file" 2>/dev/null | tr -d ' ')" != 7f454c46 ]; then printf present; return; fi
    machine=$(od -An -tu2 -j18 -N2 "$file" 2>/dev/null | tr -d ' ')
    case "$arch:$machine" in aarch64:62|arm64:62|x86_64:183) printf wrong_host ;; *) printf present ;; esac
}
package() {
    local id=$1 path=$2 binary=$3 state=$4 reported=${5:-} resolved=""
    if [ -n "$binary" ]; then
        resolved=$(readlink -f "$binary" 2>/dev/null || echo "$binary")
    fi
    emit PKG "$id" "$(revision "$path")" "$path" "$resolved" "$state" "$reported"
}
for dir in "$sdk"/platforms/android-*; do
    [ -d "$dir" ] || continue
    state=incomplete
    [ -s "$dir/android.jar" ] && [ -f "$dir/package.xml" ] && state=present
    package "platforms;${dir##*/}" "$dir" "" "$state"
done
for dir in "$sdk"/build-tools/*; do
    [ -d "$dir" ] || continue
    binary="$dir/aapt2"
    state=$(host_state "$binary")
    [ -f "$dir/package.xml" ] || state=incomplete
    for tool in zipalign apksigner; do
        if [ "$tool" = zipalign ] || [ -f "$dir/$tool" ]; then
            tool_state=$(host_state "$dir/$tool")
            emit HOST "$dir/$tool" "$tool_state"
            if [ "$state" = present ] && [ "$tool_state" != present ]; then
                state=$tool_state
                binary="$dir/$tool"
            fi
        fi
    done
    package "build-tools;${dir##*/}" "$dir" "$binary" "$state"
done
for dir in "$sdk"/ndk/*; do
    [ -d "$dir" ] || continue
    cc="$dir/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
    state=$(host_state "$cc")
    if [ "$state" = present ] && [ "$arch" != x86_64 ]; then
        if [ ! -s "$dir/.antigem-llvm" ] || ! grep -q 'aarch64)' "$dir/build/tools/ndk_bin_common.sh" 2>/dev/null ||
                [ "$(host_state "$dir/toolchains/llvm/prebuilt/linux-x86_64/python3/bin/python3")" != present ]; then
            state=adapter
        fi
    fi
    [ -f "$dir/source.properties" ] && [ -x "$dir/ndk-build" ] || state=incomplete
    package "ndk;${dir##*/}" "$dir" "$cc" "$state"
done
for dir in "$sdk"/cmake/*; do
    [ -d "$dir" ] || continue
    bin="$dir/bin/cmake"
    state=$(host_state "$bin")
    actual=""
    if [ "$state" = present ]; then
        actual=$(timeout 3 "$bin" --version 2>/dev/null | sed -n '1s/^cmake version \([0-9.]*\).*/\1/p')
        if [ -z "$actual" ]; then state=unchecked
        elif [ "$actual" != "${dir##*/}" ]; then state=mismatch
        elif [ ! -x "$dir/bin/ninja" ]; then state=incomplete; fi
    fi
    package "cmake;${dir##*/}" "$dir" "$bin" "$state" "$actual"
done
if [ -d "$sdk/platform-tools" ]; then
    package platform-tools "$sdk/platform-tools" "$sdk/platform-tools/adb" "$(host_state "$sdk/platform-tools/adb")"
fi
cmd="$sdk/cmdline-tools/latest"
if [ -d "$cmd" ]; then
    rev=$(revision "$cmd")
    if [ -f "$cmd/lib/sdkmanager-classpath.jar" ] && [ -x "$cmd/bin/sdkmanager" ]; then
        emit META commandLine ready
        [ "$rev" != 21.0 ] || package 'cmdline-tools;21.0' "$cmd" "$cmd/bin/sdkmanager" present
    else emit META commandLine incompatible; fi
    emit META cliRevision "$rev"
fi
for dir in "$jvm"/java-*-openjdk-*; do
    [ -x "$dir/bin/javac" ] || continue
    name=${dir##*/java-}
    version=${name%%-*}
    [[ "$version" =~ ^[1-9][0-9]?$ ]] || continue
    package "jdk;$version" "$dir" "$dir/bin/javac" "$(host_state "$dir/bin/javac")" "$version"
done
if command -v apt-cache >/dev/null; then
    # One local index read, no network or sudo. The NDK wrappers need all three matching host tools.
    while IFS= read -r item; do
        if [[ "$item" == llvm:* ]]; then emit META aptLlvm "${item#llvm:}"
        else emit APT "$item"; fi
    done < <(apt-cache pkgnames 2>/dev/null | awk -F- '
        /^openjdk-[1-9][0-9]?-jdk-headless$/ { print $2 }
        /^(clang|lld|llvm)-[1-9][0-9]?$/ { seen[$1,$2]=1 }
        END {
            available="none"
            for (i=1; i<=99; ++i)
                if (seen["clang",i] && seen["lld",i] && seen["llvm",i])
                    available=(available=="none" ? i : available "," i)
            print "llvm:" available
        }')
fi
emit END
