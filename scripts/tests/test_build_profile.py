#!/usr/bin/env python3
"""Offline tests in a private home. No live login files are touched."""
from pathlib import Path
import os
import runpy
import subprocess
import tempfile
import unittest
from unittest.mock import patch

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets/android-tools"
profile = runpy.run_path(str(ASSETS / "profile.py"))


class ProfileTest(unittest.TestCase):
    def setUp(self):
        work = tempfile.TemporaryDirectory()
        self.addCleanup(work.cleanup)
        self.root = Path(work.name)
        self.home = self.root / "home with spaces"
        self.home.mkdir()
        self.sdk = self.root / "sdk"
        self.jvm = self.root / "jvm"
        self.login = self.home / ".profile"
        self.env = self.home / profile["FILE"]
        self.jdk = self.jvm / ("java-21-openjdk-" + ("amd64" if os.uname().machine == "x86_64" else "arm64"))
        for binary in ("ndk/28.1.2/ndk-build", "ndk/27.1.2/ndk-build", "cmake/3.31.6/bin/cmake",
                       "platform-tools/adb", "cmdline-tools/latest/bin/sdkmanager", "build-tools/36.0.0/aapt2"):
            file = self.sdk / binary
            file.parent.mkdir(parents=True, exist_ok=True)
            file.symlink_to("/bin/true")
        (self.jdk / "bin").mkdir(parents=True)
        (self.jdk / "bin/javac").symlink_to("/bin/true")

    def change(self, *ids, stamp=None):
        stamp = stamp or (profile["digest"](self.env.read_bytes()) if self.env.exists() else "none")
        profile["update"](self.home, self.sdk, self.jvm, ".profile", stamp, ids)

    def test_select_switch_and_remove(self):
        original = b"# do not touch\nexport PERSONAL=unchanged"
        self.login.write_bytes(original)
        self.login.chmod(0o640)
        ids = ["sdk", "jdk;21", "ndk;28.1.2", "cmake;3.31.6", "cmdline-tools;21.0", "platform-tools", "build-tools;36.0.0"]
        self.change(*ids)
        self.change(*ids)
        self.assertEqual(self.login.read_bytes().count(profile["HOOK"]), 1)
        self.assertEqual(self.login.stat().st_mode & 0o777, 0o640)
        self.assertEqual(self.env.stat().st_mode & 0o777, 0o600)
        path = f"/bin:{self.jdk}/bin:/usr/bin"
        for shell in ["bash", "dash"]:
            values = subprocess.check_output(
                [shell, "-c", '. "$HOME/.profile"; . "$HOME/.profile"; printenv PERSONAL ANDROID_HOME JAVA_HOME ANDROID_NDK_ROOT NDK_HOME CMAKE_HOME PATH'],
                env={"HOME": str(self.home), "PATH": path}, text=True).splitlines()
            self.assertEqual(values[:6], ["unchanged", str(self.sdk), str(self.jdk),
                                        f"{self.sdk}/ndk/28.1.2", f"{self.sdk}/ndk/28.1.2", f"{self.sdk}/cmake/3.31.6"])
            entries = values[6].split(":")
            self.assertEqual(len(entries), len(set(entries)))
            self.assertEqual(entries[0], f"{self.jdk}/bin")
            self.assertIn(f"{self.sdk}/cmake/3.31.6/bin", entries)
            self.assertIn(f"{self.sdk}/build-tools/36.0.0", entries)
            self.assertEqual(entries[-2:], ["/bin", "/usr/bin"])
        self.change("ndk;27.1.2")
        self.assertNotIn("28.1.2", self.env.read_text())
        self.login.write_bytes(self.login.read_bytes() + b"\n# my later edits\n")
        self.change()
        self.assertFalse(self.env.exists())
        self.assertEqual(self.login.read_bytes(), original + b"\n# my later edits\n")

    def test_probe_reads_only_choices_and_stamp(self):
        self.change("sdk", "jdk;21")
        data = subprocess.check_output(["bash", str(ASSETS / "inspect.sh"), str(self.sdk), str(self.jvm)],
                                       env={"HOME": str(self.home), "PATH": "/bin:/usr/bin"}, text=True)
        self.assertIn("AGV\tSAVED\tjdk;21\n", data)
        self.assertIn("AGV\tMETA\tprofileDigest\t" + profile["digest"](self.env.read_bytes()), data)
        self.change()
        self.assertFalse(self.login.exists())

    def test_refuse_arbitrary_code_duplicate_versions_and_stale_edits(self):
        for ids in [("jdk;21;echo test",), ("sdk", "sdk"), ("ndk;27.1.2", "ndk;28.1.2"), ("../bad",), ("ndk;27.0.0",)]:
            with self.assertRaises(ValueError):
                self.change(*ids)
        self.assertFalse(self.env.exists())
        self.change("sdk")
        with self.assertRaises(ValueError):
            self.change("jdk;21", stamp="none")
        self.env.write_text(self.env.read_text() + "# user change\n")
        with self.assertRaises(ValueError):
            self.change()
        self.assertIn("user change", self.env.read_text())

    def test_symlinks_and_custom_files_are_left_alone(self):
        other = self.home / "other"
        other.write_text("custom")
        for file in (self.env, self.login):
            file.symlink_to(other)
            with self.assertRaises(ValueError):
                self.change("sdk")
            self.assertTrue(file.is_symlink())
            file.unlink()
        self.env.write_text("custom")
        with self.assertRaises(ValueError):
            self.change("sdk")
        self.assertEqual(self.env.read_text(), "custom")
        self.assertEqual(other.read_text(), "custom")

    def test_rollback_on_write_error(self):
        self.login.write_text("# existing")
        def fail_second(path, data):
            if path == self.login:
                raise OSError("no space")
            profile["replace"](path, data)
        with patch.dict(profile["update"].__globals__, replace=fail_second), self.assertRaises(OSError):
            self.change("sdk")
        self.assertFalse(self.env.exists())
        self.assertEqual(self.login.read_text(), "# existing")


if __name__ == "__main__":
    unittest.main()
