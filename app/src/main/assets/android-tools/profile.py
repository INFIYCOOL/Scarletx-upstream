"""Write only a reviewed Ubuntu user's tool choices. Never load a project file."""
import hashlib
import os
from pathlib import Path
import re
import stat
import sys
import tempfile

FILE = ".antigem-build-env.sh"
HOOK = b'\n# AntiGem build environment v1\nif [ -r "$HOME/.antigem-build-env.sh" ]; then . "$HOME/.antigem-build-env.sh"; fi\n# End AntiGem build environment\n'
HEADER = b"# AntiGem build environment v1\n"
LOGIN = (".bash_profile", ".bash_login", ".profile", ".zprofile")


def check(ok):
    if not ok:
        raise ValueError("unsafe or stale profile")


def read(path):
    if not os.path.lexists(path):
        return None
    info = path.lstat()
    check(stat.S_ISREG(info.st_mode) and info.st_uid == os.getuid() and info.st_nlink == 1)
    check(info.st_size <= 1024 * 1024)
    with os.fdopen(os.open(path, os.O_RDONLY | os.O_NOFOLLOW), "rb") as f:
        return f.read(), stat.S_IMODE(info.st_mode)


def replace(path, entry):
    if entry is None:
        path.unlink()
        return
    data, mode = entry
    fd, tmp = tempfile.mkstemp(dir=path.parent, prefix=".antigem-profile-")
    try:
        with os.fdopen(fd, "wb") as stream:
            stream.write(data)
            stream.flush()
            os.fchmod(fd, mode & 0o777)
            os.fsync(fd)
        os.replace(tmp, path)
    finally:
        if os.path.exists(tmp):
            os.unlink(tmp)


def exports(sdk, jvm, ids):
    # Rebuild absolute paths from package IDs. No paths or shell syntax from the project.
    groups, paths, lines = set(), [], []

    def add(directory, names, binary):
        check(re.fullmatch(r"/[A-Za-z0-9._/-]+", str(directory)) and ".." not in directory.parts)
        if binary:
            check((directory / binary).is_file() and os.access(directory / binary, os.X_OK))
            paths.append((directory / binary).parent)
        check(directory.is_dir())
        for name in names:
            lines.append(f'if [ -d "{directory}" ]; then export {name}="{directory}"; fi')

    for key in ids:
        group, _, version = key.partition(";")
        check(group not in groups)
        groups.add(group)
        if key == "sdk":
            add(sdk, ("ANDROID_HOME", "ANDROID_SDK_ROOT"), None)
        elif key == "cmdline-tools;21.0":
            add(sdk / "cmdline-tools/latest", (), "bin/sdkmanager")
        elif key == "platform-tools":
            add(sdk / key, (), "adb")
        elif re.fullmatch(r"jdk;[1-9][0-9]?", key):
            arch = "amd64" if os.uname().machine == "x86_64" else "arm64"
            add(jvm / ("java-" + version + "-openjdk-" + arch), ("JAVA_HOME",), "bin/javac")
        elif re.fullmatch(r"ndk;[0-9]+\.[0-9]+\.[0-9]+", key):
            add(sdk / group / version, ("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "NDK_HOME"), "ndk-build")
        elif re.fullmatch(r"cmake;[0-9]+\.[0-9]+\.[0-9]+(\.[0-9]+)?", key):
            add(sdk / group / version, ("CMAKE_HOME",), "bin/cmake")
        elif re.fullmatch(r"build-tools;[0-9]+\.[0-9]+\.[0-9]+(-rc[0-9]+)?", key):
            add(sdk / group / version, (), "aapt2")
        elif key == "flutter":
            add(sdk.parent / "tools/flutter", ("FLUTTER_ROOT",), "bin/flutter")
        elif key == "node":
            add(sdk.parent / "tools/node", (), "bin/node")
        else:
            raise ValueError("unknown tool")
    for path in reversed(paths):
        # A selected version takes precedence over an entry later in PATH.
        lines.extend([
            f'if [ -d "{path}" ]; then',
            '    _ag_rest=${PATH-}:',
            f'    PATH="{path}"',
            '    while [ -n "$_ag_rest" ]; do',
            '        _ag_part=${_ag_rest%%:*}',
            '        _ag_rest=${_ag_rest#*:}',
            f'        [ "$_ag_part" = "{path}" ] || PATH="$PATH:$_ag_part"',
            '    done',
            '    unset _ag_part _ag_rest',
            '    export PATH',
            'fi',
        ])
    return ("\n".join(lines) + "\n").encode()


def digest(data):
    return hashlib.sha256(data).hexdigest()


def update(home, sdk, jvm, login, expected, ids):
    check(login in LOGIN and len(ids) <= 9)
    target = home / FILE
    profile = home / login
    previous = read(target)
    current = read(profile)
    prior = current[0] if current else b""
    check((digest(previous[0]) if previous else "none") == expected)
    if previous:
        data = previous[0]
        check(data.startswith(HEADER))
        checksum, body = data[len(HEADER):].split(b"\n", 1)
        check(checksum == b"# sha256 " + digest(body).encode())
        check(body.startswith(("# login " + login + " ").encode()))
        created = body.splitlines()[0].endswith(b" created")
        check(prior.count(HOOK) == 1 and prior.count(HEADER) == 1)
    else:
        check(HEADER not in prior and FILE.encode() not in prior)
        created = current is None
    if ids:
        origin = "created" if created else "existing"
        body = (f"# login {login} {origin}\n# selected {' '.join(ids)}\n").encode() + exports(sdk, jvm, ids)
        new_target = (HEADER + b"# sha256 " + digest(body).encode() + b"\n" + body, 0o600)
        new_profile = current if previous else (prior + HOOK, current[1] if current else 0o600)
    else:
        if not previous:
            return
        remainder = prior.replace(HOOK, b"", 1)
        new_target = None
        new_profile = None if created and not remainder else (remainder, current[1])
    check(read(target) == previous and read(profile) == current)
    replace(target, new_target)
    try:
        check(read(profile) == current)
        if new_profile != current:
            replace(profile, new_profile)
    except Exception:
        replace(target, previous)
        raise


if __name__ == "__main__":
    try:
        sdk, home, login, expected, *ids = sys.argv[1:]
        check(home == os.environ.get("HOME") and Path(home).is_absolute())
        check((sdk == "/opt/antigem/android-sdk" and os.getuid() != 0) or
              (sdk == "/root/android-sdk" and home == "/root"))
        update(Path(home), Path(sdk), Path("/usr/lib/jvm"), login, expected, ids)
        print("AG_PROFILE_OK")
    except (OSError, ValueError):
        print("AG_PROFILE_CONFLICT")
        sys.exit(1)
