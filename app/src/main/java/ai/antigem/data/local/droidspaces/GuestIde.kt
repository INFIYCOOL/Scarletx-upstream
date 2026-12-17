package ai.antigem.data.local.droidspaces

import ai.antigem.BuildConfig
import ai.antigem.data.daemon.EditorApi
import ai.antigem.data.daemon.IdeWorkspace
import ai.antigem.data.daemon.WorkspaceGit
import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.chroot.ChrootManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A dropped pipe keeps the workspace, including dirty buffers. Only a deliberate disconnect returns
 * the IDE to the previous workspace. Background agents and their credentials never change target. */
internal class GuestIdeSession(
    val target: LinuxRuntime.Guest,
    val share: ProjectsShare,
    initial: GuestPipe
) {
    @Volatile private var channel = initial
    val workspace = IdeWorkspace(target, EditorApi { channel.client }, WorkspaceGit { channel.client })
    val label = "DS · ${target.user.name}@${target.container.name}"
    val online get() = channel.online

    fun replace(next: GuestPipe) {
        val old = channel
        channel = next
        old.close()
        workspace.guestState(next.online)
    }

    fun closed(pipe: GuestPipe) {
        if (channel === pipe) workspace.guestState(false)
    }

    fun close() {
        workspace.disposeGuest()
        channel.close()
    }
}

internal object GuestIde {
    private val current = MutableStateFlow<GuestIdeSession?>(null)
    val active = current.asStateFlow()
    private val lock = Mutex()

    /** A guest connection takes its project mapping from the current chroot. Serialize the two changes. */
    internal suspend fun whileDisconnected(action: suspend () -> Unit) = lock.withLock {
        check(current.value == null)
        action()
    }

    suspend fun connect(context: Context, target: LinuxRuntime.Guest, share: ProjectsShare) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val previous = current.value
                if (previous != null && (previous.target != target || previous.share != share))
                    throw Droidspaces.Failure(Droidspaces.Problem.CONFLICT)
                val engine = Engine(context)
                val client = Droidspaces()
                if (engine.status().projects != share) throw Droidspaces.Failure(Droidspaces.Problem.WORKSPACE)
                val info = client.details(target.container)
                if (Droidspaces.setupAccount(info, share) != target.user)
                    throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
                if (previous?.online == true) return@withLock
                // Confirm a real mapped write before offering an editor on a newly selected folder.
                client.checkProjects(target.container, share, info.unprivileged == true)
                val file = ChrootManager.linuxBridgeFile(context) ?: throw Droidspaces.Failure(Droidspaces.Problem.UNBUNDLED)
                val command = GuestBridge.command(target.container, target.user, share, file)
                currentCoroutineContext().ensureActive()
                val process = ProcessBuilder("su", "-c", "exec 2>/dev/null; $command").start()
                val channel = GuestPipe.open(process, file, { reply, challenge ->
                    GuestBridge.matches(reply, challenge, BuildConfig.VERSION_NAME, target.user)
                }) { closed ->
                    synchronized(this@GuestIde) { current.value?.closed(closed) }
                }
                var accepted = false
                try {
                    if (!client.stillRunning(target.container) || engine.status().projects != share)
                        throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
                    currentCoroutineContext().ensureActive()
                    synchronized(this@GuestIde) {
                        if (current.value !== previous || !channel.online)
                            throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
                        if (previous == null) {
                            val session = GuestIdeSession(target, share, channel)
                            session.workspace.guestState(true)
                            current.value = session
                        } else previous.replace(channel)
                        accepted = true
                    }
                } finally {
                    if (!accepted) channel.close()
                }
            }
        }

    @Synchronized
    fun disconnect(expected: GuestIdeSession) {
        if (current.value !== expected) return
        current.value = null
        expected.close()
    }
}
