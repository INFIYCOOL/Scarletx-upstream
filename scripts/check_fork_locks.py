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

# [FORK-UNSHACKLE] edits (see the "unshackle Jarvis" plan). Each file must still hold at least this many markers; an
# upstream import that overwrites our edits drops the count and fails here. Counts are minimums (add more is fine).
MARKER = "// [FORK-UNSHACKLE]"
MARKER_FILES = {
    "app/src/main/java/ai/antigem/MainActivity.kt": 1,
    "app/src/main/java/ai/antigem/data/jarvis/fork/JarvisForkDefaults.kt": 1,
    "app/src/main/java/ai/antigem/data/jarvis/JarvisManagers.kt": 1,
    "app/src/main/java/ai/antigem/data/jarvis/JarvisGuest.kt": 3,
    "app/src/main/java/ai/antigem/data/jarvis/JarvisController.kt": 2,
    "app/src/main/java/ai/antigem/data/jarvis/JarvisMcp.kt": 1,
    "app/src/main/java/ai/antigem/data/jarvis/TurnCoordinator.kt": 1,
    "app/src/main/java/ai/antigem/data/jarvis/AutopilotRunner.kt": 1,
    "app/src/main/java/ai/antigem/ui/chat/ChatViewModel.kt": 2,
    "app/src/main/java/ai/antigem/data/teams/JarvisTeams.kt": 1,
    "app/src/main/java/ai/antigem/data/remote/SlashCommandsCache.kt": 1,
    "app/src/main/java/ai/antigem/ui/components/MessageBubble.kt": 1,
}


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

    for rel, need in MARKER_FILES.items():
        text = read(root, rel)
        if text is None:
            failures.append(f"{rel}: file missing (unshackle marker lost)")
            continue
        have = text.count(MARKER)
        if have < need:
            failures.append(f"{rel}: {have} of {need} '{MARKER}' markers (an upstream import overwrote our unshackle edits)")

    if failures:
        print("Fork locks FAILED:")
        for failure in failures:
            print(f"  - {failure}")
        return 1
    print("Fork locks OK: antigem.ai package ID and fork updater URLs intact.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
