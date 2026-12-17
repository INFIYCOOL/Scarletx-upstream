package ai.antigem.data.jarvis

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-turn-at-a-time rules of [TurnCoordinator]: queue/refuse, stop latching, stale-stop safety, queue drain. */
@OptIn(ExperimentalCoroutinesApi::class)
class TurnCoordinatorTest {

    /** A controllable task world: answers complete when the test says, stops are recorded. */
    private class FakeEnv : TurnCoordinator.Env {
        var busy = "queue"
        var failStartFor: String? = null
        /** Suspend task creation until completed (to put a stop inside the start window). */
        var startGate: CompletableDeferred<Unit>? = null

        private val notes = mutableListOf<Pair<String, String>>()
        private val statuses = mutableListOf<Pair<String, String?>>()
        val spoken = mutableListOf<String>()
        val stopped = mutableListOf<String>()
        private val deferreds = LinkedHashMap<String, CompletableDeferred<String>>()
        val started = mutableListOf<TurnCoordinator.Request>()
        var lastTaskId: String? = null

        override fun busyPolicy() = busy
        override fun refusedNote() = "refused"
        override fun queuedNote() = "queued"
        override fun workingStatus() = "working"
        override fun failedNote(e: Exception) = "failed: ${e.message}"
        override fun note(chatId: String, text: String) { notes += chatId to text }
        override fun status(chatId: String, text: String?) { statuses += chatId to text }
        override fun speak(text: String) { spoken += text }

        override suspend fun start(chatId: String, request: TurnCoordinator.Request): String {
            startGate?.await()
            if (request.text == failStartFor) throw IllegalStateException("boom")
            val id = "t" + (started.size + 1)
            started += request
            deferreds[id] = CompletableDeferred()
            lastTaskId = id
            return id
        }
        override suspend fun await(taskId: String): String = deferreds.getValue(taskId).await()
        override suspend fun stop(taskId: String) {
            stopped += taskId
            deferreds[taskId]?.complete("ended by stop")
        }

        fun finish(taskId: String, answer: String) { deferreds[taskId]?.complete(answer) }
        fun notesFor(chatId: String): List<String> = notes.filter { it.first == chatId }.map { it.second }
        val statusesFor: (String) -> List<String?> get() = { chatId -> statuses.filter { it.first == chatId }.map { it.second } }
    }

    @Test
    fun aSecondQuestionQueuesBehindTheFirstAndRunsAfterIt() = runTest {
        val env = FakeEnv()
        val c = TurnCoordinator(backgroundScope, env)
        val first = backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q1")) }
        runCurrent()
        assertTrue(c.isWorking("chat"))
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q2")) }
        runCurrent()
        assertEquals(listOf("queued"), env.notesFor("chat"))
        assertTrue(c.isWorking("chat")) // the first turn still owns the chat
        env.finish("t1", "a1")
        runCurrent()
        env.finish("t2", "a2")
        runCurrent()
        first.join() // the first coroutine also drove the queued turn, so it ends after that one
        assertEquals(listOf("queued", "a1", "a2"), env.notesFor("chat"))
        assertEquals(2, env.started.size)
        assertTrue(!c.isWorking("chat"))
        assertEquals(listOf("working", null, "working", null), env.statusesFor("chat"))
    }

    @Test
    fun aSecondQuestionIsRefusedWhenTheBusyPolicyIsRefuse() = runTest {
        val env = FakeEnv().apply { busy = "refuse" }
        val c = TurnCoordinator(backgroundScope, env)
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q1")) }
        runCurrent()
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q2")) }
        runCurrent()
        assertEquals(listOf("refused"), env.notesFor("chat"))
        assertEquals(1, env.started.size) // the refused one never started
        assertTrue(c.isWorking("chat"))
        env.finish("t1", "a1")
        runCurrent()
        assertEquals(listOf("refused", "a1"), env.notesFor("chat"))
    }

    @Test
    fun aStopWhileWaitingStopsTheTaskAndNotesItInsteadOfTheAnswer() = runTest {
        val env = FakeEnv()
        val c = TurnCoordinator(backgroundScope, env)
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q1")) }
        runCurrent()
        c.stop("chat", "stopped")
        runCurrent()
        assertEquals(listOf("stopped"), env.notesFor("chat"))
        assertTrue("t1" in env.stopped)
        assertTrue(env.spoken.isEmpty()) // a stopped answer is never read out loud
        assertTrue(!c.isWorking("chat"))
    }

    @Test
    fun aStopLandedWhileTheTaskIsStartingIsHonored() = runTest {
        val env = FakeEnv()
        env.startGate = CompletableDeferred()
        val c = TurnCoordinator(backgroundScope, env)
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q1")) }
        runCurrent()
        assertTrue(c.isWorking("chat"))
        c.stop("chat", "stopped") // the turn exists but its task id is not known yet
        runCurrent()
        env.startGate!!.complete(Unit)
        runCurrent()
        assertEquals(listOf("stopped"), env.notesFor("chat"))
        assertTrue("t1" in env.stopped)
        assertTrue(env.spoken.isEmpty())
        assertTrue(!c.isWorking("chat"))
    }

    @Test
    fun aStopAlsoDropsTheQuestionQueuedBehindIt() = runTest {
        val env = FakeEnv()
        val c = TurnCoordinator(backgroundScope, env)
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q1")) }
        runCurrent()
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q2")) }
        runCurrent()
        assertEquals(listOf("queued"), env.notesFor("chat"))
        c.stop("chat", "stopped")
        runCurrent()
        assertEquals(listOf("queued", "stopped"), env.notesFor("chat"))
        assertEquals(1, env.started.size) // the queued question is dropped with the turn
        assertTrue(!c.isWorking("chat"))
    }

    @Test
    fun aStopWithNoLiveTurnDoesNothing() = runTest {
        val env = FakeEnv()
        val c = TurnCoordinator(backgroundScope, env)
        c.stop("chat", "stopped")
        assertTrue(env.notesFor("chat").isEmpty())
        assertTrue(env.stopped.isEmpty())
        assertTrue(env.spoken.isEmpty())
        assertTrue(!c.isWorking("chat"))
    }

    @Test
    fun aQueuedQuestionStillRunsAfterAFailedTurn() = runTest {
        val env = FakeEnv()
        env.failStartFor = "q1"
        env.startGate = CompletableDeferred()
        val c = TurnCoordinator(backgroundScope, env)
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q1")) }
        runCurrent()
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("q2")) }
        runCurrent()
        assertEquals(listOf("queued"), env.notesFor("chat"))
        env.startGate!!.complete(Unit) // q1 now fails to start
        runCurrent()
        env.finish(env.lastTaskId!!, "a2") // q2 is the first task that actually started
        runCurrent()
        assertEquals(listOf("queued", "failed: boom", "a2"), env.notesFor("chat"))
        assertTrue(!c.isWorking("chat"))
    }

    @Test
    fun askReportsTheOutcomeOfItsOwnTurn() = runTest {
        val env = FakeEnv()
        val c = TurnCoordinator(backgroundScope, env)
        var outcome: TurnCoordinator.Outcome? = null
        backgroundScope.launch { outcome = c.ask("chat", TurnCoordinator.Request("q1")) }
        runCurrent()
        env.finish("t1", "a1")
        runCurrent()
        assertEquals(TurnCoordinator.Outcome.Answered("a1"), outcome)
    }

    @Test
    fun askWaitingRunsItsTurnAfterTheRunningOneInsteadOfQueueing() = runTest {
        val env = FakeEnv()
        val c = TurnCoordinator(backgroundScope, env)
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("user")) }
        runCurrent()
        var outcome: TurnCoordinator.Outcome? = null
        backgroundScope.launch { outcome = c.askWaiting("chat", TurnCoordinator.Request("autopilot")) }
        runCurrent()
        assertEquals(1, env.started.size) // waiting, not refused or queued
        assertTrue(env.notesFor("chat").isEmpty())
        env.finish("t1", "user answer")
        runCurrent()
        assertEquals(listOf("user", "autopilot"), env.started.map { it.text })
        env.finish("t2", "autopilot answer")
        runCurrent()
        assertEquals(TurnCoordinator.Outcome.Answered("autopilot answer"), outcome)
        assertEquals(listOf("user answer", "autopilot answer"), env.notesFor("chat"))
    }

    @Test
    fun askWaitingStopsWithoutStartingWhenCancelledWhileWaiting() = runTest {
        val env = FakeEnv()
        val c = TurnCoordinator(backgroundScope, env)
        backgroundScope.launch { c.ask("chat", TurnCoordinator.Request("user")) }
        runCurrent()
        var wanted = true
        var outcome: TurnCoordinator.Outcome? = null
        backgroundScope.launch { outcome = c.askWaiting("chat", TurnCoordinator.Request("autopilot")) { wanted } }
        runCurrent()
        wanted = false
        env.finish("t1", "user answer")
        runCurrent()
        assertEquals(TurnCoordinator.Outcome.Stopped, outcome)
        assertEquals(1, env.started.size) // the cancelled autopilot round never started
        assertTrue(!c.isWorking("chat"))
    }
}
