package ai.antigem.data.daemon

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal val gitWire = Json { ignoreUnknownKeys = true }

@Serializable
internal data class GitSite(
    val state: String,
    val url: String = "",
    val active: String = "",
    val base: String = "",
    val baseUnknown: Boolean = false,
    val key: String = "",
    val recognized: Boolean = false,
    val viaAgent: Boolean = false
) {
    val ssh get() = url.startsWith("ssh://")
    val checkable get() = state !in setOf("multiple", "unsupported", "unset", "custom") &&
        (ssh || url.startsWith("https://"))
}

@Serializable
internal data class GitDistance(
    val state: String,
    val ahead: Int = 0,
    val behind: Int = 0,
    val subjects: List<String> = emptyList()
) {
    val includesSource get() = state == "equal" || (state == "known" && behind == 0)
}

@Serializable
internal data class GitOverview(
    val push: GitPushInfo,
    val baseBranch: String,
    val local: GitSite,
    val fork: GitSite,
    val original: GitSite,
    val mirror: GitSite,
    val compare: Map<String, GitDistance>,
    val review: String
) {
    val sites get() = listOf(fork, original, mirror)
    fun canRead(site: GitSite) = site.checkable && !(site.ssh && push.customSsh)
    val canCheck get() = review.isNotBlank() && sites.any(::canRead)
    val synced get() = fork.state == "live" && local.active.isNotEmpty() && local.active == fork.active
    val needsAgentHelp get() = sites.any { it.ssh && it.state == "ssh" }
}

internal enum class GitCheckFailure { OLD_BRIDGE, CHANGED, UNAVAILABLE, NETWORK }
internal sealed interface GitCheck {
    data class Data(val report: GitOverview) : GitCheck
    data class Error(val reason: GitCheckFailure) : GitCheck
}

// Copy only a command generated here. A remote bridge may not supply shell text or a path.
internal fun GitPushInfo.agentCommand(): String? {
    if (!Regex("antigem-[0-9a-f]{20}").matches(agentLink) || customSsh || agentSocket) return null
    val file = "\"\$HOME/.ssh/$agentLink\""
    return if (linkPresent) "test -L $file && unlink $file"
    else "test -S \"\$SSH_AUTH_SOCK\" && ln -s \"\$SSH_AUTH_SOCK\" $file"
}
