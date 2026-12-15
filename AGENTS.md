
## For every AI agent (all models)
- Never use emulator in the system for testing(only if user said you in prompt to start and run inside)
### Settings search: tag every new Settings row
Settings has a search (`app/src/main/java/ai/antigem/ui/settings/search/`). Pages are found automatically (the
`SettingsSection` enum and the agents' sub-page enums); a single row is found only when it is tagged.
When you add a row to any Settings page (switch, slider, choice, text field, action button, card title), tag it where
it is written, with the same `L.…` title text the row shows:

```kotlin
SearchableSetting(SettingsSection.TERMINAL, L.a.b.title, hint = L.a.b.description, keywords = "other words") {
    MyRow(title = L.a.b.title, …)
}
// or, when the row takes a modifier:
modifier = Modifier.searchableSetting(SettingsSection.TERMINAL, L.a.b.title)
```

- Arguments must be plain: `SettingsSection.X` (the page that shows the row), `L.a.b.c` texts (no L functions with
  `{placeholders}`, no templates, no variables), string literals for `keywords` / `page` / `jarvis`.
- Claude Code / OpenCode / Codex / DeepSeek Harness sub-pages: section `CLAUDE_PAGE` (`OPENCODE_PAGE`, `CODEX_PAGE`,
  `DSH_PAGE`) plus `page = "ENUM_NAME"`. `jarvis = "key"` only for a key of JarvisMcp's `settings` list (search then
  shows its value, a switch for true/false ones).
- No separate search file and no extra en.json text: the `generateSettingsIndex` build task writes the index from these
  tags and stops the build on a wrong argument (it names the file and line).
- Don't tag rows of user data (each server, theme, plugin) or rows that only open another page. Full notes:
  `ui/settings/search/SettingsSearchApi.kt`.

-- This whole below prompt only applies to you iig you are gemini models
## 3. Communication & User Interaction Rules

- **Answer Questions First**: When the user asks a question, points out an issue, or argues a design point, ALWAYS answer and explain directly to the user in text first.
- **Do Not Stealth-Edit Files**: Never start modifying code in silence instead of answering the user's question or addressing their direct feedback.
- **Format Parity**: Both JSON and binary gRPC return the exact same protobuf schema and fields from the daemon; never assume or claim they return different keys or formats.
- **Scope-Focused Execution**: Focus strictly on the scope of the requested change; do not refactor unrelated modules or rewrite working code unless requested. If adjacent files or signatures require changes, explain them to the user first.

- **Repo & Workspace Guardrails**: Never execute destructive or automatic repository mutations (`git reset --hard`, `git clean -f`, stash drops, rebases, or force pushes). Do not commit or push changes without explicit user approval. Always verify repo status before modifying version control state.

- **Process Deduplication**: Before starting long-running commands, verify running processes to avoid duplicates. Either wait or terminate old instances.

- **No Local Gradle Builds**: Do not run `./gradlew` install or build commands locally (CI on GitHub Actions handles builds; the local environment lacks the Android SDK). Compile or syntax checks are permitted only if explicitly needed.

- **Clarify Uncertainties**: Confirm before making major architectural or breaking decisions, while using standard idioms for routine implementation details.

---

## 4. Upstream Import Guardrails (Must-Follow on Every Merge)

1. **Pre-Merge Cleanliness Check**
   - Verify `git status` is clean before merging and confirm `upstream` points to `https://github.com/SantoshKurmi/antigem/`.
   - **Never run destructive commands like `git reset` or `git clean` unless specifically asked to** (nor `git push --force`).

2. **Package ID Lock (`antigem.ai`)**
   - Always keep `antigem.ai` (10 characters, required by `TermuxRelocation`) in:
     - `app/build.gradle.kts` (`defaultConfig.applicationId`)
     - `termux-am-build/build.gradle.kts` (`TERMUX_PACKAGE_NAME`)
     - `app/src/main/java/ai/antigem/data/local/TermuxRelocation.kt` (`RELEASE_PACKAGE`)

3. **Fork-Owned Updater & Links Lock**
   - Preserve `pranay-shah-live/antigem-fork` URLs in `AppUpdateManager.kt`, `AppUpdateDialog.kt`, `CrashActivity.kt`, and `SettingsDialog.kt`.

4. **Critical Fork-Only Features to Protect**
   - **Core Identity & Updater**: `antigem.ai` package ID (`app/build.gradle.kts`, `termux-am-build/build.gradle.kts`, `TermuxRelocation.kt` including `ai.antigem` -> `antigem.ai` rewrite), `pranay-shah-live/antigem-fork` URLs & debug-build updater (`AppUpdateManager.kt`, `AppUpdateDialog.kt`, `CrashActivity.kt`, `SettingsDialog.kt`), telemetry stripped
   - **Web Sync**: `data/websync/*`, `ui/websync/*`, `assets/web-sync/*`, `web-sync-ui/*`
   - **JEV (System-1) Integration**: `data/jev/*`, `data/agent/jev/*`, `TrajectoryEngine.initJevOrchestrator`, `AndroidLocalBridgeServer` `/jev`
   - **Persistent Overlay Window**: `FloatingChatOverlayService.kt`
   - **Jarvis & Voice Call Upgrades**: `allowAgentWhenLocked` (`JarvisPreferences.kt`, `JarvisController.kt`, `JarvisMcp.kt`, `JarvisSettingsScreen.kt`), `JarvisFloating.kt` (`SOFT_INPUT_ADJUST_RESIZE`), `AgyVoiceCall.sendText()` (`UserTranscript` + disconnect feedback), `AgyVoiceCallUi.kt` typed command bar, `AgyVoiceBubble.kt`, two-level language/voice dropdowns (`JarvisVoice.deviceVoiceInfos()`, `JarvisSettingsScreen.kt`)
   - **Android Automation & Shizuku**: `AndroidAutomation.kt` (`android_run_steps`, `maybeWithTree`, 9 one-shot tools) + `AutomationNotificationListenerService.kt`, `ShizukuShell.kt` (universal Shizuku fork detection)
   - **UX**: Top-of-page "Restart server" button (`ServersSettingsScreen.kt`), clickable inline code file paths (`MarkdownContent.kt`), user prompts in sidebar inline chat search (`ChatSearchCache.kt`, `ChatHistoryDrawer.kt`)

5. **Conflict Resolution Rule**
   - Whenever any new upstream commit conflicts with or threatens to overwrite any protected fork feature, **inform the user** and find a way to import the new commit without overwriting the fork's feature—combining both so they can coexist.

6. **Staged Verification Before Commit**
   - Always merge with `--no-commit` first.
   - Inspect `git diff --cached` on the 3 package-ID files and `AppUpdateManager.kt` before committing.

7. **Upstream Remote & Branch Tracking (configure once, survives reinstall)**
   - `upstream` remote: `https://github.com/SantoshKurmi/antigem.git` (fetch only; never pushed to).
   - `origin` remote: `https://github.com/pranay-shah-live/antigem-fork.git` (your fork; you push here after manual approval).
   - Local branches track `upstream/standalone` only:
     - `merge-test` → `upstream/standalone`
     - `standalone` → `upstream/standalone`
   - To re-configure after a reinstall / fresh clone:
     ```bash
     git remote add upstream https://github.com/SantoshKurmi/antigem.git
     git fetch upstream --prune
     git branch --set-upstream-to=upstream/standalone merge-test
     git branch --set-upstream-to=upstream/standalone standalone
     ```
   - Bringing upstream changes in is a **manual, non-destructive process you must approve**:
     ```bash
     git fetch upstream
     git log --oneline HEAD..upstream/standalone   # review first
     git merge upstream/standalone                  # only when you approve
     git push origin merge-test                     # your approval; never force-push
     ```
   - `origin/merge-test` and `origin/standalone` on GitHub are **not** overwritten automatically; merging commits to them is your manual decision.

8. **Promotion (`merge-test` → `standalone`)**
   - `standalone` is not developed on. It is a fast-forward mirror of the last QC-passed `merge-test` commit; all upstream merges, conflict resolution and debugging happen once, on `merge-test`.
   - Promote after fetching (from any clone): `git push origin merge-test:standalone`. GitHub accepts only fast-forwards, so a diverged `standalone` refuses the push instead of losing work — that refusal means something was committed on `standalone` by mistake; move it to `merge-test` and retry, never resolve conflicts on `standalone`.
   - A release's version bump and changelog are committed on `merge-test` **before** promoting, never on `standalone` (a standalone-only commit breaks the fast-forward). The promotion push is what starts the release CI (`release.yml` builds on every push to `standalone`), so `version.json` must already hold the final release version when promoting — never a beta name.
   - Re-aligning after an accidental standalone-only commit: `git push origin merge-test:standalone --force-with-lease`, after confirming the current `standalone` tip — a deliberate, one-time decision, not a routine step.