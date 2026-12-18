#!/usr/bin/env python3
"""Check the signed AntiGem Dev / Termux:X11 Dev pair on the host. Never install anything."""
import argparse
import base64
import io
import os
import re
import subprocess
import tarfile
import zipfile
from pathlib import Path

OWNER = os.environ.get("ANTIGEM_TEST_OWNER", "ai.antidev")
SERVER = OWNER + ".x11"
PERMISSION = OWNER + ".permission.RUN_COMMAND"
DEV_ASSETS = "assets/x11-dev/"
COMMAND = "antigem-termux-x11-dev"


def require(condition, message):
    if not condition:
        raise SystemExit("FAIL " + message)


def output(*args):
    return subprocess.check_output(args, text=True)


def xml(apk, path):
    return output(os.getenv("AAPT2", "aapt2"), "dump", "xmltree", apk, "--file", path)


def attrs(tree, name):
    return re.findall(r"A: (?:\S+:)?" + name + r'(?:\(0x\w+\))?="?([^"\s]+)', tree)


def shortcut_paths(manifest, resources):
    # Release builds can shorten res/xml/lorie_shortcuts.xml to e.g. res/Xn.xml.
    # Follow Android's manifest reference, including every resource configuration.
    refs = {ref for node in re.split(r"(?m)^\s*E: ", manifest)
            if node.startswith("meta-data ") and "android.app.shortcuts" in attrs(node, "name")
            for ref in attrs(node, "resource")}
    require(len(refs) == 1, "Expected one X11 shortcut resource reference")
    ref = refs.pop()
    require(re.fullmatch(r"@0x[0-9a-fA-F]+", ref), "Invalid X11 shortcut resource reference")
    paths = set()
    for entry in re.split(r"(?m)^\s*resource ", resources):
        if entry.startswith(ref[1:] + " "):
            paths.update(re.findall(r"\(file\) (res/\S+)", entry))
    require(paths, "Missing X11 shortcut XML in the resource table")
    return sorted(paths)


def verify(apk, package):
    manifest = xml(apk, "AndroidManifest.xml")
    if os.getenv("ANTIGEM_TEST_VARIANT") == "release":
        require(all(v in ("false", "0") for v in attrs(manifest, "debuggable")), f"{apk.name} must not be debuggable")
    require(attrs(manifest, "package") == [package], f"{apk.name} package should be {package}")
    require(attrs(manifest, "sharedUserId") == [OWNER], f"{apk.name} sharedUserId must be {OWNER}")
    require(all(v in ("false", "0") for v in attrs(manifest, "testOnly")), f"{apk.name} is testOnly")
    require(PERMISSION in attrs(manifest, "name"), f"{apk.name} missing {PERMISSION}")
    require("ai.antigem.permission.RUN_COMMAND" not in manifest, "Unexpected release permission")
    if package == SERVER:
        require(set(attrs(manifest, "process")) == {OWNER}, "X11 must use the host process")
        require(PERMISSION in attrs(manifest, "permission"), "Missing X11 receiver permission")
        resources = output(os.getenv("AAPT2", "aapt2"), "dump", "resources", apk)
        for path in shortcut_paths(manifest, resources):
            shortcuts = xml(apk, path)
            require(set(attrs(shortcuts, "targetPackage")) == {SERVER}, "Shortcut targets the wrong app")
    else:
        require(OWNER + ".fileprovider" in attrs(manifest, "authorities"), "Missing Dev FileProvider")
    certs = output(os.getenv("APKSIGNER", "apksigner"), "verify", "--verbose", "--print-certs", apk)
    digests = re.findall(r"^Signer #\d+ certificate SHA-256 digest: ([0-9a-f]{64})$", certs, re.M)
    require(len(digests) == 1, f"{apk.name} must have one signer")
    subprocess.run([os.getenv("ZIPALIGN", "zipalign"), "-c", "-P", "16", "4", apk], check=True)
    with zipfile.ZipFile(apk) as archive:
        require(archive.testzip() is None, f"{apk.name} failed CRC verification")
        names = archive.namelist()
        require(len(names) == len(set(names)), f"{apk.name} duplicate files")
        require(not any(n.lower().endswith((".jks", ".keystore")) for n in names), "Keystore in APK")
        if package == SERVER:
            require("lib/arm64-v8a/libXlorie.so" in names, "No ARM64 native X server")
    print("PASS", package, "shared UID, permissions, signature and alignment")
    return bytes.fromhex(digests[0])


def verify_command(deb, signer):
    require(output("dpkg-deb", "-f", deb, "Package").strip() == COMMAND, "Wrong command package")
    prefix = f"data/data/{OWNER}/files/usr/"
    files = {}
    data = subprocess.check_output(["dpkg-deb", "--fsys-tarfile", deb])
    with tarfile.open(fileobj=io.BytesIO(data)) as archive:
        for member in archive:
            if member.isdir():
                continue
            path = member.name.removeprefix("./")
            require(member.isfile() and path.startswith(prefix), "Unexpected command path")
            name = path[len(prefix):]
            require(name not in files, "Duplicate command file")
            files[name] = archive.extractfile(member).read()
    loader = "libexec/termux-x11/loader.apk"
    commands = {"bin/termux-x11", "bin/termux-x11-preference"}
    require(set(files) == commands | {loader}, "Unexpected command contents")
    for name in commands:
        script = files[name]
        require(SERVER.encode() in script and prefix.encode() in script, f"Wrong target in {name}")
        subprocess.run(["bash", "-n"], input=script, check=True)
    with zipfile.ZipFile(io.BytesIO(files[loader])) as archive:
        dex = archive.read("classes.dex")
        require(SERVER.encode() in dex and base64.b64encode(signer) in dex, "Loader target or signer mismatch")
    print("PASS", COMMAND, "prefix, scripts and certificate")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("app", type=Path)
    parser.add_argument("server", type=Path)
    parser.add_argument("deb", type=Path, nargs="?")
    args = parser.parse_args()
    signer = verify(args.app, OWNER)
    require(signer == verify(args.server, SERVER), "Different APK signing identities")
    assets = {"termux-x11-dev.apk": args.server}
    if args.deb:
        verify_command(args.deb, signer)
        assets[COMMAND + ".deb"] = args.deb
    with zipfile.ZipFile(args.app) as app:
        bundled = {n.removeprefix(DEV_ASSETS) for n in app.namelist() if n.startswith(DEV_ASSETS)}
        require(bundled == set(assets), "Supply the APK and the optional .deb used by this build")
        for name, file in assets.items():
            require(app.read(DEV_ASSETS + name) == file.read_bytes(), "Embedded file differs from " + name)
    print("PASS identical signing certificate and embedded X11 files")


if __name__ == "__main__":
    main()
