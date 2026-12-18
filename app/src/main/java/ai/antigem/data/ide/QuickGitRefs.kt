package ai.antigem.data.ide

import kotlinx.serialization.Serializable

@Serializable
internal data class QuickGitRefs(
    val local: List<String>,
    val remotes: List<String>,
    val tracking: List<String>
) {
    fun choices(key: String, remote: String = "") = when (key) {
        "BRANCH" -> local
        "REMOTE" -> remotes
        "REMOTE_BRANCH" -> if (remote.isBlank()) tracking else tracking.filter { it.startsWith("$remote/") }
        else -> emptyList()
    }

    companion object {
        val keys = listOf("BRANCH", "REMOTE", "REMOTE_BRANCH")
    }
}
