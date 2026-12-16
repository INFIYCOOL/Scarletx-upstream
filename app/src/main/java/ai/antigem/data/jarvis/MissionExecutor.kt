package ai.antigem.data.jarvis

import ai.antigem.data.teams.timers.Routines
import ai.antigem.domain.model.AgentKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Executes mission steps autonomously during autopilot. Steps are parsed from a structured format:
 *
 *   ACTION: create_team | name: Backend | agent: claude | role: implement API
 *   ACTION: start_task | goal: implement user auth | team: Backend | title: User Auth
 *   ACTION: run_routine | id: r_abc123
 *
 * Steps without ACTION: are treated as start_task with the step text as the goal.
 */
object MissionExecutor {

    /** Try to execute the next todo step. Returns true if a step was started. */
    suspend fun tryExecuteNextStep(managerKey: String): Boolean {
        val m = JarvisManagers.of(managerKey)
        val mission = m.mission
        if (!mission.isActive || !mission.autopilot) return false
        if (mission.currentStepIndex != -1) return false // already executing

        val nextIndex = mission.steps.indexOfFirst { it.status == "todo" }
        if (nextIndex == -1) return false // all done

        val step = mission.steps[nextIndex]

        // Mark step as executing
        JarvisManagers.update(managerKey) { mgr ->
            val updatedSteps = mgr.mission.steps.mapIndexed { i, s ->
                if (i == nextIndex) s.copy(status = "doing", startedAt = System.currentTimeMillis())
                else s
            }
            mgr.copy(mission = mgr.mission.copy(
                steps = updatedSteps,
                currentStepIndex = nextIndex
            ))
        }

        // Execute step
        val success = withContext(Dispatchers.Default) { executeStep(managerKey, nextIndex, step.text) }

        if (!success) {
            // Revert to todo on failure
            JarvisManagers.update(managerKey) { mgr ->
                val updatedSteps = mgr.mission.steps.mapIndexed { i, s ->
                    if (i == nextIndex) s.copy(status = "todo", startedAt = 0L)
                    else s
                }
                mgr.copy(mission = mgr.mission.copy(
                    steps = updatedSteps,
                    currentStepIndex = -1
                ))
            }
        }
        return success
    }

    private suspend fun executeStep(key: String, stepIndex: Int, text: String): Boolean {
        val parsed = parseStructuredStep(text)
        return when (parsed.action) {
            "create_team" -> createTeam(key, parsed.params)
            "start_task" -> startTask(key, stepIndex, parsed.params)
            "run_routine" -> runRoutine(key, parsed.params)
            else -> startTask(key, stepIndex, mapOf("goal" to text))
        }
    }

    private suspend fun createTeam(key: String, params: Map<String, String>): Boolean {
        val name = params["name"] ?: return false
        val agent = params["agent"]?.let { AgentKind.valueOf(it.uppercase()) } ?: AgentKind.CLAUDE
        val model = params["model"]?.ifBlank { null }
        val role = params["role"]?.ifBlank { null }
        val project = params["project"]?.ifBlank { null }

        val team = JarvisManagers.Team(name, agent, model ?: "", role ?: "", project ?: "")
        JarvisManagers.upsertTeam(key, team)
        return true
    }

    private suspend fun startTask(key: String, stepIndex: Int, params: Map<String, String>): Boolean {
        val goal = params["goal"] ?: return false
        val team = params["team"]?.ifBlank { null }
        val agent = params["agent"]?.let { AgentKind.valueOf(it.uppercase()) }
        val model = params["model"]?.ifBlank { null }
        val title = params["title"]?.ifBlank { null }

        // Resolve agent: explicit > team's agent > manager's agent > CLAUDE
        val resolvedAgent = agent
            ?: team?.let { JarvisManagers.team(key, it)?.agent }
            ?: JarvisManagers.of(key).agent
            ?: AgentKind.CLAUDE

        val task = try {
            JarvisTasks.start(
                agent = resolvedAgent,
                goal = goal,
                title = title,
                modelId = model,
                projectPath = null,
                owner = key,
                team = team.orEmpty(),
                brief = "Mission step ${stepIndex + 1}: $goal"
            )
        } catch (e: Exception) {
            return false
        }

        // Link task to step IMMEDIATELY
        JarvisManagers.update(key) { mgr ->
            val updatedSteps = mgr.mission.steps.mapIndexed { i, s ->
                if (i == stepIndex) s.copy(taskId = task.id)
                else s
            }
            mgr.copy(mission = mgr.mission.copy(steps = updatedSteps))
        }

        // Signal in-flight immediately to prevent autopilot re-entry
        JarvisDriver.setInFlight(key, task.id)

        return true
    }

    private suspend fun runRoutine(key: String, params: Map<String, String>): Boolean {
        val id = params["id"] ?: return false
        val result = Routines.runNow(id)
        return result.isSuccess
    }

    /** Called from JarvisEvents when a task completes (task_done/task_failed). */
    suspend fun onTaskResult(managerKey: String, taskId: String, success: Boolean) {
        val m = JarvisManagers.of(managerKey)
        val stepIndex = m.mission.steps.indexOfFirst { it.taskId == taskId }
        if (stepIndex == -1) return // not a mission step task

        JarvisManagers.update(managerKey) { mgr ->
            val updatedSteps = mgr.mission.steps.mapIndexed { i, s ->
                if (i == stepIndex) s.copy(
                    status = if (success) "done" else "blocked",
                    note = if (success) "Completed" else "Failed/blocked"
                )
                else s
            }
            val allDone = updatedSteps.all { it.status == "done" }
            mgr.copy(mission = mgr.mission.copy(
                steps = updatedSteps,
                currentStepIndex = -1,
                lastExecutionResult = if (success) "Step $stepIndex done" else "Step $stepIndex failed",
                status = if (allDone) "done" else mgr.mission.status
            ))
        }
        JarvisManagers.resetNudges(managerKey)
        JarvisDriver.clearInFlight(managerKey, taskId)
    }

    private fun parseStructuredStep(text: String): ParsedStep {
        // Support both "ACTION: x | k: v" and "ACTION: x k: v" formats
        val normalized = text.replace("|", " ").trim()
        val parts = normalized.split(Regex("\\s+"))
        var action = "start_task"
        val params = mutableMapOf<String, String>()
        var i = 0
        while (i < parts.size) {
            val p = parts[i]
            if (p == "ACTION:" && i + 1 < parts.size) {
                action = parts[++i].lowercase()
            } else if (p.contains(":")) {
                val kv = p.split(":", limit = 2).map { it.trim() }
                if (kv.size == 2) params[kv[0]] = kv[1]
            }
            i++
        }
        return ParsedStep(action, params)
    }

    private data class ParsedStep(val action: String, val params: Map<String, String>)
}
