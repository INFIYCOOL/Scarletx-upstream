#!/usr/bin/env python3
"""Exercise the actual shell protocol with a private home and a local APT index fixture."""
from pathlib import Path
import subprocess
import tempfile
import unittest


INSPECT = Path(__file__).resolve().parents[2] / "app/src/main/assets/android-tools/inspect.sh"


class PackageProbeTest(unittest.TestCase):
    def probe(self, packages):
        with tempfile.TemporaryDirectory() as work:
            root = Path(work)
            (root / "packages").write_text("\n".join(packages) + "\n")
            # The probe deliberately replaces PATH. Stub only apt-cache inside this bash process.
            wrapper = 'apt-cache() { [ "$*" = pkgnames ] && cat "$HOME/packages"; }\nsource "$0"'
            output = subprocess.run(
                ["bash", "-c", wrapper, INSPECT, root / "sdk", root / "jvm"], cwd=root,
                env={"HOME": work, "PATH": "/usr/bin:/bin"}, timeout=15,
                check=True, capture_output=True, text=True,
            ).stdout.splitlines()
            self.assertIn("AGV\tEND", output)
            return [line for line in output if line.startswith(("AGV\tAPT\t", "AGV\tMETA\taptLlvm\t"))]

    def test_require_complete_matching_compiler_sets(self):
        rows = self.probe(["llvm-19", "lld-18", "clang-19", "lld-19", "clang-18",
                           "clang-21", "llvm-21", "lld-21-dev", "clang-19", "llvm-18"])
        self.assertEqual(["AGV\tMETA\taptLlvm\t18,19"], rows)

    def test_only_advertise_headless_development_kits(self):
        rows = self.probe(["openjdk-21-jre-headless", "openjdk-17-jre", "openjdk-17-jdk",
                           "openjdk-21-jdk-headless", "openjdk-25-jdk-headless", "openjdk-21-jdk-headless-dbg"])
        self.assertEqual(["AGV\tAPT\t21", "AGV\tAPT\t25", "AGV\tMETA\taptLlvm\tnone"], rows)

    def test_empty_index_does_not_invent_versions(self):
        self.assertEqual(["AGV\tMETA\taptLlvm\tnone"], self.probe([]))


if __name__ == "__main__":
    unittest.main()
