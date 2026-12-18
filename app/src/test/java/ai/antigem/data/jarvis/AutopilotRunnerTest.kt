package ai.antigem.data.jarvis

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The autopilot loop rules: one owned turn per round, waiting for a busy chat, truthful outcomes. */
@OptIn(ExperimentalCoroutinesApi::class)
class AutopilotRunnerTest {

    /** A minimal turn backend: answers complete when the test says, stops are recorded. */
    private class FakeTurns : TurnCoordinator.Env {
        var failStartFor: String? = null
        val notes = mutableListOf<String>()
        val started = mutableListOf<String>()
        val stopped = mutableListOf<String>()
        private val deferreds = LinkedHashMap<String, CompletableDeferred<String>>()
        private var nextId = 0

        override fun busyPolicy() = "queue"
        override fun refusedNote() = "refused"
        override fun queuedNote() = "queued"
        override fun workingStatus() = "working"
        override fun failedNote(e: Exception) = "failed: ${e.message}"
        override fun note(chatId: String, text: String) { notes += text }
        override fun status(chatId: String, text: String?) {}
        override fun speak(text: String) {}

        override suspend fun start(chatId: String, request: TurnCoordinator.Request): String {
            if (request.text == failStartFor) throw IllegalStateException("boom")
            val id = "t" + (++nextId)
            started += request.text
            deferreds[id] = CompletableDeferred()
            return id
        }
        override suspend fun await(taskId: String): String = deferreds.getValue(taskId).await()
        override suspend fun stop(taskId: String) {
            stopped += taskId
            deferreds[taskId]?.complete("stopped")
        }
        fun finish(id: String, answer: String) { deferreds.getValue(id).complete(answer) }
    }

    /** The mission/chat side of the loop, in memory. */
    private class FakeMission : AutopilotRunner.Env {
        var mission = AutopilotRunner.Env.Mission(status = "active", autopilot = true)
        var max = 4
        var cancelled = false
        var resuming = false
        val prompts = mutableListOf<String>()
        var adoptedWaits = 0
        val finishes = mutableListOf<Triple<AutopilotRunner.Outcome, Int, String?>>()

        override fun begin(chatId: String, goal: String): Boolean = resuming
        override fun mission(chatId: String): AutopilotRunner.Env.Mission? = mission
        override fun prompt(chatId: String, round: Int, goal: String, resumed: Boolean): String {
            val p = if (round == 0 && !resumed) goal else "round ${round + 1}"
            prompts += p
            return p
        }
        override fun cancelled(chatId: String): Boolean = cancelled
        override fun maxRounds(): Int = max
        override suspend fun awaitAdopted(chatId: String) { adoptedWaits++ }
        override fun finish(chatId: String, outcome: AutopilotRunner.Outcome, rounds: Int, error: String?) {
            finishes += Triple(outcome, rounds, error)
        }
    }

    @Test
    fun aRoundWaitsForTheChatAndRunsBeforeTheNext() = runTest {
        val turns = FakeTurns()
        val mission = FakeMission()
        val c = TurnCoordinator(backgroundScope, turns)
        val runner = AutopilotRunner(c, mission)
        // the user is already asking Jarvis something in this chat
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("user")) }
        runCurrent()
        var outcome: AutopilotRunner.Outcome? = null
        backgroundScope.launch { outcome = runner.run("chat", "goal") }
        runCurrent()
        assertEquals(listOf("user"), turns.started) // autopilot waits, no round skipped or refused
        turns.finish("t1", "user answer")
        runCurrent()
        assertEquals(listOf("user", "goal"), turns.started)
        mission.mission = mission.mission.copy(status = "done", autopilot = false)
        turns.finish("t2", "done")
        runCurrent()
        assertEquals(AutopilotRunner.Outcome.FINISHED, outcome)
        assertEquals(1, mission.adoptedWaits) // the agent's adopted task was waited for before checking done
        assertEquals(Triple(AutopilotRunner.Outcome.FINISHED, 1, null), mission.finishes.single())
    }

    @Test
    fun stopReportsStoppedAndStopsTheRunningTask() = runTest {
        val turns = FakeTurns()
        val mission = FakeMission()
        val c = TurnCoordinator(backgroundScope, turns)
        val runner = AutopilotRunner(c, mission)
        var outcome: AutopilotRunner.Outcome? = null
        backgroundScope.launch { outcome = runner.run("chat", "goal") }
        runCurrent()
        assertEquals(listOf("goal"), turns.started)
        mission.cancelled = true
        c.stop("chat", "stopped")
        runCurrent()
        assertEquals(AutopilotRunner.Outcome.STOPPED, outcome)
        assertTrue("t1" in turns.stopped)
        assertEquals(AutopilotRunner.Outcome.STOPPED, mission.finishes.single().first)
    }

    @Test
    fun aCancelledAutopilotWaitingForTheChatDoesNotStartItsRound() = runTest {
        val turns = FakeTurns()
        val mission = FakeMission()
        val c = TurnCoordinator(backgroundScope, turns)
        val runner = AutopilotRunner(c, mission)
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("user")) }
        runCurrent()
        var outcome: AutopilotRunner.Outcome? = null
        backgroundScope.launch { outcome = runner.run("chat", "goal") }
        runCurrent()
        mission.cancelled = true
        turns.finish("t1", "user answer")
        runCurrent()
        assertEquals(AutopilotRunner.Outcome.STOPPED, outcome)
        assertEquals(listOf("user"), turns.started) // the autopilot round never started
    }

    @Test
    fun reachingTheRoundLimitReportsPausedAndLeavesTheMissionAlone() = runTest {
        val turns = FakeTurns()
        val mission = FakeMission().apply { max = 2 }
        val c = TurnCoordinator(backgroundScope, turns)
        val runner = AutopilotRunner(c, mission)
        var outcome: AutopilotRunner.Outcome? = null
        backgroundScope.launch { outcome = runner.run("chat", "goal") }
        runCurrent()
        assertEquals(listOf("goal"), turns.started)
        turns.finish("t1", "a1")
        runCurrent()
        assertEquals(listOf("goal", "round 2"), turns.started)
        turns.finish("t2", "a2")
        runCurrent()
        assertEquals(AutopilotRunner.Outcome.LIMIT, outcome)
        assertEquals(2, mission.adoptedWaits)
        assertEquals(Triple(AutopilotRunner.Outcome.LIMIT, 2, null), mission.finishes.single())
        assertTrue(mission.mission.isActive) // the mission stays active; resume can continue it
    }

    @Test
    fun aFailedTurnReportsFailed() = runTest {
        val turns = FakeTurns().apply { failStartFor = "goal" }
        val mission = FakeMission()
        val c = TurnCoordinator(backgroundScope, turns)
        val runner = AutopilotRunner(c, mission)
        val outcome = runner.run("chat", "goal")
        assertEquals(AutopilotRunner.Outcome.FAILED, outcome)
        assertEquals(Triple(AutopilotRunner.Outcome.FAILED, 0, "boom"), mission.finishes.single())
    }

    @Test
    fun aResumedMissionStartsWithTheContinuationPrompt() = runTest {
        val turns = FakeTurns()
        val mission = FakeMission().apply { resuming = true; max = 1 }
        val c = TurnCoordinator(backgroundScope, turns)
        val runner = AutopilotRunner(c, mission)
        var outcome: AutopilotRunner.Outcome? = null
        backgroundScope.launch { outcome = runner.run("chat", "resume") }
        runCurrent()
        assertEquals(listOf("round 1"), turns.started)
        turns.finish("t1", "continued")
        runCurrent()
        assertEquals(AutopilotRunner.Outcome.LIMIT, outcome)
    }
}
