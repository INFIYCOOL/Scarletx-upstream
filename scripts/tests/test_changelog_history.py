"""Verify the fork's generated notes without editing the project's release history."""
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest


class ChangelogHistoryTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)
        scripts = self.root / "scripts"
        scripts.mkdir()
        self.script = scripts / "changelog_dev.py"
        shutil.copyfile(Path(__file__).resolve().parents[1] / self.script.name, self.script)
        self.notes = scripts / "changelog_dev.json"
        self.output = self.root / "CHANGELOG_DEV.md"
        self.git("init", "--quiet")
        self.release(4)
        self.release(5)

    def git(self, *args):
        subprocess.run(["git", "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                        "-c", "commit.gpgsign=false", "-c", "core.hooksPath=" + str(self.root / "nohooks"),
                        *args], cwd=self.root, capture_output=True, check=True)

    def release(self, number):
        beta = {"version_code": number, "version_name": f"1-beta.{number}",
                "changelog": [f"Upstream {number}"]}
        (self.root / "version.json").write_text(json.dumps({"beta": beta}), encoding="utf-8")
        self.git("add", "version.json")
        self.git("commit", "-m", f"Beta {number}")

    def generate(self, notes, success=True):
        self.notes.write_text(json.dumps(notes), encoding="utf-8")
        result = subprocess.run([sys.executable, str(self.script)], cwd=self.root,
                                capture_output=True, text=True)
        self.assertEqual(result.returncode == 0, success, result.stderr)
        return self.output.read_text(encoding="utf-8")

    def test_next_release_keeps_older_notes_under_their_own_beta(self):
        notes = {"1-beta.4": ["Fork four"], "1-beta.5": ["Fork five"]}
        first = self.generate(notes)
        self.assertEqual(first, self.generate(notes))
        self.release(6)
        next_release = self.generate(notes)
        self.assertEqual(next_release, first)
        self.assertFalse((self.root / "CHANGELOG.md").exists())
        self.assertNotIn("Upstream 5", first)
        self.assertLess(first.index("Fork five"), first.index("Fork four"))
        subprocess.run([sys.executable, self.script, "--check"], cwd=self.root, check=True)
        self.assertEqual(subprocess.check_output([sys.executable, self.script, "--version", "1-beta.5"],
                                                 cwd=self.root, text=True).strip(), "- Fork five")

    def test_bad_version_or_entry_never_replaces_the_existing_file(self):
        previous = self.generate({"1-beta.4": ["Fork four"]})
        for invalid in ({"1-beta.99": ["Unknown"]}, {"1-beta.4": "string"}, {"1-beta.4": [""]}):
            self.assertEqual(self.generate(invalid, success=False), previous)


if __name__ == "__main__":
    unittest.main()
