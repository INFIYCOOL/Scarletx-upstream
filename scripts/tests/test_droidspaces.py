#!/usr/bin/env python3
"""Exercise the Android controller in a disposable tree without su or host mounts."""
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
CONTROL = ROOT / "app/src/main/assets/droidspaces/control.sh"
SOURCE = ROOT / "scripts/droidspaces"
HASHES = "SHA256SUMS"


class EngineControllerTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name).resolve()
        self.parent = self.root / "antigem"
        self.base = self.parent / "droidspaces"
        self.modules = self.root / "modules"
        self.module = self.modules / "antigem_droidspaces"
        self.projects = self.root / "old/home/ubuntu/projects"
        self.projects.mkdir(parents=True)
        self.modules.mkdir(mode=0o700)
        self.assets = self.root / "assets"
        self.assets.mkdir()
        for name in ("module.prop", "service.sh"):
            shutil.copyfile(SOURCE / name, self.assets / name)
        for name in ("rootfs_jail.sh", "post_extract_fixes.sh", "validate_rootfs.sh", "sparsemgr.sh"):
            (self.assets / name).write_text("#!/bin/sh\nexit 1\n")
        (self.assets / "busybox").write_text("""#!/bin/sh
case "$1" in
    --list) echo idshift ;;
    mv) shift; exec mv "$@" ;;
    *) exit 30 ;;
esac
""")
        (self.assets / "droidspaces").write_text("""#!/bin/sh
case "$*" in
    --version) echo v7.6.0 ;;
    mode) echo "${TEST_MODE:-direct}" ;;
    '--json show') echo "${TEST_SHOW}" ;;
    '--json check') echo '{"requirements_met":0,"version":"7.6.0"}' ;;
    *) exit 31 ;;
esac
""")
        self.digest = self.sign()
        self.controller = CONTROL.read_text().replace("/data/local/antigem", str(self.parent))
        self.controller = self.controller.replace("/data/adb/modules", str(self.modules))
        self.controller = self.controller.replace("/system/bin:/system/xbin", "/usr/bin:/bin")
        self.controller = self.controller.replace("0:7", f"{os.getuid()}:7")
        self.assertNotIn("/data/", self.controller)

    def sign(self):
        text = "".join(f"{hashlib.sha256(f.read_bytes()).hexdigest()}  {f.name}\n"
                       for f in sorted(self.assets.iterdir()) if f.name != HASHES)
        (self.assets / HASHES).write_text(text)
        return hashlib.sha256(text.encode()).hexdigest()

    def control(self, action, code=0, **env):
        args = ["/bin/sh", "-c", self.controller, "control", action, self.digest,
                str(self.assets), str(self.projects), str(os.getuid())]
        result = subprocess.run(args, text=True, capture_output=True, timeout=10,
                                env={"TEST_SHOW": '{"total":1,"running":[]}', **env})
        self.assertEqual(code, result.returncode, result.stderr + result.stdout)
        return result.stdout.splitlines()

    def test_explicit_deployment_and_separate_module(self):
        self.control("status", 44)
        self.assertFalse(self.parent.exists())
        self.control("module", 44)
        self.assertEqual(self.control("deploy")[:4], ["v7.6.0", "direct", "absent", "projects"])
        self.assertFalse(self.module.exists())
        self.assertEqual(len(self.control("status")), 4)
        self.assertIn('"requirements_met":0', self.control("probe")[-1])
        self.assertEqual(self.control("module")[2], "installed")
        self.assertEqual(set(p.name for p in self.module.iterdir()), {"module.prop", "service.sh"})
        self.assertEqual((self.module / "service.sh").read_bytes(), (SOURCE / "service.sh").read_bytes())
        self.assertTrue(os.access(self.module / "service.sh", os.X_OK))
        self.assertEqual((self.module / "module.prop").read_text().splitlines()[0], "id=antigem_droidspaces")
        (self.module / "disable").touch()
        self.assertEqual(self.control("status")[2], "disabled")
        self.control("module", 46)
        self.assertTrue((self.module / "disable").exists())

    def test_foreign_module_is_untouched(self):
        self.module.mkdir()
        original = self.module / "module.prop"
        original.write_text("someone else's module")
        self.assertEqual(self.control("deploy")[2], "conflict")
        self.control("module", 46)
        self.assertEqual(original.read_text(), "someone else's module")

    def test_wrong_owner_and_linked_project_folders_are_not_accepted(self):
        self.control("deploy")
        self.projects.rmdir()
        self.projects.symlink_to(self.root)
        self.assertEqual(self.control("status")[3], "unavailable")
        self.projects.unlink()
        self.projects.mkdir()
        self.controller = self.controller.replace("owner=$5", "owner=99999999")
        self.assertEqual(self.control("status")[3], "unavailable")

    def test_reject_foreign_engine_or_symlink(self):
        self.parent.mkdir(mode=0o700)
        self.base.symlink_to(self.projects)
        self.control("deploy", 46)
        self.assertEqual(list(self.projects.iterdir()), [])
        self.base.unlink()
        self.base.mkdir(mode=0o700)
        self.control("deploy", 46)
        self.assertEqual(list(self.base.iterdir()), [])

    def test_bad_copy_and_changed_manifest_never_become_executable(self):
        (self.assets / "droidspaces").write_text("#!/bin/sh\nexit 99\n")
        self.control("deploy", 46)
        self.assertEqual(list((self.base / "releases").iterdir()), [])
        self.sign()
        self.control("deploy", 46)
        self.assertFalse((self.base / "bin").is_symlink())

    def test_recheck_on_status_and_before_boot_install(self):
        self.control("deploy")
        (self.base / "bin/service.sh").write_text("changed")
        self.control("status", 46)
        self.control("module", 46)
        self.assertFalse(self.module.exists())

    def test_update_changes_one_link_and_preserves_installed_containers(self):
        self.control("deploy")
        old = (self.base / "bin").resolve()
        config = self.base / "Containers/user-config"
        config.write_text("saved")
        (self.assets / "validate_rootfs.sh").write_text("# updated\n")
        self.digest = self.sign()
        self.control("status", 47)
        self.control("deploy", 48, TEST_MODE="daemon")
        self.control("deploy", 48, TEST_SHOW='{"total":1,"running":[{"pid":88}]}')
        self.assertEqual((self.base / "bin").resolve(), old)
        self.control("deploy")
        self.assertEqual((self.base / "bin").resolve().name, self.digest)
        self.assertEqual(config.read_text(), "saved")
        self.assertTrue(old.exists())

    def test_module_only_launches_the_engine(self):
        text = (SOURCE / "service.sh").read_text()
        self.assertIn("exec ./droidspaces daemon", text)
        self.assertNotIn(" start ", text)
        self.assertNotIn("/data/local/Droidspaces", text)
        self.assertNotIn("setenforce", text)


if __name__ == "__main__":
    unittest.main()
