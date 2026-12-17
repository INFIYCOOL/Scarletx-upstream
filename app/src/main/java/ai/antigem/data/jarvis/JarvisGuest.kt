package ai.antigem.data.jarvis

import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.model.ChatAttachment
import ai.antigem.i18n.L
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Jarvis called into a normal chat: the user types "/jarvis …" and Jarvis answers in that same conversation.
 *
 * The guest is a Jarvis manager of its own ([JarvisManagers.registerGuest]) with one hidden chat, reused for every
 * question in that conversation, so each chat has its own Jarvis memory. The hidden chat is an implementation detail:
 * it is not listed in the sidebar ([ChatViewModel] filters it out), and the user sees one chat with the agent's own
 * messages plus Jarvis' replies tagged as Jarvis. The turn itself runs through [JarvisTasks] — the same machinery
 * Jarvis' own tasks use — so the hidden chat is created, watched and read exactly like a task; only its news is
 * delivered nowhere. When the turn ends, its reply is added to the user's chat by [JarvisChatNotes].
 *
 * Jarvis is a second worker in the same chat: the chat's agent keeps working on its own messages, and Jarvis answers
 * the ones typed with the trigger (/jarvis). Nothing is stopped and no separate chat is switched to; both are
 * visible in the conversation, tagged apart.
 */
object JarvisGuest {
    /** Chats whose autopilot the user stopped (the loop checks it between rounds). */
    private val autopilotCancel = ConcurrentHashMap.newKeySet<String>()
    /** Chats with an autopilot loop running right now (so a second command does not start a second loop). */
    private val autopilotRunning = ConcurrentHashMap.newKeySet<String>()

    /** How long one answer may take before the guest gives up waiting (the turn itself keeps running). */
    private const val TURN_TIMEOUT_MS = 20 * 60_000L
    /** How long autopilot waits for the guest's adopted task in the user's chat before the next round. */
    private const val ADOPTED_WAIT_MS = 10 * 60_000L
    private const val POLL_MS = 1500L

    /**
     * What the coordinator does in the real app: hidden task, notes, status, voice. Declared before [coordinator]:
     * object properties initialize in declaration order, and the coordinator takes this in its constructor.
     */
    private val env = object : TurnCoordinator.Env {
        override fun busyPolicy(): String = JarvisPreferences.inChatBusy.value
        override fun refusedNote(): String = L.jarvis.inChat.stillWorking
        override fun queuedNote(): String = L.jarvis.inChat.queued
        override fun workingStatus(): String = L.jarvis.inChat.working
        override fun failedNote(e: Exception): String = L.jarvis.inChat.failed(e.message ?: "")
        override fun note(chatId: String, text: String) = JarvisChatNotes.add(chatId, text)
        override fun status(chatId: String, text: String?) = JarvisManagers.setStatus(JarvisManagers.guestKey(chatId), text)
        override fun speak(text: String) {
            // Settings → Jarvis → In-chat: read the answer out loud too (off by default)
            if (JarvisPreferences.inChatSpeak.value) JarvisController.announce(text)
        }
        override suspend fun start(chatId: String, request: TurnCoordinator.Request): String {
            val key = JarvisManagers.guestKey(chatId)
            val agent = agentFor(chatId) ?: return ""
            val note = brief(chatId, request.attachments)
            val existing = JarvisManagers.guestFor(chatId)?.guestChatId?.takeIf { it.isNotBlank() }
            val reusable = existing?.takeIf { JarvisTasks.find(it) != null }
            return if (reusable != null) {
                // the hidden chat already has an answer: send the follow-up to it
                JarvisTasks.reply(reusable, request.text, interrupt = false, brief = note)
                reusable
            } else {
                // a new hidden chat
                JarvisTasks.start(
                    agent = agent,
                    goal = request.text,
                    title = null,
                    modelId = null,
                    projectPath = workspaceOf(chatId),
                    owner = key,
                    brief = note
                ).id.also { JarvisManagers.setGuestChat(chatId, it) }
            }
        }
        override suspend fun await(taskId: String): String = awaitAnswer(taskId)
        override suspend fun stop(taskId: String) {
            runCatching { JarvisTasks.stop(taskId) }
        }
    }

    /** The one-turn-at-a-time core; [env] wires it to the real Jarvis machinery (see [TurnCoordinator]). */
    private val coordinator = TurnCoordinator(JarvisController.scopeForDrivers, env) // [FORK-UNSHACKLE]

    /** What autopilot needs from the real mission store, the chat and the settings (see [AutopilotRunner]). */
    // [FORK-UNSHACKLE] autopilot rounds share the chat's single turn
    private val autopilotEnv = object : AutopilotRunner.Env {
        override fun begin(chatId: String, goal: String): Boolean {
            val key = JarvisManagers.guestKey(chatId)
            val existing = JarvisManagers.guestFor(chatId)
            val resume = goal.equals("resume", ignoreCase = true) && existing != null &&
                !existing.mission.isEmpty && existing.mission.status != "done"
            if (resume) JarvisManagers.setAutopilot(key, true) else JarvisManagers.setMission(key, goal, "", emptyList(), true)
            return resume
        }
        override fun mission(chatId: String): AutopilotRunner.Env.Mission? {
            val m = JarvisManagers.guestFor(chatId) ?: return null
            return AutopilotRunner.Env.Mission(m.mission.status, m.mission.autopilot)
        }
        override fun prompt(chatId: String, round: Int, goal: String, resumed: Boolean): String {
            if (round == 0 && !resumed) return goal
            val m = JarvisManagers.guestFor(chatId) ?: return goal
            return buildString {
                append("Autopilot round ${round + 1}: the mission is not done. ")
                m.mission.steps.filter { it.status != "done" }.take(6).forEach { append("Open step ${it.n}: ${it.text}. ") }
                append("Take the next step now, verify it, then update the mission with jarvis_mission_update. ")
                append("If done_when is met, call jarvis_mission_update(status=\"done\", autopilot=false).")
            }
        }
        override fun cancelled(chatId: String): Boolean = chatId in autopilotCancel
        override fun maxRounds(): Int = JarvisPreferences.autopilotMaxNudges.value.coerceIn(1, 20)
        override suspend fun awaitAdopted(chatId: String) {
            val key = JarvisManagers.guestKey(chatId)
            val deadline = System.currentTimeMillis() + ADOPTED_WAIT_MS
            while (chatId !in autopilotCancel && System.currentTimeMillis() < deadline) {
                val t = JarvisTasks.find(chatId) ?: return
                if (t.owner != key || !t.active || t.state == JarvisTasks.State.STALLED) return
                delay(POLL_MS)
            }
        }
        override fun finish(chatId: String, outcome: AutopilotRunner.Outcome, rounds: Int, error: String?) {
            val key = JarvisManagers.guestKey(chatId)
            // autopilot off on every exit; at the limit the mission itself stays active so it can be resumed
            JarvisManagers.setAutopilot(key, false)
            val text = when (outcome) {
                AutopilotRunner.Outcome.FINISHED -> "Autopilot finished after $rounds round(s)."
                AutopilotRunner.Outcome.STOPPED -> "Autopilot stopped after $rounds round(s)."
                AutopilotRunner.Outcome.LIMIT -> "Autopilot paused after $rounds round(s); the mission is still active. " +
                    "Run ${AUTOPILOT_TRIGGER} resume to continue."
                AutopilotRunner.Outcome.FAILED -> "Autopilot failed after $rounds round(s): ${error ?: "unknown error"}."
            }
            JarvisChatNotes.add(chatId, text)
        }
    }

    /** The autopilot loop over the same turn coordinator (see [AutopilotRunner]). */
    private val autopilotRunner = AutopilotRunner(coordinator, autopilotEnv)

    /**
     * "/jarvis …" typed in [chatId]. Runs in the background; the answer lands in the chat by itself. The chat's own
     * agent is not stopped: it keeps working on its own messages, and Jarvis answers this one. Plain messages stay
     * with the chat's agent; use /jarvis again to ask Jarvis. "/jarvis stop" stops Jarvis' answer.
     */
    fun ask(chatId: String, text: String, attachments: List<ChatAttachment> = emptyList()) {
        if (chatId.isBlank() || text.isBlank()) return
        val agent = agentFor(chatId)
        if (agent == null) {
            JarvisChatNotes.add(chatId, L.jarvis.inChat.noAgent)
            return
        }
        if (agent == AgentKind.LOCAL) {
            JarvisChatNotes.add(chatId, L.jarvis.inChat.localChat)
            return
        }
        JarvisManagers.registerGuest(chatId, agent)
        JarvisController.scopeForDrivers.launch {
            coordinator.ask(chatId, TurnCoordinator.Request(text.trim(), attachments))
        }
    }

    /** Stops the guest's running turn in [chatId] (the strip's Stop button or /jarvis stop); also cancels autopilot. */
    fun stop(chatId: String) {
        autopilotCancel += chatId
        coordinator.stop(chatId, L.jarvis.inChat.stopped)
    }

    /** "/jarvis-autopilot stop": cancels autopilot, stops its current turn and turns the mission's autopilot off. */
    fun stopAutopilot(chatId: String) {
        autopilotCancel += chatId
        coordinator.stop(chatId, L.jarvis.inChat.stopped)
        JarvisManagers.guestFor(chatId)?.let { JarvisManagers.setAutopilot(it.key, false) }
        // when a loop is running it reports "stopped" itself as it exits; otherwise say so right away
        if (chatId !in autopilotRunning) JarvisChatNotes.add(chatId, "Autopilot stopped.")
    }

    /** Whether Jarvis is answering in [chatId] right now. */
    fun isWorking(chatId: String?): Boolean = coordinator.isWorking(chatId)

    /** Waits for the guest's turn to end and returns its reply (or why it has none). */
    private suspend fun awaitAnswer(guestChatId: String): String {
        val deadline = System.currentTimeMillis() + TURN_TIMEOUT_MS
        var task = JarvisTasks.find(guestChatId)
        while (task != null && task.active && task.state != JarvisTasks.State.STALLED && System.currentTimeMillis() < deadline) {
            delay(POLL_MS)
            task = JarvisTasks.find(guestChatId)
        }
        task ?: return L.jarvis.inChat.nothing
        return when {
            task.result.isNotBlank() -> task.result
            task.state == JarvisTasks.State.FAILED -> L.jarvis.inChat.failed(task.note)
            task.state == JarvisTasks.State.STALLED -> L.jarvis.inChat.stalled
            task.active -> L.jarvis.inChat.stillWorking
            else -> L.jarvis.inChat.nothing
        }
    }

    /**
     * What the guest is told in front of the user's question: who it is here, the recent conversation of the chat it
     * was called into, and the Jarvis guide (the whole one the first time, the short note after), so it knows its
     * tools and never has to look anything up.
     */
    private fun brief(chatId: String, attachments: List<ChatAttachment>): String {
        val key = JarvisManagers.guestKey(chatId)
        val m = JarvisManagers.guestFor(chatId)
        val boot = m == null || m.bootFor != JarvisSkill.managerVersion
        val ctx = JarvisSkill.liveContext("typed in the chat", key)
        val note = if (boot) JarvisSkill.managerBootPack(key, ctx) else JarvisSkill.managerPreamble(key, ctx)
        if (boot) JarvisManagers.update(key) { it.copy(bootFor = JarvisSkill.managerVersion) }
        val title = JarvisController.vm.allConversations.value.firstOrNull { it.id == chatId }?.title
            ?.takeIf { it.isNotBlank() && it != "New Chat" }?.let { "\"$it\"" } ?: "the user's chat"
        return buildString {
            append("You are Jarvis, called into $title with \"${trigger()} …\".\n")
            val chat = chatContext(chatId, attachments)
            if (chat.isNotBlank()) {
                append("\n").append(chat).append("\n")
            }
            append("Answer THAT question as your reply, briefly and plainly: no markdown, no lists, no code, no file paths. ")
            append("This is typed, not spoken: never call jarvis_speak or jarvis_ask, just write the answer. ")
            append("Use your jarvis_mcp tools when the user asks you to do something in the app. Never wait or poll for work: start it, say so, end the turn.\n\n")
            append(note)
        }
    }

    /**
     * A compact, rolling window of the chat Jarvis was called into, so a guest does not start from a blank slate:
     * the user's and the chat agent's recent messages (Jarvis' own earlier answers live in the guest's hidden chat and
     * are not repeated), the attached files, and a hard character budget. Empty when the chat is not the one on screen.
     */
    private fun chatContext(chatId: String, attachments: List<ChatAttachment>): String {
        val vm = JarvisController.vm
        if (vm.currentConversation.value?.id != chatId) return ""
        val conv = vm.allConversations.value.firstOrNull { it.id == chatId } ?: return ""
        val history = vm.messages.value
            .filter { it.author != JarvisChatNotes.AUTHOR && (it.content.isNotBlank() || it.toolCalls.isNotEmpty()) }
            .takeLast(40)
        return JarvisContext.format(
            title = conv.title,
            agent = conv.agent,
            project = conv.workspaceUri.removePrefix("file://").trimEnd('/').takeIf { it.isNotBlank() },
            history = history,
            attachments = attachments,
            cloud = conv.isCloud
        )
    }

    /** The agent a guest runs on: the chat's own agent, or Jarvis' agent when the user chose that. */
    private fun agentFor(chatId: String): AgentKind? {
        if (JarvisPreferences.inChatAgent.value == "jarvis") return JarvisPreferences.agentKind
        val vm = JarvisController.vm
        return vm.allConversations.value.firstOrNull { it.id == chatId }?.agent
            ?: vm.currentConversation.value?.takeIf { it.id == chatId }?.agent
    }

    /** The folder the guest's hidden chat works in (the user's chat's project, else the active one). */
    private fun workspaceOf(chatId: String): String? {
        val vm = JarvisController.vm
        val uri = vm.allConversations.value.firstOrNull { it.id == chatId }?.workspaceUri
            ?: vm.currentConversation.value?.takeIf { it.id == chatId }?.workspaceUri
        val path = uri?.removePrefix("file://")?.takeIf { it.isNotBlank() }
            ?: ai.antigem.data.daemon.IdeDaemonManager.activeProject.value?.path
            ?: ai.antigem.data.local.LocalEnvironmentManager.getHomeDir(JarvisController.app).absolutePath
        return path.removePrefix("file://")
    }

    /** The command word (Settings → Jarvis → In-chat), with the default when the user cleared it. */
    fun trigger(): String = JarvisPreferences.inChatTrigger.value.trim().ifBlank { DEFAULT_TRIGGER }

    const val DEFAULT_TRIGGER = "/jarvis"

// [FORK-UNSHACKLE] The command that lets Jarvis take over a chat and work to a goal.
    const val AUTOPILOT_TRIGGER = "/jarvis-autopilot"

    /** The user's goal after "/jarvis-autopilot", or null when [text] is not that command. */
    fun parseAutopilot(text: String): String? {
        val t = text.trim()
        val word = AUTOPILOT_TRIGGER
        if (!t.startsWith(word, ignoreCase = true)) return null
        val rest = t.substring(word.length)
        if (rest.isNotEmpty() && !rest.first().isWhitespace()) return null
        return rest.trim()
    }

    /**
     * [FORK-UNSHACKLE] "/jarvis-autopilot <goal>": sets a mission on the chat's guest manager and keeps Jarvis working
     * (bounded by autopilotMaxNudges) until it marks the mission done, turns autopilot off, or the user stops it.
     * "/jarvis-autopilot resume" continues the stored active mission instead of starting a new one.
     */
    fun autopilot(chatId: String, goal: String) {
        if (chatId.isBlank() || goal.isBlank()) return
        val trimmed = goal.trim()
        // "resume" only continues a stored unfinished mission; never start a new mission literally named "resume"
        val stored = JarvisManagers.guestFor(chatId)?.mission
        if (trimmed.equals("resume", ignoreCase = true) &&
            (stored == null || stored.isEmpty || stored.status == "done")) {
            JarvisChatNotes.add(chatId, "There is no unfinished mission to resume in this chat.")
            return
        }
        if (!autopilotRunning.add(chatId)) {
            JarvisChatNotes.add(chatId, "Autopilot is already running in this chat.")
            return
        }
        autopilotCancel -= chatId
        JarvisController.scopeForDrivers.launch {
            try {
                runCatching { runAutopilot(chatId, trimmed) }
            } finally {
                autopilotRunning -= chatId
            }
        }
    }

    private suspend fun runAutopilot(chatId: String, goal: String) {
        val agent = agentFor(chatId)
        if (agent == null) { JarvisChatNotes.add(chatId, L.jarvis.inChat.noAgent); return }
        if (agent == AgentKind.LOCAL) { JarvisChatNotes.add(chatId, L.jarvis.inChat.localChat); return }
        JarvisManagers.registerGuest(chatId, agent)
        autopilotRunner.run(chatId, goal)
    }

    /** The user's question with the trigger taken off, or null when [text] is not a guest command. */
    fun parse(text: String): String? {
        val t = text.trim()
        val word = trigger()
        if (!t.startsWith(word, ignoreCase = true)) return null
        val rest = t.substring(word.length)
        // the word must stand on its own: "/jarvisstop" is not the command
        if (rest.isNotEmpty() && !rest.first().isWhitespace()) return null
        return rest.trim()
    }

    // ------------------------------------------------------------------ the pure decision

    /** What a message typed into a chat is (see [command]): where it goes and with what payload. */
    sealed interface Command {
        /** Belongs to the chat's agent: not a Jarvis command, or in-chat Jarvis is turned off (passthrough). */
        object AgentMessage : Command
        /** "/jarvis <question>". */
        data class Question(val text: String) : Command
        /** "/jarvis-autopilot <goal>". */
        data class Autopilot(val goal: String) : Command
        /** "/jarvis stop". */
        object Stop : Command
        /** "/jarvis-autopilot stop": stops Jarvis' answer and the autopilot. */
        object StopAutopilot : Command
        /** "/jarvis" alone. */
        object Usage : Command
        /** "/jarvis-autopilot" alone. */
        object AutopilotUsage : Command
    }

    /**
     * The one decision a typed message goes through (pure, no state but the trigger preference): what it is and who
     * handles it. With in-chat Jarvis off, everything is [Command.AgentMessage] — a `/jarvis` line then reaches the
     * chat's agent as ordinary text instead of being swallowed, so nothing of the user's message is lost.
     */
    fun command(text: String, inChatEnabled: Boolean = JarvisPreferences.inChatEnabled.value): Command {
        if (!inChatEnabled) return Command.AgentMessage
        parseAutopilot(text)?.let { goal ->
            return when {
                goal.isEmpty() -> Command.AutopilotUsage
                goal.equals("stop", ignoreCase = true) -> Command.StopAutopilot
                else -> Command.Autopilot(goal)
            }
        }
        val q = parse(text) ?: return Command.AgentMessage
        return when {
            q.isEmpty() -> Command.Usage
            q.equals("stop", ignoreCase = true) -> Command.Stop
            else -> Command.Question(q)
        }
    }
}