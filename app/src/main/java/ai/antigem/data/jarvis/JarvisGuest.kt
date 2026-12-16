package ai.antigem.data.jarvis

import ai.antigem.domain.model.AgentKind
import ai.antigem.i18n.L
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * Jarvis called into a normal chat: the user types "/jarvis …" and Jarvis answers in that same conversation.
 *
 * The guest is a Jarvis manager of its own ([JarvisManagers.registerGuest]) with one hidden chat, reused for every
 * question in that conversation, so each chat has its own Jarvis memory. The turn itself runs through [JarvisTasks] —
 * the same machinery Jarvis' own tasks use — so the hidden chat is created, watched and read exactly like a task; only
 * its news is delivered nowhere (a guest is not a chat anybody looks at). When the turn ends, its reply is added to the
 * user's chat by [JarvisChatNotes], tagged so the chat shows it apart from the agent's own replies.
 */
object JarvisGuest {
    /** chat id → the question waiting for the running turn (the "queue" busy policy). */
    private val pending = ConcurrentHashMap<String, String>()
    /** chat id → the hidden chat the running turn works in. */
    private val running = ConcurrentHashMap<String, String>()
    /** Chats whose autopilot the user stopped (the loop checks it between rounds). */
    private val autopilotCancel = ConcurrentHashMap.newKeySet<String>()

    /** How long one answer may take before the guest gives up waiting (the turn itself keeps running). */
    private const val TURN_TIMEOUT_MS = 20 * 60_000L
    private const val POLL_MS = 1500L

    /** "/jarvis …" typed in [chatId]. Runs in the background; the answer lands in the chat by itself. */
    fun ask(chatId: String, text: String) {
        if (chatId.isBlank() || text.isBlank()) return
        JarvisController.scopeForDrivers.launch { run(chatId, text.trim()) }
    }

    /** Stops the guest's running turn in [chatId] (the "stop" button on its chip). */
    fun stop(chatId: String) {
        autopilotCancel += chatId
        val id = running.remove(chatId) ?: JarvisManagers.guestFor(chatId)?.guestChatId?.takeIf { it.isNotBlank() } ?: return
        JarvisManagers.setStatus(JarvisManagers.guestKey(chatId), null)
        JarvisController.scopeForDrivers.launch { runCatching { JarvisTasks.stop(id, quiet = true) } }
    }

    /** Whether Jarvis is answering in [chatId] right now. */
    fun isWorking(chatId: String?): Boolean =
        !chatId.isNullOrBlank() && running.containsKey(chatId)

    private suspend fun run(chatId: String, text: String) {
        val key = JarvisManagers.guestKey(chatId)
        val agent = agentFor(chatId)
        if (agent == null) {
            JarvisChatNotes.add(chatId, L.jarvis.inChat.noAgent)
            return
        }
        if (agent == AgentKind.LOCAL) {
            JarvisChatNotes.add(chatId, L.jarvis.inChat.localChat)
            return
        }
        // one question at a time: the next one waits (or is refused) until this answer is in the chat
        val busy = running[chatId]
            ?: JarvisManagers.guestFor(chatId)?.guestChatId?.takeIf { JarvisTasks.find(it)?.active == true }
        if (busy != null) {
            when (JarvisPreferences.inChatBusy.value) {
                "refuse" -> JarvisChatNotes.add(chatId, L.jarvis.inChat.stillWorking)
                else -> {
                    pending[chatId] = text
                    JarvisChatNotes.add(chatId, L.jarvis.inChat.queued)
                }
            }
            return
        }

        JarvisManagers.registerGuest(chatId, agent)
        JarvisManagers.setStatus(key, L.jarvis.inChat.working)
        try {
            val note = brief(chatId)
            val existing = JarvisManagers.guestFor(chatId)?.guestChatId?.takeIf { it.isNotBlank() }
            val guestChatId = if (existing != null && JarvisTasks.find(existing) != null) {
                JarvisTasks.reply(existing, text, interrupt = false, brief = note)
                existing
            } else {
                JarvisTasks.start(
                    agent = agent,
                    goal = text,
                    title = null,
                    modelId = null,
                    projectPath = workspaceOf(chatId),
                    owner = key,
                    brief = note
                ).id.also { JarvisManagers.setGuestChat(chatId, it) }
            }

            running[chatId] = guestChatId
            val answer = awaitAnswer(guestChatId)
            JarvisChatNotes.add(chatId, answer)
            // Settings → Jarvis → In-chat: read the answer out loud too (off by default)
            if (JarvisPreferences.inChatSpeak.value) JarvisController.announce(answer)
        } catch (e: Exception) {
            JarvisChatNotes.add(chatId, L.jarvis.inChat.failed(e.message ?: ""))
        } finally {
            running.remove(chatId)
            JarvisManagers.setStatus(key, null)
        }
        // the "queue" busy policy: the question typed while this one was answered goes now
        pending.remove(chatId)?.let { ask(chatId, it) }
    }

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
     * What the guest is told in front of the user's question: who it is here, and the Jarvis guide (the whole one the
     * first time, the short note after), so it knows its tools and never has to look anything up.
     */
    private fun brief(chatId: String): String {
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
            append("Answer THAT question as your reply, briefly and plainly: no markdown, no lists, no code, no file paths. ")
            append("This is typed, not spoken: never call jarvis_speak or jarvis_ask, just write the answer. ")
            append("Use your jarvis_mcp tools when the user asks you to do something in the app. Never wait or poll for work: start it, say so, end the turn.\n\n")
            append(note)
        }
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

    /** [FORK-UNSHACKLE] The command that lets Jarvis take over a chat and work to a goal. */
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
     */
    fun autopilot(chatId: String, goal: String) {
        if (chatId.isBlank() || goal.isBlank()) return
        autopilotCancel -= chatId
        JarvisController.scopeForDrivers.launch { runCatching { runAutopilot(chatId, goal.trim()) } }
    }

    private suspend fun runAutopilot(chatId: String, goal: String) {
        val key = JarvisManagers.guestKey(chatId)
        val agent = agentFor(chatId)
        if (agent == null) { JarvisChatNotes.add(chatId, L.jarvis.inChat.noAgent); return }
        if (agent == AgentKind.LOCAL) { JarvisChatNotes.add(chatId, L.jarvis.inChat.localChat); return }
        JarvisManagers.registerGuest(chatId, agent)
        JarvisManagers.setMission(key, goal, "", emptyList(), true)
        val max = JarvisPreferences.autopilotMaxNudges.value.coerceIn(1, 20)
        var round = 0
        while (round < max && chatId !in autopilotCancel) {
            val m = JarvisManagers.guestFor(chatId) ?: break
            if (!m.mission.autopilot || m.mission.status != "active") break
            val prompt = if (round == 0) goal else buildString {
                append("Autopilot round ${round + 1}: the mission is not done. ")
                m.mission.steps.filter { it.status != "done" }.take(6).forEach { append("Open step ${it.n}: ${it.text}. ") }
                append("Take the next step now, verify it, then update the mission with jarvis_mission_update. ")
                append("If done_when is met, call jarvis_mission_update(status=\"done\", autopilot=false).")
            }
            run(chatId, prompt)
            round++
        }
        JarvisManagers.setAutopilot(key, false)
        JarvisChatNotes.add(chatId, "Autopilot finished after $round round(s).")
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
}