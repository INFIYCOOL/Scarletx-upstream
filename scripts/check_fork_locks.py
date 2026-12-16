#!/usr/bin/env python3
"""Verify the fork locks after an upstream import or merge (see AGENTS.md section 4).

Fails (exit 1) if the package ID antigem.ai was changed in any of the three locked
places, or if this fork's updater URLs in the four updater files were overwritten
with upstream's. Run before committing an import, on merge-test or the import branch:

    python3 scripts/check_fork_locks.py [repo-root]
"""

import os
import sys

PACKAGE_FILES = [
    ("app/build.gradle.kts", ("applicationId", "antigem.ai")),
    ("termux-am-build/build.gradle.kts", ("TERMUX_PACKAGE_NAME", "antigem.ai")),
    (
        "app/src/main/java/ai/antigem/data/local/TermuxRelocation.kt",
        ('RELEASE_PACKAGE = "antigem.ai"',),
    ),
]

UPDATER_FILES = [
    "app/src/main/java/ai/antigem/data/updater/AppUpdateManager.kt",
    "app/src/main/java/ai/antigem/ui/updater/AppUpdateDialog.kt",
    "app/src/main/java/ai/antigem/crash/CrashActivity.kt",
    "app/src/main/java/ai/antigem/ui/settings/SettingsDialog.kt",
]

FORK_URL = "pranay-shah-live/antigem-fork"
UPSTREAM_URLS = ("SantoshKurmi/antigem", "github.com/antigem/antigem/")


def read(root, rel):
    path = os.path.join(root, *rel.split("/"))
    if not os.path.isfile(path):
        return None
    with open(path, encoding="utf-8", errors="replace") as f:
        return f.read()


def main():
    root = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
    failures = []

    for rel, needles in PACKAGE_FILES:
        text = read(root, rel)
        if text is None:
            failures.append(f"{rel}: file missing")
        elif not any(all(n in line for n in needles) for line in text.splitlines()):
            failures.append(f"{rel}: no line containing {needles} (package ID lock broken)")

    for rel in UPDATER_FILES:
        text = read(root, rel)
        if text is None:
            failures.append(f"{rel}: file missing")
            continue
        if FORK_URL not in text:
            failures.append(f"{rel}: fork URL {FORK_URL} not found (updater lock broken)")
        for upstream in UPSTREAM_URLS:
            if upstream in text:
                failures.append(f"{rel}: upstream URL {upstream} found (updater lock broken)")

    if failures:
        print("Fork locks FAILED:")
        for failure in failures:
            print(f"  - {failure}")
        return 1
    print("Fork locks OK: antigem.ai package ID and fork updater URLs intact.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
