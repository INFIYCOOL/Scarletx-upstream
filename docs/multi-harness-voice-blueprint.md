# Multi-Harness Voice Call Blueprint (Codex & OpenCode)

## 1. Goal & Product Behavior
Enable the existing headphone voice-call button (`Icons.Rounded.HeadsetMic`) in **Codex** and **OpenCode** chats (not just Antigravity and Jarvis-on-AGY):
- User taps the headphone button inside a Codex or OpenCode chat.
- Full-duplex Gemini Live voice (Cleo/Fola) starts via the existing AGY `/voice/ws` proxy.
- **No Jarvis hop**: spoken task prompts route straight to the active Codex or OpenCode chat's `AgentChatBackend.sendMessage(...)` and execute on that harness's selected model.
- Heavy coding work burns **0 Gemini task tokens**.
- When Codex/OpenCode finishes, only a **short spoken summary** (code blocks stripped, capped to ~2 to 3 sentences) is sent back to Gemini Live to be read aloud.
- The user's screen stays on the Codex/OpenCode chat; the shadow AGY session stays hidden.

> [!NOTE]
> The headphone button already exists in [ChatInputBar.kt](file:///home/antigem/Antigem-Fork/app/src/main/java/ai/antigem/ui/components/ChatInputBar.kt#L1377-L1400). It is hidden in Codex and OpenCode solely because [ChatScreen.kt](file:///home/antigem/Antigem-Fork/app/src/main/java/ai/antigem/ui/chat/ChatScreen.kt#L3613) passes `onStartVoiceCall = if (isAgyChat) onStartVoiceCall else null`.

---

## 2. Verified Architecture

```mermaid
flowchart LR
    subgraph UI["Phone UI (AntiGem)"]
        BTN["Headphone Button<br/>ChatInputBar.kt:1377"]
        CS["ChatScreen.kt<br/>AGY / Codex / OpenCode"]
        BRIDGE["HarnessVoiceBridge<br/>(New)"]
    end

    subgraph VoicePlane["Audio Plane (Gemini Live)"]
        AVC["AgyVoiceCall.kt<br/>WS /voice/ws"]
        HUB["agy Hub (rap.go)<br/>Shadow AGY Chat (Flash)"]
        GL["Gemini Live<br/>(Cleo / Fola)"]
    end

    subgraph ExecPlane["Execution Plane (Zero Gemini Task Tokens)"]
        HOOK["PreInvocation Hook<br/>(terminationBehavior: terminate)"]
        BE["CodexChatBackend /<br/>OpenCodeChatBackend"]
        MOD["Codex / OpenCode Model"]
    end

    BTN --> CS
    CS -->|"isAgyChat: direct"| AVC
    CS -->|"isCodexChat / isOpenCodeChat"| BRIDGE
    BRIDGE -->|"prepareShadowVoiceCall()"| AVC
    AVC --> HUB --> GL
    HUB -->|"Shadow turn blocked (0 task tokens)"| HOOK
    AVC -->|"final user_speech"| BRIDGE
    BRIDGE -->|"backend.sendMessage(prompt)"| BE --> MOD
    MOD -->|"isStreaming true -> false"| BE
    BE -->|"latest assistant msg"| BRIDGE
    BRIDGE -->|"stripCode + cap 300 chars -> sendText()"| AVC
```

### Why this avoids the Jarvis duplication bug
- Previously, Jarvis routed `Voice -> AGY chat -> Jarvis -> Codex -> Jarvis's AGY chat`, causing 12 `streamGenerateContent` calls for 2 flashlight toggles.
- Here, **Jarvis is removed completely**.
- Our live test on conversation `592cdf67-ca5b-44d8-8c30-4141d21b20a4` proved that a `PreInvocation` hook with `terminationBehavior: "terminate"` blocks Gemini with **0 `streamGenerateContent` calls**.
- Because `terminate` prevents AGY's voice talker from reading an injected hook reply aloud, **readback happens from the phone side**: `HarnessVoiceBridge` listens for the Codex/OpenCode turn to finish, strips code blocks, and sends a tiny text-only prompt to `AgyVoiceCall.sendText(...)` so Cleo/Fola speaks the concise summary natively.

---

## 3. Exact File-by-File Changes

### A. New file: `app/src/main/java/ai/antigem/data/voice/HarnessVoiceBridge.kt`
A lightweight singleton/coordinator (no Jarvis dependency) that bridges one active `AgyVoiceCall` to a non-AGY `AgentChatBackend`.

**Responsibilities:**
1. **Target state**:
   ```kotlin
   data class Target(
       val agent: AgentKind,           // CODEX or OPENCODE
       val chatId: String,
       val workspaceUri: String,
       val backend: AgentChatBackend
   )
   ```
   Expose `val activeTarget: StateFlow<Target?>` so `ChatScreen.kt` knows when a bridge call is active.
2. **Forwarding user speech**:
   - Observe finalized user transcripts from `AgyVoiceCall` (`user_speech` where `!interim && text.isNotBlank()`).
   - Ignore empty strings, duplicates within a short debounce window, or bridge-originated echo messages.
   - Forward directly via `target.backend.sendMessage(prompt)`.
   - Guard against mid-run collisions: if `target.backend.isStreaming.value` is true, queue or let the backend's existing queueing handle it.
3. **Completion detection**:
   - Observe `target.backend.isStreaming` transitioning `true -> false` while `activeTarget.value?.chatId == target.chatId`.
   - Read the latest assistant message from `target.backend.messages.value`.
   - Skip if the message id was already spoken.
4. **Spoken summary sanitizer (`toSpokenSummary(raw: String): String`)**:
   - Remove fenced code blocks (` ```...``` `) and replace with a short note if needed (e.g., `"Code changes are in the chat."`).
   - Collapse markdown headers, table pipes, URLs, and long file paths to basenames.
   - Keep only the final concise paragraph / first 2 to 3 sentences, capped at ~300 characters.
5. **Readback via Gemini Live**:
   - Call `AgyVoiceCall.sendText("Read this brief update aloud to the user in 1 to 2 short sentences without mentioning handoffs: $summary")`.
   - This triggers one tiny Flash voice echo turn instead of dumping thousands of tokens of code.
6. **Lifecycle cleanup**:
   - `detach()` clears `activeTarget`, cancels the coroutine collector, and runs automatically when `AgyVoiceCall.state` leaves `active`.

---

### B. `app/src/main/java/ai/antigem/data/voice/AgyVoiceCall.kt`
Verified current anchors:
- `L136-137`: `_conversationMoved` / `conversationMoved`
- `L170-190`: `fun start(context: Context, title: String, prepare: suspend () -> Pair<String, Int>)`
- `L350-356`: `fun sendText(text: String): Boolean`
- `L547-549`: `m.user_speech != null` branch
- `L567`: `_conversationMoved.tryEmit(id)`

**Required edits:**
1. Add a `SharedFlow<String>` (e.g., `finalUserSpeech`) emitting `m.user_speech.text.trim()` when `!m.user_speech.interim && m.user_speech.text.isNotBlank()` at `L548`.
2. Add a parameter or flag `bridgeMode: Boolean = false` on `start(...)` (stored on `Session`):
   - When `bridgeMode == true`, do **not** emit `_conversationMoved` at `L567` (keeps the user on their Codex/OpenCode screen).
   - Also expose `val isBridgeCall: Boolean` in `AgyVoiceCall.State` so the UI knows whether the active call is attached to a non-AGY chat.
3. On `teardown(...)` / call end, call `HarnessVoiceBridge.detach()`.

---

### C. `app/src/main/java/ai/antigem/data/agent/agy/AgyChatBackend.kt`
Verified current anchor:
- `L1467-1490`: `suspend fun prepareVoiceCall(): Pair<String, Int>`

**Required edits:**
1. Add a sibling method `suspend fun prepareShadowVoiceCall(agent: AgentKind, chatId: String, workspaceUri: String, label: String): Pair<String, Int>`:
   - Maintains a persisted 1-to-1 mapping keyed by `"${agent.name}:$chatId"` -> `{ shadowCascadeId, hookVersion }` (so resuming a call in the same chat reuses its own shadow cascade, while a new chat always gets a fresh shadow cascade with zero cross-chat pollution).
   - Creates a hidden AGY cascade on the hub via `agyHubClient.startCascade(...)` using the lowest-cost Gemini Flash model enum available in `AgyHubClient` when no mapping exists yet or when the stored `hookVersion` is outdated.
   - Clears the mapping when the paired chat is deleted or when its shadow cascade no longer exists on the hub.
   - Sets a deterministic title prefix (e.g., `[voice-bridge] $label`) so sidebar filtering can hide it cleanly.
   - Does **not** call `startPersistentStream(id)` on the main screen (avoids replacing the Codex/OpenCode message list).
   - Returns `shadowCascadeId to flashPlanModelNumber`.
2. Do **not** alter `prepareVoiceCall()` for native AGY chats (`L1467-1490`).

---

### D. `app/src/main/java/ai/antigem/ui/chat/ChatScreen.kt`
Verified current anchors:
- `L467-468, 474`: `isOpenCodeChat`, `isCodexChat`, `isAgyChat`
- `L775-809`: `voiceCall`, `beginVoiceCall`, `voiceCallPermission`, `callWithMicPermission`, `onStartVoiceCall`
- `L824-826`: `conversationMoved.collect { id -> viewModel.selectConversation(id) }`
- `L850-852`: `LaunchedEffect(agyPickedModel, voiceCall.inCall)` model sync
- `L1336-1341`: `AgyVoiceChats.refresh` and `voiceCallItems` (native AGY only)
- `L3613-3614`: `onStartVoiceCall = if (isAgyChat) onStartVoiceCall else null`

**Required edits:**
1. Resolve the active non-AGY backend with a **read-only** `when (currentConv?.agent)` lookup (do **not** rename or modify `AgentChatBackend.kt` or any individual backend class):
   ```kotlin
   val bridgeBackend: AgentChatBackend? = when (currentConv?.agent) {
       AgentKind.CODEX -> viewModel.codexBackend
       AgentKind.OPENCODE -> viewModel.openCodeBackend
       AgentKind.CLAUDE -> viewModel.claudeBackend
       AgentKind.DSH -> viewModel.dshBackend
       AgentKind.LOCAL -> viewModel.localBackend
       else -> null
   }
   val supportsVoiceCall = isAgyChat || bridgeBackend != null
   ```
   This keeps Codex and OpenCode working today while automatically covering Claude Code, DeepSeek Harness, and Local once enabled or installed.
2. Update `beginVoiceCall`:
   - If `isAgyChat`: keep existing `AgyVoiceCall.start(context, title) { viewModel.agyBackend.prepareVoiceCall() }`.
   - Else if `bridgeBackend != null && currentConv != null`:
     - Attach `HarnessVoiceBridge.attach(currentConv.agent, currentConv.id, currentConv.workspaceUri, bridgeBackend)`.
     - Call `AgyVoiceCall.start(context, title, bridgeMode = true) { viewModel.agyBackend.prepareShadowVoiceCall(currentConv.agent, currentConv.id, currentConv.workspaceUri, title) }`.
3. Update `onStartVoiceCall` precondition check (`L799`):
   - Native AGY requires `systemConnectionState.canSend`.
   - Bridge mode also requires the AGY hub to be reachable (for `/voice/ws`), showing a clear toast if AGY server is stopped.
4. Guard `conversationMoved` collector (`L825`):
   - `if (!voiceCall.isBridgeCall) viewModel.selectConversation(id)`.
5. Guard `agyPickedModel` sync (`L851`):
   - `if (voiceCall.inCall && !voiceCall.isBridgeCall) AgyVoiceCall.setPlanModel(...)`.
6. Update `ChatInputBar` call site (`L3613`):
   - Change `onStartVoiceCall = if (isAgyChat) onStartVoiceCall else null` to:
     `onStartVoiceCall = if (supportsVoiceCall) onStartVoiceCall else null`.
7. Leave `L1336-1353` (`AgyVoiceChats`) scoped to `isAgyChat` for Phase 1 so we do not show empty AGY transcript lookups in Codex/OpenCode chats.

---

### E. `app/src/main/java/ai/antigem/ui/components/ChatInputBar.kt`
Verified current anchor:
- `L1377-1400`: Headphone icon button (`Icons.Rounded.HeadsetMic`)

**Required edits:**
- **None required** for Phase 1. The button already renders whenever `onStartVoiceCall != null && !isRecordingAudio && !isLiveDictating` and switches color/semantics based on `voiceCallActive`.

---

### F. Bundled Zero-Token Shadow Hook (Phase 2 — In Repo & APK)
To make zero-token interception a **distributable fork feature** (no manual VM setup, survives reinstalls and fresh instances):

1. **Commit hook files in the repo under Android assets** (automatically packaged into the APK):
   - `app/src/main/assets/voice-bridge/hooks.json`
   - `app/src/main/assets/voice-bridge/terminate.sh` (or inline `sh -c 'printf "{\"terminationBehavior\":\"terminate\"}\n"'` inside `hooks.json` so there is only a single tiny file to deploy!)
2. **Target path on the server**: `$HOME/.antigem/voice-bridge-ws/.agents/hooks.json`
   - Uses `$HOME` (not hardcoded `/home/antigem`) so it works for any username on any SSH VM or local Termux server.
   - Outside all project repos: zero git pollution, zero impact on normal AGY chats, works universally for Codex/OpenCode chats in any workspace.
3. **Self-healing auto-deploy inside `prepareShadowVoiceCall()`**:
   - Before calling `startCascade(...)`, check if `$HOME/.antigem/voice-bridge-ws/.agents/hooks.json` exists and matches the bundled asset (e.g., version/hash check).
   - If missing or outdated, run `mkdir -p "$HOME/.antigem/voice-bridge-ws/.agents"` and write the bundled `hooks.json` over the existing server connection.
   - Pass `$HOME/.antigem/voice-bridge-ws` (resolved on the server) as `workspaceUri` for the shadow cascade.
4. **Failure mode**:
   - `agy` treats missing/broken user hooks as **fail-open** (never crashes the app).
   - Per our live test on conversation `592cdf67-ca5b-44d8-8c30-4141d21b20a4`, `PreInvocation` hooks load on **new** chat sessions only, so `prepareShadowVoiceCall()` bumps/checks `hookVersion` in the per-chat mapping and creates a fresh shadow session for that `chatId` whenever `hooks.json` is newly deployed or updated.

---

## 4. Phased Implementation Plan

### Phase 1: UI Button + Bridge Core (Codex & OpenCode)
1. Leave the temporary `.agents/` test hook files untouched until verification is complete (clean up later when ready).
2. Add `HarnessVoiceBridge.kt` with `attach()`, `detach()`, `finalUserSpeech` forwarding, `isStreaming` completion watcher, and `toSpokenSummary()`.
3. Add `finalUserSpeech`, `bridgeMode`, and `isBridgeCall` to `AgyVoiceCall.kt`.
4. Add `prepareShadowVoiceCall()` to `AgyChatBackend.kt` (with Flash model selection).
5. Wire `supportsVoiceCall`, `beginVoiceCall`, `conversationMoved` guard, and `agyPickedModel` guard in `ChatScreen.kt`.

### Phase 2: Bundled Zero-Token Shadow Guard & UX Polish
1. Add `app/src/main/assets/voice-bridge/hooks.json` (committed to the repo and bundled into the APK).
2. Wire self-healing deployment into `prepareShadowVoiceCall()` targeting `$HOME/.antigem/voice-bridge-ws/.agents/hooks.json`.
3. Hide `[voice-bridge]` shadow chats from the sidebar chat list filter (same pattern as Jarvis hidden guest chats).
4. Add a subtle toast or voice-call subtitle showing the active harness (`Codex` / `OpenCode`) so the user always knows which model is executing tasks.

### Phase 3: Verification Checklist
Per `AGENTS.md`: **do not run `./gradlew` locally** (GitHub Actions builds debug APKs on push).
1. Run `python3 scripts/check_fork_locks.py` to confirm no locked package IDs, updater URLs, or `[FORK-UNSHACKLE]` markers were broken.
2. Check git diff carefully (`ChatScreen.kt`, `AgyVoiceCall.kt`, `AgyChatBackend.kt`, `HarnessVoiceBridge.kt`).
3. After CI builds and installs the debug APK on the Motorola Edge 70 Fusion:
   - Open a **Codex** chat -> confirm headphone button is visible next to the model pill.
   - Tap headphone button -> confirm Cleo/Fola connects without leaving the Codex chat.
   - Speak a short task (e.g., toggle flashlight or inspect a file) -> confirm prompt appears in the **Codex** chat and runs on Codex's model.
   - Confirm only a short spoken summary is read back (no code dump).
   - Repeat inside an **OpenCode** chat.
   - Check `/home/antigem/.gemini/antigravity-cli/cli.log` to confirm no Jarvis detour and zero heavy Gemini task calls.

---

## 5. Current Status (2026-12-19)

### Done (pushed to `origin/merge-test`, tip `e8717d5e`, `check_fork_locks.py` passes)
- **Phase 1: UI Button + Bridge Core**
  - Added `app/src/main/java/ai/antigem/data/voice/HarnessVoiceBridge.kt` (`attach()`, `detach()`, `finalUserSpeech` forwarding with 1.5s debounce, `isStreaming` completion watcher, 700-char cleaned summary with `"Full details are in the chat."` truncation cue).
  - Updated `app/src/main/java/ai/antigem/data/voice/AgyVoiceCall.kt` (`finalUserSpeech`, `bridgeMode`, `isBridgeCall`, `StartRequest` preserving `bridgeMode` across `retry()`, `noteBridgeEvent()`, `Bridge target:` logged at `00:00`, guarded `conversationMoved` / `rememberCallChat` / `AgyVoiceChats.refresh`, `HarnessVoiceBridge.detach()` on teardown).
  - Updated `app/src/main/java/ai/antigem/data/voice/AgyVoicePreferences.kt` (persisted 1-to-1 `hub|agent:chatId -> { cascadeId, hookVersion }` shadow mapping).
  - Updated `app/src/main/java/ai/antigem/data/agent/agy/AgyChatBackend.kt` (`resolveShadowFlashModelEnum()`, `prepareShadowVoiceCall()`).
  - Updated `app/src/main/java/ai/antigem/ui/chat/ChatScreen.kt` (`bridgeBackend`, `supportsVoiceCall`, guarded `attach()` / `beginVoiceCall`, `conversationMoved` and `agyPickedModel` guards, headphone button enabled for non-AGY chats).
- **Phase 2: Bundled Zero-Token Hook, Sidebar Visibility & Call Log**
  - Added `app/src/main/assets/voice-bridge/hooks.json` (inline POSIX `sh -c` outputting `{"terminationBehavior":"terminate"}\n`; verified live on device — `0` AGY task replies).
  - Added `AgyHubClient.writeFile()` delegate and `ensureShadowVoiceHook()` inside `AgyChatBackend.kt` to auto-deploy `hooks.json` to `$HOME/.antigem/voice-bridge-ws/.agents/hooks.json` (fails open).
  - Updated `app/src/main/java/ai/antigem/ui/drawer/ChatHistoryDrawer.kt` to keep shadow voice-bridge chats **visible** and **pinned to the bottom** (`VOICE_BRIDGE_GROUP` and `DateSection.VOICE_BRIDGE`, with inline comments).
  - Wired bridge routing events (`Bridge target:`, `Bridge -> <AGENT>:`, `Bridge <- <AGENT> (<modelId>): readback`, `Bridge (Jev): kept on Gemini -> ...`) directly into the **Call log** sheet.
- **Fixes & Hardening from Device Testing (`6dc51fd8`, `dd5e2e04`, `e8717d5e`)**
  - Fixed readback echo loop (`AgyVoiceCall.sendText(..., forwardToChat = false)`).
  - Stripped full `<!-- thought -->...<!-- /thought -->`, `<details>...</details>`, and HTML comment blocks in `HarnessVoiceBridge.toSpokenSummary()`.
  - Guarded `JarvisMcp.kt` (`NEED_ID` text + rejecting guessed `manager_id: "voice"` on `ACTING` tools unless `JarvisController.isVoiceChatBusy()` is true). Verified live via `/jarvis` MCP call.
  - Added bridge audio gate (`bridgeAudioOpenUntilMs`), `openBridgeAudio()`, `closeBridgeAudio()` (prevents stale trivia windows from leaking filler on routed tasks), and `playBridgeAck()` (`Chimes.pulse`).
  - Wired in-process Kotlin `JevMcp.call("jev_yes_no", ...)` input routing (`1.5s` timeout, fail-open to harness, threshold `0.35`, includes last 2 chat messages in `state`).
  - Wired `CrossHarnessLinks.refresh()` into `AgyChatBackend.syncAgyConversations()` and `ChatViewModel.onAppForegrounded()` so `chat-links.json` actually refreshes.
  - Installed mechanical `/home/antigem/bin/delegate` (symlinked at `/home/antigem/.local/bin/delegate`) for direct `codex exec` / `opencode run` handoffs with automatic `chat-links.json` linking (verified on both Codex and OpenCode).

### Pending (verify on `e8717d5e` debug APK)
- Install the new `e8717d5e` debug APK once GitHub Actions finishes.
- Verify on device:
  - **Cross-harness nesting:** confirm `01a28e1c-7885-7f52-a4f6-99ac6e503bbc` and `ses_d71a20930ffej6kxKRpGfI6CIL` nest under `2ef5e9c9-1d7a-4fdd-ba23-9b77838b40c8` in the sidebar.
  - **Jev routing + chime + audio gate:** trivial Q&A (`"What is 2 + 2?"`) stays on Gemini Live (`Bridge (Jev): kept on Gemini`); device/coding task plays `Chimes.pulse`, stays silent while executing, and reads back only the cleaned final reply (no thought monologue, no premature *"I can't do that"*).
  - **Back-to-back turn check:** trivia followed immediately by a task closes the stale audio window cleanly.
- Remove temporary `.agents/` test hook files only after the user asks to clean them up.

### Intentionally Deferred (post-test follow-ups)
- Auto-saving the phone-side **Call log** to disk on call end (currently in-memory only during the live call).
- Evaluating whether to keep or revert DeepFilterNet (`b24968eb`, +28 MiB APK) after noisy-environment testing.
- Auto-clearing or recreating a shadow mapping if the paired chat is deleted or its shadow cascade is removed server-side.
- Separate AGY-hub reachability check vs. non-AGY backend readiness inside `onStartVoiceCall`.
- Optional in-call harness + model selector UI (e.g., inside the Voice sheet or subtitle chip).
- Extending `VoiceCallLauncher` (tile/shortcut) beyond AGY-only `lastCallChat`.
- Adding `scripts/check_fork_locks.py` checks for the new multi-harness voice-bridge files once verified on device.

---

## 6. Cross-Harness Sub-Chat Nesting & Mechanical Delegation (2026-12-19)

### Shipped (`F2.1.0` / commit `7ec59d60`, CI run `50473343185`)
- **Direct CLI handoff proven**: running `codex exec` from shell wrote straight into Codex's native session store and automatically appeared as a real, visible, resumable chat in AntiGem (`gpt-6-luna`, session `01a28db4-f44a-7f90-8161-c9987a10b1e1`) with **2 model calls total** and zero Jarvis/MCP overhead.
- **Cross-harness parent-child nesting** (no new UI components, reuses the existing `[1 ^]` fork/sub-chat row):
  - Added `app/src/main/java/ai/antigem/data/agent/CrossHarnessLinks.kt` reading `$HOME/.antigem/chat-links.json` (`{ "<childId>": "<parentId>" }`) over `AgyHubClient.readFileAsBase64`, throttled to 3s.
  - Wired `CrossHarnessLinks.refresh(agyHubClient, force = force)` into `ChatViewModel.syncAgyConversations()`.
  - Updated `ChatHistoryDrawer.kt` (`archivedIds`, `subagentsByParent`, `topLevelChats`, and `LaunchedEffect(currentConversationId)`) to resolve `CrossHarnessLinks.effectiveParentId(conv, crossHarnessParents)` with cycle guard.

### Design Principle
- Default behavior stays in the **same harness** when the user says something vague like "give this to another agent".
- Cross-harness delegation happens only when the user explicitly names another harness (`codex`, `opencode`, `claude`).
- Avoid bloated global rules/prompts; keep linking **mechanical** via a lightweight CLI wrapper (e.g. `/home/antigem/bin/delegate`) that:
  1. Reads the caller's chat ID from env.
  2. Runs the target CLI (`codex exec`, `opencode run`, `claude -p`).
  3. Parses the child session ID from CLI output.
  4. Atomically writes `"<childId>": "<parentId>"` to `$HOME/.antigem/chat-links.json`.

### Next (after CI run `50473343185` installs)
1. Install the `F2.1.0` APK (`7ec59d60`).
2. Test voice bridge on Codex and OpenCode chats (Phase 3 checklist above).
3. Test cross-harness nesting by mapping `01a28db4-f44a-7f90-8161-c9987a10b1e1` to a parent chat ID in `/home/antigem/.antigem/chat-links.json`, refreshing conversations, and confirming it nests under the parent with the existing `[1 ^]` row.
4. Tighten `CrossHarnessLinks.refresh()` trigger only if there is noticeable delay before nesting snaps in.
5. Build the mechanical `/home/antigem/bin/delegate` wrapper once nesting is verified on device.
