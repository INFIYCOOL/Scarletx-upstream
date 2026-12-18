package ai.antigem.data.androiddev

/** The UI can pick known tools, never a project-defined path or arbitrary shell code. */
internal data class ProfileTool(val id: String, val path: String, val bin: String?, val variables: List<String>) {
    val group = id.substringBefore(';')
    val preview: String get() = buildList {
        if (variables.isNotEmpty()) add(variables.joinToString(", ") + " → " + path)
        if (bin != null) add("PATH + $bin")
    }.joinToString("\n")
}

internal data class BuildProfile(
    val target: ToolTarget,
    val home: String,
    val login: String,
    val digest: String,
    val options: List<ProfileTool>,
    val saved: Set<String>
) {
    fun toggle(ids: Set<String>, id: String): Set<String> {
        val group = id.substringBefore(';')
        if (id in ids) return ids - id
        if (options.none { it.id == id }) return ids
        return ids.filterNot { it.substringBefore(';') == group }.toSet() + id
    }

    /** Re-check stale or removed selections before launching the writer. */
    fun arguments(current: BuildProfile?, ids: Set<String>): List<String>? {
        if (current != this) return null
        val selected = options.filter { it.id in ids }
        if (selected.map { it.group }.distinct().size != ids.size) return null
        return listOf(target.sdk, home, login, digest) + selected.map { it.id }
    }

    companion object {
        private val logins = setOf(".profile", ".bash_profile", ".bash_login", ".zprofile")

        fun from(target: ToolTarget?, env: ToolEnvironment): BuildProfile? {
            if (target == null || target.sdk != env.sdk) return null
            val home = env.variables["HOME"]?.value ?: return null
            val login = env.meta["profile"]?.takeIf { it in logins } ?: return null
            val digest = env.meta["profileDigest"]?.takeIf { it == "none" || it.matches(Regex("[0-9a-f]{64}")) } ?: return null
            val sdk = target.sdk
            val tools = buildList {
                if (env.meta["sdkDirectory"] == "present")
                    add(ProfileTool("sdk", sdk, null, listOf("ANDROID_HOME", "ANDROID_SDK_ROOT")))
                for (p in env.packages.values.filter { it.ready }) {
                    val path = p.path
                    when (ToolGroup.parse(p.id)) {
                        ToolGroup.JDK -> add(ProfileTool(p.id, path, "$path/bin", listOf("JAVA_HOME")))
                        ToolGroup.NDK -> add(ProfileTool(p.id, path, path, listOf("ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "NDK_HOME")))
                        ToolGroup.CMAKE -> add(ProfileTool(p.id, path, "$path/bin", listOf("CMAKE_HOME")))
                        ToolGroup.BUILD_TOOLS, ToolGroup.PLATFORM_TOOLS -> add(ProfileTool(p.id, path, path, emptyList()))
                        ToolGroup.COMMAND_LINE -> add(ProfileTool(p.id, path, "$path/bin", emptyList()))
                        else -> Unit
                    }
                }
                for (name in listOf("flutter", "node")) if (env.meta[name] == "present") {
                    val path = sdk.substringBeforeLast('/') + "/tools/$name"
                    add(ProfileTool(name, path, "$path/bin", if (name == "flutter") listOf("FLUTTER_ROOT") else emptyList()))
                }
            }
            return BuildProfile(target, home, login, digest, tools, env.savedTools)
        }
    }
}
