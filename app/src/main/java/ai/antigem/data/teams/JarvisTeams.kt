package ai.antigem.data.teams

import ai.antigem.data.teams.chats.ChatEngine
import ai.antigem.data.teams.safety.TeamNeeds
import ai.antigem.data.teams.tasks.TaskEngine
import kotlinx.coroutines.launch

/**
 * What Jarvis can do with Teams (docs/teams/11-phases.md, Phase 7): see who is who and what waits on the user, hand the
 * user's request to a member or team, answer a Needs-you item. Only when the user asks Jarvis; nothing runs by itself.
 */
object JarvisTeams {
    private val c get() = TeamCore

    fun overview(): String {
        if (!c.attached) return "Teams is not ready yet (open the app first)."
        val members = c.members.value
        if (members.isEmpty()) return "Teams has no members yet. The user can make some on the Teams page (Teams → New)."
        return buildString {
            appendLine("Members:")
            members.forEach { m ->
                appendLine("- ${m.name}${if (m.role.isNotBlank()) " · ${m.role}" else ""} · ${ai.antigem.data.teams.health.MemberHealth.agentName(m.agentKind)} · ${c.stateLine(m.id)}")
            }
            c.teams.value.takeIf { it.isNotEmpty() }?.let { ts ->
                appendLine("Teams:")
                ts.forEach { t -> appendLine("- ${t.name} (lead ${c.member(t.lead)?.name ?: "none"}): ${t.members.mapNotNull { c.member(it)?.name }.joinToString()}") }
            }
            val open = c.db.tasks().filter { !it.settled }
            appendLine(if (open.isEmpty()) "Open tasks: none." else "Open tasks:")
            open.take(10).forEach { appendLine("- #${it.num} ${it.title} · ${TaskEngine.nameOf(it.owner)} · ${TaskEngine.statusWord(it.status)}") }
            val needs = TeamNeeds.items.value
            appendLine(if (needs.isEmpty()) "Needs you: nothing." else "Needs you (answer with jarvis_teams_answer id=…):")
            needs.forEach { n -> appendLine("- id=${n.id} · ${n.kind} · ${c.member(n.memberId)?.name ?: "Teams"}: ${n.text.take(200).replace('\n', ' ')} (${n.why})") }
        }.trim()
    }

    /** The user's request to [to] (a member or team): as a task (default) or a message. Returns at once. */
    fun send(to: String, text: String, asTask: Boolean, title: String?): Result<String> = runCatching {
        check(c.attached) { "Teams is not ready yet" }
        require(text.isNotBlank()) { "text is empty" }
        val key = to.trim().removePrefix("@")
        val team = c.teams.value.firstOrNull { it.name.replace(" ", "").equals(key.replace(" ", ""), true) }
        val member = if (team == null) c.member(key) else null
        require(team != null || member != null) { "Nobody and no team is called \"$to\". Members: ${c.members.value.joinToString { it.name }}." }
        val chat = (team?.id ?: member?.teams?.firstOrNull())?.let { tid -> c.chats().firstOrNull { it.kind == ChatKind.TEAM && it.teamId == tid } }
        if (asTask) {
            val t = TaskEngine.create(TaskEngine.NewTask(requester = "user", requesterSession = null, to = team?.id ?: member!!.id,
                title = title.orEmpty(), brief = text.trim(), cardChat = chat?.id, userWords = text.trim())).getOrThrow()
            "Task #${t.num} \"${t.title}\" given to ${TaskEngine.nameOf(t.owner)}" +
                (chat?.let { " (its card and report are in the ${it.title} chat)" } ?: " (its report is on the task page in Teams)") + "."
        } else if (team != null) {
            val ch = chat ?: error("${team.name} has no team chat")
            ChatEngine.postUser(ch.id, text.trim())
            "Posted in the ${ch.title} chat; ${c.member(team.lead)?.name ?: "the lead"} answers there."
        } else {
            val m = member!!
            c.scope.launch { runCatching { c.dm(m.id, text.trim(), listed = true) } }
            "Sent to ${m.name} in their DM; the answer shows there (and as a notification per the user's settings)."
        }
    }

    /** Answers one Needs-you item ([action]: approve / deny / always / accept / no / answer / allow / decline / raise / wait). */
    fun answer(id: String, action: String, text: String?): Result<String> = runCatching {
        val item = TeamNeeds.items.value.firstOrNull { it.id == id } ?: error("No such item (it may be answered already). Call jarvis_teams for the list.")
        TeamNeeds.answer(item, action.trim().lowercase(), text?.takeIf { it.isNotBlank() })
        "Done."
    }

    /** Answer a Needs-you item from a routine-generated task (Jarvis acts on behalf of the member). Only routine needs. */
    fun answerRoutineNeed(needId: String, action: String, text: String?): Result<String> = runCatching {
        check(c.attached) { "Teams is not ready yet" }
        val item = TeamNeeds.items.value.firstOrNull { it.id == needId } ?: error("No such need (it may be answered already).")
        val task = item.taskId?.let { c.db.task(it) } ?: error("No task for need.")
        if (task.routineId == null) error("Not a routine-generated need.")
        TeamNeeds.answer(item, action.trim().lowercase(), text?.takeIf { it.isNotBlank() })
        "Done."
    }

    /**
// [FORK-UNSHACKLE] Jarvis controls Teams: one entry point over TeamCore's existing operations (docs/teams).
     * [action]: create, delete, assign, steer, message, stop, resume, add_members, remove_members, set_lead.
     * [team]: a team name. [members], [text], [lead]: as the action needs. Returns a short result line.
     */
    fun manage(action: String, team: String?, members: List<String>?, text: String?, lead: String?): Result<String> = runCatching {
        check(c.attached) { "Teams is not ready yet" }
        val a = action.trim().lowercase()
        fun teamOrFail(): Team = c.teams.value.firstOrNull { it.name.equals(team?.trim(), true) }
            ?: error("No team \"${team.orEmpty()}\". Teams: ${c.teams.value.joinToString { it.name }}.")
        fun ids(): List<String> = members.orEmpty().map { n -> c.member(n)?.id ?: error("No member \"$n\"") }
        fun teamChat(t: Team) = c.chats().firstOrNull { it.kind == ChatKind.TEAM && it.teamId == t.id }
        when (a) {
            "create" -> {
                val name = team?.trim().orEmpty()
                require(name.isNotEmpty()) { "Team name is required" }
                val t = c.createTeam(name, text.orEmpty(), lead?.let { c.member(it)?.id }, ids()).getOrThrow()
                "Team ${t.name} created with ${t.members.size} member(s)${t.lead?.let { l -> ", lead ${c.member(l)?.name}" } ?: ""}."
            }
            "delete" -> { val t = teamOrFail(); c.deleteTeam(t.id); "Team ${t.name} deleted." }
            "assign" -> {
                val t = teamOrFail()
                require(!text.isNullOrBlank()) { "text is required" }
                send(t.name, text, asTask = true, title = null).getOrThrow()
            }
            "steer", "message" -> {
                val t = teamOrFail()
                require(!text.isNullOrBlank()) { "text is required" }
                val ch = teamChat(t) ?: error("${t.name} has no team chat")
                ChatEngine.postUser(ch.id, text.trim())
                "Posted in ${ch.title}."
            }
            "stop" -> { val t = teamOrFail(); c.setTeamPaused(t.id, true); "Team ${t.name} paused." }
            "resume" -> { val t = teamOrFail(); c.setTeamPaused(t.id, false); "Team ${t.name} resumed." }
            "add_members" -> { val t = teamOrFail(); val add = ids(); c.updateTeam(t.copy(members = (t.members + add).distinct())).getOrThrow(); "Added to ${t.name}." }
            "remove_members" -> { val t = teamOrFail(); val rm = ids().toSet(); c.updateTeam(t.copy(members = t.members.filter { it !in rm }, lead = t.lead?.takeIf { it !in rm })).getOrThrow(); "Removed from ${t.name}." }
            "set_lead" -> { val t = teamOrFail(); val l = c.member(lead)?.id ?: error("No member \"${lead.orEmpty()}\""); c.updateTeam(t.copy(lead = l, members = (t.members + l).distinct())).getOrThrow(); "Lead of ${t.name} is ${c.member(l)?.name}." }
            else -> error("Unknown action \"$action\". Use create, delete, assign, steer, message, stop, resume, add_members, remove_members or set_lead.")
        }
    }
}
