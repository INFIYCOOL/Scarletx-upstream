#!/usr/bin/env python3
"""Render only the fork's release notes. Upstream owns CHANGELOG.md and its generator."""
import argparse
import json
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "CHANGELOG_DEV.md"


def versions():
    def git(*args):
        return subprocess.check_output(["git", "-C", ROOT, *args], text=True)
    codes = {}
    def add(data):
        for row in (data, data.get("beta")):
            if isinstance(row, dict) and isinstance(row.get("version_code"), int):
                codes.setdefault(row["version_name"], row["version_code"])

    add(json.loads((ROOT / "version.json").read_text(encoding="utf-8")))
    for rev in git("log", "--format=%H", "--", "version.json").splitlines():
        try:
            add(json.loads(git("show", rev + ":version.json")))
        except json.JSONDecodeError:
            continue
    return codes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--version", help="print the fork notes for one version")
    args = parser.parse_args()
    notes = json.loads((ROOT / "scripts/changelog_dev.json").read_text(encoding="utf-8"))
    if not isinstance(notes, dict) or not notes or any(
        not isinstance(group, list) or not group or
        any(not isinstance(text, str) or not text.strip() or "\n" in text for text in group)
        for group in notes.values()
    ):
        raise SystemExit("Expected non-empty single-line entries in scripts/changelog_dev.json")
    codes = versions()
    missing = notes.keys() - codes.keys()
    if missing:
        raise SystemExit("Unknown version or incomplete Git history for " + ", ".join(sorted(missing)))
    if args.version:
        print("\n".join("- " + s for s in notes.get(args.version, [])))
        return
    lines = ["# AntiGem Dev", "", "Changes on `standalone` and `standalone-dev`, including the former Canary branch, grouped by upstream version.",
             "See [CHANGELOG.md](CHANGELOG.md) for upstream changes.", "",
             "Edit `scripts/changelog_dev.json` and run `python3 scripts/changelog_dev.py` to regenerate this file.", ""]
    for version in sorted(notes, key=codes.get, reverse=True):
        lines.extend(["## " + version, ""])
        lines.extend("- " + s for s in notes[version])
        lines.append("")
    content = "\n".join(lines)
    if not OUT.exists() or OUT.read_text(encoding="utf-8") != content:
        if args.check:
            raise SystemExit("Run python3 scripts/changelog_dev.py and commit CHANGELOG_DEV.md")
        OUT.write_text(content, encoding="utf-8")


if __name__ == "__main__":
    main()
