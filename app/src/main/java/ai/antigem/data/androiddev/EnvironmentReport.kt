package ai.antigem.data.androiddev

import ai.antigem.data.local.LinuxRuntime
import ai.antigem.data.local.droidspaces.Droidspaces

/** A diagnostic selection never changes the IDE, updater, build profile or installer destination. */
internal sealed interface EnvironmentReport {
    data class Ready(val environment: ToolEnvironment, val guest: LinuxRuntime.Guest? = null) : EnvironmentReport
    enum class Problem : EnvironmentReport {
        STOPPED, DENIED, TIMEOUT, INCOMPLETE, CHANGED, UNAVAILABLE, GUEST_STOPPED, NO_ENGINE
    }

    companion object {
        fun parse(lines: List<String>, guest: LinuxRuntime.Guest? = null): EnvironmentReport {
            val env = ToolEnvironment.parse(lines) ?: return Problem.INCOMPLETE
            if (guest != null && env.meta["user"] != guest.user.name) return Problem.CHANGED
            return Ready(env, guest)
        }

        // Raw stderr may include paths, command arguments or shell startup output.
        fun chrootFailure(code: Int, stderr: String): Problem = when {
            code == -2 -> Problem.TIMEOUT
            "the chroot is not started" in stderr -> Problem.STOPPED
            "denied" in stderr.lowercase() || "su is not available" in stderr -> Problem.DENIED
            else -> Problem.UNAVAILABLE
        }

        suspend fun guest(client: Droidspaces, opened: LinuxRuntime.Guest?, script: String): EnvironmentReport {
            val target = opened ?: client.runningUbuntu() ?: return Problem.GUEST_STOPPED
            return parse(client.inspectEnvironment(target, script), target)
        }

        fun guestFailure(issue: Droidspaces.Problem): Problem = when (issue) {
            Droidspaces.Problem.DENIED -> Problem.DENIED
            Droidspaces.Problem.MISSING, Droidspaces.Problem.UNBUNDLED, Droidspaces.Problem.OUTDATED -> Problem.NO_ENGINE
            Droidspaces.Problem.CHANGED -> Problem.CHANGED
            Droidspaces.Problem.TIMEOUT -> Problem.TIMEOUT
            else -> Problem.UNAVAILABLE
        }
    }
}
