# Jarvis in-chat: blind EGM review note

Date: 2026-12-17
Scope: the current working tree (the uncommitted "two worker in one chat" change: plain messages to the chat's
agent, `/jarvis …` to Jarvis, `/jarvis stop`/Stop to Jarvis only). Review was read-only; no files changed.

Method: an independent agent was asked to review the implementation as a blind EGM Goldfish reviewer, without
using the implementation history or the previous design discussion. There is no EGM reviewer persona/skill in
this repo, so the review was code-only, not persona-guided. It read `JarvisGuest`, the `interceptChatCommand`
path in `JarvisController`, `ChatViewModel.sendNow`, the guest helpers in `JarvisManagers`, `JarvisTasks.adopt`/
`reply`, and the `JarvisEvents` tick, and compared the result with HEAD. Findings below are severity-ordered.

## The design as reviewed

- `/jarvis <request>` starts a guest manager for that chat (`JarvisManagers.registerGuest`, key `guest:<chatId>`)
  with one hidden chat, reused across questions so the Jarvis side keeps memory per chat.
- The answer is a `JarvisTasks` task in the user's chat project; the reply is appended to the visible chat by
  `JarvisChatNotes`. The hidden chat is filtered out of the sidebar.
- Plain text goes to the chat's agent; nothing stops the agent. `/jarvis stop` and the strip Stop stop Jarvis'
  turn only.
- `/jarvis-autopilot <goal>` runs a loop of guest turns with a mission on the guest manager, bounded by
  `autopilotMaxNudges`.

## Findings

### 1. High — overlapping turns can cancel the wrong turn

`JarvisGuest.kt:63-84` (`stopTurn`) and `:90-174` (`run`): `running[chatId]` is one slot, and `stopTurn`
removes the entry before stopping the task. If a second `/jarvis` starts while the first is running (or in the
small window before the task id exists), it can claim the same chat and overwrite `running`; the first
coroutine's `finally` then removes the new entry and clears the status (`:165-171`). A later stop can target
whichever task most recently overwrote the slot. When idle, `stopTurn` also stops the remembered
`guestChatId` even if it is not the current turn (`:67-71`).

User-visible effect: "Jarvis stopped" while work continues, a new answer cleared or lost, or a stop aimed at
the wrong task.

Minimal fix: one current-turn handle per chat, with a generation/owner, the task id, and a stop flag; the
mutex/serializer guarantees only one turn runs. Stop targets only the current handle, and a stop that arrives
while the task is being created is latched on the handle so the creator stops the task it just created.

### 2. High — autopilot advances before its work has run

`JarvisGuest.kt:290-313` calls `run(chatId, prompt)` and increments the round immediately. `run` returns early
when the chat is busy (`:106-117`) and only queues the prompt, so the loop can pass its rounds (or finish)
without the prompt ever being executed; an ordinary `/jarvis` can enter the same queue and reorder it. The
loop also cannot tell whether its prompt produced an answer or was refused.

Minimal fix: autopilot must use the same serialized turn API as `/jarvis` and wait for that turn's outcome
before planning the next round. It owns the turn; a busy chat is waited on/queued by the turn, not skipped.

Related sync point (not a separate defect, but the reason this matters): the guest polls its own hidden task,
so autopilot rounds are the sync point. If the user's chat is still working when a round starts, Jarvis can see
a partial transcript. Before the next round, wait for the guest's adopted task for the user chat
(`JarvisTasks.adopt` creates a task with the chat id and the guest as owner, `JarvisTasks.kt:296-310`) with a
bounded wait/timeout, so the manager sees the executive's result rather than an intermediate state.

### 3. Medium — a stopped autopilot is reported as finished

`JarvisGuest.kt:299-312`: when the loop exits because the chat was cancelled, it still calls
`setAutopilot(key, false)` and posts "Autopilot finished after N round(s)." Cancellation, completion, and the
nudge limit are not distinguished.

Minimal fix: return an explicit outcome per autopilot session (`completed`, `stopped`, `limit`, `failed`) and
report that; only a mission marked done by the model gets "finished".

### 4. Medium — in-chat Jarvis disabled consumes the `/jarvis` message

`JarvisController.kt:1311-1322`: when Jarvis is enabled but In-chat is off, a recognized `/jarvis` or
`/jarvis-autopilot` line adds a note and returns null. `ChatViewModel.sendNow` (`:804-807`) treats null as
"Jarvis took it", clears the composer attachments, and sends nothing to the chat's agent. The user's text is
silently lost from the agent's point of view.

Minimal fix: when In-chat is off, return the original text unchanged so the chat's agent receives it. If
feedback that the command was not handled is wanted, use a transient notice/banner, not a transcript note
that consumes the prompt. The decider should be a pure function of
(attached, Jarvis enabled, In-chat enabled, chat id, text) so this is testable.

### 5. Medium — a stale guest task can be stopped while the UI says idle

`JarvisGuest.kt:63-72`: with no current entry, `stopTurn` stops
`JarvisManagers.guestFor(chatId)?.guestChatId`, which may be a previous turn's or an autopilot task that is
still running but no longer tracked as current. The UI can show idle while Jarvis work is stopped (or the
reverse, if the stop races a new start).

Minimal fix: keep the task ids owned by the current turn (and, for autopilot, the tasks it owns); stop only
those. On turn exit, release ownership. An idle stop with no owned task is a no-op.

### 6. Low — "finished" at the nudge limit

`JarvisGuest.kt:297-312`: reaching `autopilotMaxNudges` disables autopilot and reports "finished" even though
the mission remains active. Mission done should be detected from the mission status/autopilot flag the model
sets, not only from the loop exiting.

Minimal fix: report "paused at the round limit, mission still active" and keep the mission; define whether
re-running `/jarvis-autopilot` restarts the mission or resumes it (a resume command is the cleaner option if
the mission keeps its steps). Do not claim completion.

## Simpler architecture recommendation

Keep the manager/executive split, but give the guest manager one serialized turn per chat:

- One `ChatTurn` per chat (chat id, generation/owner, task id, state, stop flag, outcome), guarded by a
  per-chat mutex. `/jarvis` and autopilot acquire it; the busy policy is a single pending slot (or a suspend
  acquire), not several maps (`pending`, `running`, `stopNotes`).
- Stop acts on the current turn handle only; a stop during task creation is latched and honored by the
  creator. Cleanup clears state only if the finishing coroutine still owns the handle.
- One outcome per turn (answer, stopped, nothing, failed, queued), so autopilot can wait and report accurately.
- Autopilot is a loop of turns on that same API; it advances only after its turn completes, checks the mission
  state, and (if the guest adopted the user chat) waits for that task with a bound before the next round.
- Keep the hidden guest chat as the memory/task mechanism (it is not a second UI); keep plain → agent and
  `/jarvis` → Jarvis; keep the hidden chat filtered from the sidebar. No modes, no handoff, no auto-stop.
- Isolate the decision and turn logic in `data/jarvis`, with the chat loop seam staying
  `JarvisController.interceptChatCommand`; document the merge points for future upstream updates and keep the
  fork lock check (`scripts/check_fork_locks.py`) in the import process. Do not reintroduce a global mode or a
  second queue.

## What this review did not cover

- Voice Jarvis, teams, autopilot missions created outside a chat, and the EGM reviewer personas (none are
  installed in this checkout); those were out of scope for this in-chat path.
- Real device/runtime behavior: no build or device run was possible in this review, so findings are static
  reasoning and need the manual verification checklist before being called fixed.