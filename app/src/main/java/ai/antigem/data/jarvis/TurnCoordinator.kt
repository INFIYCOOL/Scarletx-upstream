package ai.antigem.data.jarvis

import ai.antigem.domain.model.ChatAttachment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

// [FORK-UNSHACKLE] in-chat turn core (see docs/jarvis-in-chat-plan.md)
/**
 * The one-turn-at-a-time core of the in-chat guest ([JarvisGuest]): coordination only, no Android classes, so
 * the stop/queue rules are unit-tested without a device ([TurnCoordinatorTest]). [Env] does the real work —
 * starting and waiting for the hidden task, the notes, the statuses, the voice — and [JarvisGuest] wires it
 * to the Jarvis machinery.
 *
 * The rules (from the in-chat review):
 * - one turn per chat at a time, behind a per-chat lock: two overlapping requests can never touch each other's
 *   state — the second queues (or is refused), it never overwrites the first;
 * - a stop reaches only the chat's current turn, latched on it while the task is still being created; a stop
 *   with no live turn does nothing;
 * - cleanup happens under the lock and removes only the turn its coroutine created;
 * - every turn reports an explicit [Outcome], so callers such as autopilot know whether their prompt ran.
 */
internal class TurnCoordinator(private val scope: CoroutineScope, private val env: Env) {

    /** One request: the question and the files attached to it. */
    class Request(val text: String, val attachments: List<ChatAttachment> = emptyList())

    /** How a turn ended, or why it never started. */
    sealed interface Outcome {
        data class Answered(val answer: String) : Outcome
        data class Failed(val error: String) : Outcome
        object Stopped : Outcome
        object Queued : Outcome
        object Refused : Outcome
    }

    /** What the coordinator needs said and done; [JarvisGuest] implements it with the real Jarvis machinery. */
    interface Env {
        /** The busy setting: "refuse" turns a second question away, anything else queues it. */
        fun busyPolicy(): String
        fun refusedNote(): String
        fun queuedNote(): String
        fun workingStatus(): String
        fun failedNote(e: Exception): String
        /** A line added to the user's chat (Jarvis' answer, or why there is none). */
        fun note(chatId: String, text: String)
        /** The guest's status line (null = idle). */
        fun status(chatId: String, text: String?)
        /** Reads the answer out loud when the user chose that. */
        fun speak(text: String)
        /** Starts (or continues) the hidden task for the request and returns its id. */
        suspend fun start(chatId: String, request: Request): String
        /** Waits for the task's answer (or why it has none). */
        suspend fun await(taskId: String): String
        /** Stops the task. */
        suspend fun stop(taskId: String)
    }

    /**
     * The one live turn of a chat: its task, a stop asked for, the question waiting behind it and a signal for
     * callers waiting for the chat to become free. The fields are written by the turn's coroutine and by [stop]
     * (the UI thread), so they are volatile for visibility.
     */
    private class Turn {
        @Volatile var taskId: String? = null
        @Volatile var stopNote: String? = null
        @Volatile var queued: Request? = null
        val done = CompletableDeferred<Unit>()
    }

    private val turns = ConcurrentHashMap<String, Turn>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    private fun lockFor(chatId: String): Mutex = locks.getOrPut(chatId) { Mutex() }

    /** Whether a turn runs in [chatId] right now. */
    fun isWorking(chatId: String?): Boolean =
        !chatId.isNullOrBlank() && turns.containsKey(chatId)

    /**
     * Stops the running turn in [chatId]; [note] is added when it ends. A stop with no live turn does nothing —
     * it can never hit a task that is not this chat's current turn.
     */
    fun stop(chatId: String, note: String) {
        val t = turns[chatId] ?: return
        t.stopNote = note
        t.queued = null // a stop cancels what was waiting behind the answer too (as before)
        env.status(chatId, null)
        t.taskId?.let { id -> scope.launch { runCatching { env.stop(id) } } }
    }

    /**
     * Runs [request] as the chat's next turn: one at a time; the busy setting decides the second one. The lock only
     * guards the state changes (find-or-create the turn, clean it up) — it is NOT held while [Env.await] waits, so a
     * second request can see the running turn and queue or be refused instead of blocking on the mutex.
     */
    suspend fun ask(chatId: String, request: Request): Outcome {
        val lock = lockFor(chatId)
        var rejected: Outcome? = null
        val turn = lock.withLock {
            val current = turns[chatId]
            if (current != null) {
                if (env.busyPolicy() == "refuse") {
                    env.note(chatId, env.refusedNote())
                    rejected = Outcome.Refused
                } else {
                    current.queued = request
                    env.note(chatId, env.queuedNote())
                    rejected = Outcome.Queued
                }
                null
            } else {
                val t = Turn()
                turns[chatId] = t
                env.status(chatId, env.workingStatus())
                t
            }
        }
        return if (turn != null) runTurn(chatId, request, turn, lock) else rejected ?: Outcome.Refused
    }

    /**
     * Runs [request] as the chat's next turn, waiting for any turn already running to finish first instead of
     * queueing behind it or being refused. Autopilot uses this so each of its rounds really runs: a busy chat
     * never lets a round pass unseen. [stillWanted] is checked right before the turn is claimed (under the lock),
     * so a stop that arrives while waiting ends the request as [Outcome.Stopped] without starting anything.
     */
    suspend fun askWaiting(chatId: String, request: Request, stillWanted: () -> Boolean = { true }): Outcome {
        val lock = lockFor(chatId)
        while (true) {
            var waitFor: Turn? = null
            var stopped = false
            val turn = lock.withLock {
                val current = turns[chatId]
                when {
                    current != null -> {
                        waitFor = current
                        null
                    }
                    !stillWanted() -> {
                        stopped = true
                        null
                    }
                    else -> {
                        val t = Turn()
                        turns[chatId] = t
                        env.status(chatId, env.workingStatus())
                        t
                    }
                }
            }
            if (turn != null) return runTurn(chatId, request, turn, lock)
            if (stopped) return Outcome.Stopped
            waitFor?.done?.await()
        }
    }

    /** Runs one claimed turn and cleans up after it, handing over a queued request under the lock. */
    private suspend fun runTurn(chatId: String, request: Request, turn: Turn, lock: Mutex): Outcome {
        var outcome: Outcome = Outcome.Failed("")
        var next: Request? = null
        try {
            val taskId = env.start(chatId, request)
            turn.taskId = taskId
            // a stop can land while the task is being created: honor it before waiting for anything
            val earlyStop = turn.stopNote
            if (earlyStop != null) {
                scope.launch { runCatching { env.stop(taskId) } }
                env.note(chatId, earlyStop)
                outcome = Outcome.Stopped
            } else {
                val answer = env.await(taskId)
                val lateStop = turn.stopNote
                if (lateStop != null) {
                    // stopped while it was answering: the task is stopped, the note says so
                    scope.launch { runCatching { env.stop(taskId) } }
                    env.note(chatId, lateStop)
                    outcome = Outcome.Stopped
                } else {
                    env.note(chatId, answer)
                    env.speak(answer)
                    outcome = Outcome.Answered(answer)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            env.note(chatId, env.failedNote(e))
            outcome = Outcome.Failed(e.message ?: e::class.simpleName.orEmpty())
        } finally {
            // clean up and hand over whatever queued behind us (both under the lock)
            next = lock.withLock {
                val q = turn.queued
                turn.queued = null
                turns.remove(chatId, turn)
                env.status(chatId, null)
                q
            }
            turn.done.complete(Unit)
        }
        // the "queue" busy policy: the question typed while this one was answered goes now
        next?.let { ask(chatId, it) }
        return outcome
    }
}
