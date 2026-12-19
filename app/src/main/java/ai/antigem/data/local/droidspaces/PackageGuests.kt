package ai.antigem.data.local.droidspaces

import ai.antigem.data.local.LinuxRuntime
import kotlinx.coroutines.delay

/** A list refresh is read-only. Starting a stopped row requires its own confirmation. */
internal class PackageGuests(
    private val client: Droidspaces,
    private val projects: suspend () -> ProjectsShare?
) {
    private fun changed(): Nothing = throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)

    suspend fun open(row: Droidspaces.Container, startConfirmed: Boolean, share: ProjectsShare?): GuestTools {
        if (row.managed == null || startConfirmed != (row.pid == null)) changed()
        if (share == null || projects() != share) throw Droidspaces.Failure(Droidspaces.Problem.WORKSPACE)
        if (row !in client.containers()) changed()
        val running = if (startConfirmed) {
            client.start(row, share)
            delay(500)
            client.containers().singleOrNull { it.name == row.name && it.profile == row.profile && it.pid != null }
                ?: throw Droidspaces.Failure(Droidspaces.Problem.START_FAILED)
        } else row
        val details = client.details(running)
        val user = Droidspaces.setupAccount(details, share) ?: changed()
        if (projects() != share) changed()
        return GuestTools(LinuxRuntime.Guest(running, user), share)
    }

    suspend fun prepare(tools: GuestTools, packages: LinuxPackages): Array<String> {
        val details = client.details(tools.guest.container)
        val current = projects()
        if (!tools.matches(details, current)) changed()
        return packages.guestArgs(details, current)
    }
}
