# Jarvis in-chat: revised plan (after the blind EGM review)

Goal: keep the simple two-worker model — the chat's agent does the work in its project, Jarvis is the manager
that can act across projects/harnesses — with one owner per chat and no state that can cancel the wrong
turn. Preserve the fork's unshackled Jarvis capabilities (cross-project/cross-harness delegation, hidden
guest memory, autopilot, voice/tasks/teams) while making the in-chat/autopilot path simpler and testable.
No modes, no `/agent`/`/chat` handoff, no auto-stop of the chat's agent.

## Status (kept current as phases land)

- Phase 1 — **done** (uncommitted): `JarvisGuest.command` pure decider, `interceptChatCommand` on it, In-chat off
  passes `/jarvis` through to the agent, unused `jarvis.inChat.disabled` key removed, routing/passthrough tests in
  `JarvisGuestPipelineTest`.
- Phase 2 — **done** (uncommitted, tests written, not run locally — no Gradle/SDK): `TurnCoordinator` owns the
  one-turn-per-chat state (per-chat mutex only around state changes, not the wait), `JarvisGuest` delegates via a
  `TurnCoordinator.Env` adapter, `runAutopilot` drives the same coordinator. Stop acts on the current turn only,
  latches while the task is starting, drops the queued question; cleanup is under the lock and removes only its
  own turn. `TurnCoordinatorTest` covers queue/refuse, stop-while-waiting, stop-while-starting, stop-drops-queue,
  idle stop, and queue drain after a failed turn.
- Phase 3 — **done** (uncommitted, tests pass locally): `TurnCoordinator.ask` returns an explicit `Outcome`
  (`Answered`/`Failed`/`Stopped`/`Queued`/`Refused`); `askWaiting` waits for a busy chat to finish and claims its
  own turn (cancellable while waiting). `AutopilotRunner` drives one owned round at a time, checks the mission and
  limit before each round, waits (bounded) for the guest's adopted task after a round, and reports
  finished/stopped/limit/failed truthfully; at the limit the mission stays active and
  `/jarvis-autopilot resume` continues it. `AutopilotRunnerTest` covers busy wait, stop while running/waiting,
  limit, failure and resume.
- Phase 4 — **done** (uncommitted): `docs/jarvis.md` in-chat/autopilot semantics, `en.json` valid,
  `scripts/check_fork_locks.py` OK, `git diff --check` clean.
- Phase 5 — **ready on device via GitHub Actions**: the phone's `antigem.ai` F2.0.10 is signed with the repo's
  persistent keystore (`RELEASE_KEYSTORE_BASE64` secret, used by `debug.yml`), so a pushed `merge-test` debug build
  updates in place without data loss. Checklist below is run on that APK.
- Note: `JarvisVoiceLabelTest.speechFormatFallsBackToTheContentType` fails pre-existing and is unrelated; the
  untracked `ui/bubble/FloatingChatOverlayService.kt` does not compile pre-existing (moved aside only during test
  runs and restored untouched).

## Current state (baseline for this plan)

- Implemented and uncommitted: plain → agent, `/jarvis` → Jarvis, `/jarvis stop`/Stop → Jarvis only, hidden
  guest chat filtered from the sidebar, obsolete mode/handoff/i18n removed, trigger/context tests added.
- Known flaws from the review: overlapping turns can overwrite/clear the wrong slot (`JarvisGuest.kt:63-84`,
  `:90-174`); autopilot can advance without running its prompt (`:290-313`); stopped autopilot is reported
  finished; disabled In-chat consumes `/jarvis` (`JarvisController.kt:1319-1322`, `ChatViewModel.kt:804-807`);
  idle stop can stop a stale task; the nudge limit reports finished while the mission is active.
- Local Gradle unit tests are used for verification; device checks run on a CI-signed debug APK.

## Principles

1. One owner per chat: a current-turn handle, not several parallel maps.
2. Autopilot is a sequence of turns, not a loop that fires prompts and counts.
3. Every stop/cleanup names what it owns; an idle stop is a no-op unless a task is still owned.
4. Outcomes are explicit (answer / stopped / nothing / failed / queued / limit), so the UI and autopilot
   report truth.
5. The chat loop stays a thin seam (`interceptChatCommand`); Jarvis logic lives in `data/jarvis`.
6. Preserve the fork feature across upstream updates: small diffs, no new global modes, documented merge
   points, fork lock check on imports.

## Phase 1 — decision seam and disabled passthrough (small, low risk)

- Extract a pure decider, e.g. `JarvisInChatDecider.decide(attached, jarvisEnabled, inChatEnabled, chatId,
  text)` returning one of: `AGENT` (not a command / feature off), `JARVIS_QUESTION`, `AUTOPILOT`,
  `STOP`, `USAGE`, `NONE`.
- `interceptChatCommand` uses it. When In-chat is off, return the original text unchanged (agent receives it);
  do not add a transcript note that consumes the prompt. If a notice is wanted, make it transient and non-consuming.
- Keep `JarvisGuest.parse`/`parseAutopilot` as the parsing layer or fold them into the decider; one source of
  truth for trigger matching (the `/jarvisstop` boundary test must stay).
- Tests: disabled passthrough (`/jarvis …` and `/jarvis-autopilot …` → AGENT), enabled routing, `/agent`,
  `/chat`, `/jarvisstop`, empty `/jarvis` → USAGE, `/jarvis stop` → STOP.
- Done when: the pure tests pass and `interceptChatCommand` has no branch that returns null for an ordinary
  message just because In-chat is off.

## Phase 2 — one serialized turn per chat

- Replace `pending`/`running`/`stopNotes` with a per-chat `ChatTurn` (generation, task id, state, stop flag,
  outcome) and a per-chat mutex/serializer. `ask` acquires the turn; the busy policy (queue vs refuse) is a
  single pending slot owned by the turn, or a suspend acquire, decided once and documented.
- Stop: resolve the current handle; if it exists, latch the stop flag and stop its task (or the task it is
  about to create); the creator observes the flag after starting and stops the new task. If there is no
  current handle and no owned task, do nothing (no stale `guestChatId` stop).
- Cleanup: `finally` clears status/state only if the coroutine still owns the current handle (generation
  check). Do not remove a newer turn's entry.
- Autopilot call path uses the same turn API (see Phase 3); `isWorking` reads the current handle.
- Tests with a small backend port (`start`, `reply`, `find`, `stop`) and a fake: concurrent `/jarvis` calls
  serialize; a stop during task creation is not lost; stop after completion does not stop a newer turn; the
  queued request runs after the first with the right order; a cancelled coroutine does not clear a newer turn.
- Done when: the serialization/stop tests pass and the production path still uses the real `JarvisTasks`
  adapter behind the port.

## Phase 3 — autopilot on the turn API with truthful outcomes

- `runAutopilot` becomes: loop { acquire turn → run one round with the guest prompt → await that turn's
  outcome → release; check mission state/autopilot flag; if the user chat was adopted, wait for that task
  with a bounded timeout before the next round; } until done/stopped/limit.
- Outcomes: model marks mission done and autopilot off → "finished"; user stop → "stopped"; nudge limit →
  "paused after N rounds, mission still active" and keep the mission; failure → "stopped/failed: …".
- Stop semantics: `/jarvis stop`/Stop stops the current turn and cancels autopilot (current behavior);
  document it. If the strip Stop should only stop the answer, split the two entry points now rather than later.
- Decide resume vs restart at the limit: prefer resuming the stored mission (keep steps) or add an explicit
  resume command; do not silently restart with an empty mission.
- Tests: autopilot waits for its turn; a busy chat does not let rounds pass; stop reports stopped; limit
  reports paused and leaves the mission active; done reports finished.
- Done when: autopilot cannot advance a round without its turn completing, and each exit reports the right
  outcome.

## Phase 4 — cleanup, docs, i18n, fork safety

- Remove now-dead maps/keys/comments after Phase 2/3; keep one source of truth for the turn state.
- Update `docs/jarvis.md` (in-chat section) and any settings hints to the final semantics (Stop vs `/jarvis
  stop`, autopilot pause vs finish, In-chat off passthrough).
- Keep `en.json` valid; remove only keys that are truly unused; keep the searchable-setting tags unchanged
  unless a row is added (then tag it per `ui/settings/search/SettingsSearchApi.kt`).
- Verify: `git diff --check`, JSON parse, brace/paren balance on modified Kotlin (and a real compile/test if a
  toolchain is ever available; none locally per repo rules). Run `python3 scripts/check_fork_locks.py` before
  any upstream import/commit that touches protected files.
- Document merge points for future upstream updates: `ChatViewModel.sendNow` intercept, `JarvisController.
  interceptChatCommand`, `JarvisGuest`/`JarvisManagers` guest helpers, i18n keys. Prefer additive changes and
  re-run the fork lock check; never let an upstream import overwrite the fork's updater/package IDs.

## Phase 5 — manual device verification (no build here)

- `/jarvis <request>` answers in the chat and does not stop the chat's agent; an agent job in that chat keeps running.
- Plain messages go to the agent; `/jarvis` never also reaches the agent; the hidden guest chat is absent from the sidebar.
- `/jarvis stop` and the strip Stop stop only Jarvis' current answer; a new `/jarvis` after that works.
- Two rapid `/jarvis` messages: the second waits/queues (per In-chat busy setting), does not cancel the first,
  and both answers arrive in order.
- `/jarvis-autopilot <goal>` works; a `/jarvis` during autopilot does not kill it; autopilot stops when the
  mission is done and reports finished; Stop reports stopped; hitting the nudge limit reports paused and leaves
  the mission active; the manager sees the agent's result, not a partial chat, at the round boundary.
- In-chat off: `/jarvis …` reaches the chat's agent as ordinary text (or is clearly not swallowed), attachments
  are not dropped.
- Regression: voice Jarvis, tasks, teams, and the command center still work; fork locks/upstream URLs intact.

### Phase 5 results (on the CI-signed F2.0.10 debug APK, commit ca2b36a3, installed in place with data kept)

- Passed: `/jarvis` answers in-chat; a plain message reaches the agent; `/jarvis` sent while an agent shell
  job (`sleep 25`) was running answered without stopping it (the job ended `exit 0`).
- Passed: two rapid `/jarvis` messages queued ("still answering the previous question; this one goes next")
  and both answers arrived in order.
- Passed: `/jarvis stop` cut an answer mid-count (1..300 of 5000) and showed "Jarvis stopped."; a new
  `/jarvis` afterwards answered normally.
- Passed: `/jarvis-autopilot <goal>` ran a round, answered, and reported "Autopilot finished after 1 round(s)."
- Passed: `/jarvis` during autopilot was answered while autopilot kept running (4 more rounds); the nudge
  limit then reported "Autopilot paused after 4 round(s); the mission is still active. Run
  /jarvis-autopilot resume to continue."; `resume` ran more rounds; `/jarvis stop` during autopilot showed
  "Jarvis stopped." and no further rounds ran.
- Passed: with In-chat off, `/jarvis …` reached the chat's agent as ordinary text and was answered by it.
- Passed: the hidden guest chat is not listed in the sidebar; the Jarvis and Teams tabs render.
- Not exercised on device: voice (no microphone through the automation), attachment passthrough, and the
  manager seeing an agent result at the round boundary (needs a long multi-agent mission). Covered by the
  local unit tests where possible.
- Note: the app's Remote/SSH reverse tunnel can drop while the phone is idle; reconnecting the app's SSH
  session restores the MCP bridge (adb/Shizuku), no screen unlock needed for that.

## Out of scope / non-goals

- Do not reintroduce Jarvis mode, `/agent`/`/chat` handoff, or stopping the chat's agent to answer `/jarvis`.
- Do not build a second queue/event bus for guests; the turn API is the only coordination point.
- Do not add a global setting to switch between the old and new behavior; the fork feature should be the
  only behavior, so upstream updates do not fork it twice.

## Suggested commit sequence

1. Decision seam + disabled passthrough + tests.
2. Turn handle/serializer + stop/cleanup + tests (port the backend for tests).
3. Autopilot on the turn API + outcomes + sync wait + tests.
4. Cleanup/docs/i18n + device checklist run.