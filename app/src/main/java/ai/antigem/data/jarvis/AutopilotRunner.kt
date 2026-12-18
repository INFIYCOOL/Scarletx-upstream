package ai.antigem.data.jarvis

// [FORK-UNSHACKLE] truthful autopilot rounds (see docs/jarvis-in-chat-plan.md)
/**
 * The autopilot loop of [JarvisGuest], kept free of Android classes so its round/outcome rules are unit-tested
 * ([AutopilotRunnerTest]). Each round is a real turn on the same [TurnCoordinator] `/jarvis` uses: the loop waits
 * for the chat to be free, runs its prompt to completion, and only then checks the mission and plans the next
 * round. A busy chat can therefore never make a round pass unseen.
 *
 * Outcomes:
 * - [Outcome.FINISHED] — the model marked the mission done (status "done", autopilot off);
 * - [Outcome.STOPPED] — the user stopped it, turned autopilot off, paused the mission or removed it;
 * - [Outcome.LIMIT] — the round limit was reached while the mission is still active (mission is kept);
 * - [Outcome.FAILED] — the turn could not start/run or the mission disappeared.
 */
internal class AutopilotRunner(private val coordinator: TurnCoordinator, private val env: Env) {

    enum class Outcome { FINISHED, STOPPED, LIMIT, FAILED }

    /** What the loop needs from the real mission store, the chat and the user's settings. */
    interface Env {
        data class Mission(val status: String, val autopilot: Boolean) {
            val isActive: Boolean get() = status == "active"
            val isDone: Boolean get() = status == "done"
        }

        /** Sets a new mission, or resumes the stored one when [goal] asks for it; returns true when resuming. */
        fun begin(chatId: String, goal: String): Boolean
        fun mission(chatId: String): Mission?
        /** The prompt for [round] (0-based); [resumed] is true only for the first round of a resumed mission. */
        fun prompt(chatId: String, round: Int, goal: String, resumed: Boolean): String
        /** True when the user stopped/cancelled autopilot in this chat. */
        fun cancelled(chatId: String): Boolean
        fun maxRounds(): Int
        /** Waits for the guest's adopted task in the user's chat (bounded), stopping early on cancel. */
        suspend fun awaitAdopted(chatId: String)
        /** Reports the final outcome and turns autopilot off (the mission itself stays as it is). */
        fun finish(chatId: String, outcome: Outcome, rounds: Int, error: String?)
    }

    suspend fun run(chatId: String, goal: String): Outcome {
        val resumed = env.begin(chatId, goal)
        var round = 0
        var outcome: Outcome
        var error: String? = null
        while (true) {
            if (env.cancelled(chatId)) {
                outcome = Outcome.STOPPED
                break
            }
            val m = env.mission(chatId)
            if (m == null) {
                outcome = Outcome.FAILED
                error = "the mission is gone"
                break
            }
            if (!m.autopilot || !m.isActive) {
                outcome = if (m.isDone) Outcome.FINISHED else Outcome.STOPPED
                break
            }
            if (round >= env.maxRounds()) {
                outcome = Outcome.LIMIT
                break
            }
            val prompt = env.prompt(chatId, round, goal, resumed && round == 0)
            val result = coordinator.askWaiting(chatId, TurnCoordinator.Request(prompt)) { !env.cancelled(chatId) }
            when (result) {
                is TurnCoordinator.Outcome.Answered -> {
                    round++
                    // the manager should see the chat agent's result, not a partial transcript, before the next round
                    env.awaitAdopted(chatId)
                }
                TurnCoordinator.Outcome.Stopped -> {
                    outcome = Outcome.STOPPED
                    break
                }
                is TurnCoordinator.Outcome.Failed -> {
                    outcome = Outcome.FAILED
                    error = result.error
                    break
                }
                TurnCoordinator.Outcome.Queued, TurnCoordinator.Outcome.Refused -> {
                    outcome = Outcome.FAILED
                    error = "the round did not start"
                    break
                }
            }
        }
        env.finish(chatId, outcome, round, error)
        return outcome
    }
}
