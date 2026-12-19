#!/usr/bin/env python3
"""Check an ARM64 Canary artifact against its actual native build and integration patch."""
import hashlib
from pathlib import Path
import struct
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]


def verify(apk, assets):
    prefix = "assets/droidspaces/"
    files = {"droidspaces", "busybox", "service.sh", "module.prop", "rootfs_jail.sh",
             "validate_rootfs.sh", "post_extract_fixes.sh", "sparsemgr.sh"}
    expected = files | {"BusyBox.LICENSE", "Droidspaces.LICENSE", "sources.txt", "SHA256SUMS"}
    with zipfile.ZipFile(apk) as jar:
        for script in ("control.sh", "ubuntu.sh"):
            assert jar.read(prefix + script) == (ROOT / "app/src/main/assets/droidspaces" / script).read_bytes()
        for name in expected:
            assert jar.read(prefix + name) == (assets / name).read_bytes(), name
        manifest = jar.read(prefix + "SHA256SUMS").decode().splitlines()
        assert len(manifest) == len(files)
        assert set(manifest) == {hashlib.sha256(jar.read(prefix + name)).hexdigest() + "  " + name for name in files}
        # guestctl is built from this checkout, separate from the pinned engine release.
        for name in ("droidspaces", "busybox", "guestctl"):
            data = jar.read(prefix + name)
            assert data[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<H", data, 18)[0] == 183
            start = struct.unpack_from("<Q", data, 32)[0]
            size, count = struct.unpack_from("<HH", data, 54)
            assert count > 0 and size >= 56
            assert all(struct.unpack_from("<I", data, start + size * i)[0] != 3 for i in range(count))
        engine = jar.read(prefix + "droidspaces")
        for value in (b"/data/local/antigem/droidspaces", b"antigem_droidspaces", b"[agds-monitor]",
                      b"ag-br0", b"172.29.0.1", b"/mnt/antigem-droidspaces"):
            assert value in engine, value
        assert b"idshift" in jar.read(prefix + "busybox")
        for name in files:
            assert b"/data/local/Droidspaces" not in jar.read(prefix + name)
        for name in ("module.prop", "service.sh"):
            assert jar.read(prefix + name) == (ROOT / "scripts/droidspaces" / name).read_bytes()
        sources = jar.read(prefix + "sources.txt").decode()
        assert hashlib.sha256((ROOT / "scripts/droidspaces/antigem.patch").read_bytes()).hexdigest() in sources
        for line in (ROOT / "scripts/droidspaces/build.sh").read_text().splitlines():
            if line.startswith(("revision=", "busybox=")):
                assert line.split("=")[1] in sources
        for path in jar.namelist():
            if path.startswith("classes") and path.endswith(".dex"):
                dex = jar.read(path)
                assert b"com.droidspaces.app" not in dex
                assert b"/data/local/Droidspaces/bin/droidspaces" not in dex
    print("PASS ARM64 engine, BusyBox, guestctl, dedicated paths, boot module, source pins and checksums")


if __name__ == "__main__":
    verify(Path(sys.argv[1]), Path(sys.argv[2]))
