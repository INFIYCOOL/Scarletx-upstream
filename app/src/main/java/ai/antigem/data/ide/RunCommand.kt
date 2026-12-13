package ai.antigem.data.ide

import java.io.File

/** The display command never contains the values from the profile's environment. */
class RunCommand private constructor(
    val command: String,
    val folder: String,
    val exports: String,
    internal val executable: String = command
) {
    companion object {
        private val variable = Regex("""\$\{(workspaceFolder|file|fileBasename|fileBasenameNoExtension|fileDirname|fileExt)\}""")
        private val envKey = Regex("[A-Za-z_][A-Za-z0-9_]*")
        internal fun quote(value: String) = "'" + value.replace("'", "'\\''") + "'"

        internal fun quick(display: String, script: String, assignments: String, root: String, file: String?): RunCommand? {
            val command = resolve(RunConfiguration(name = "", command = script), root, file) ?: return null
            return RunCommand(display, command.folder, assignments, command.command)
        }

        fun needsFile(profile: RunConfiguration): Boolean =
            (listOfNotNull(profile.command, profile.cwd) + profile.args.orEmpty() + profile.env.orEmpty().values).any {
                text -> variable.findAll(text).any { it.groupValues[1] != "workspaceFolder" }
            }

        /** Shared by IDE and Run. Only the command is shell code. Arguments and env values are data. */
        fun resolve(profile: RunConfiguration, projectPath: String, activeFile: String? = null): RunCommand? {
            val command = profile.command?.takeIf { it.isNotBlank() } ?: return null
            val file = activeFile?.takeIf { it.isNotBlank() }?.let(::File)
            if (file == null && needsFile(profile)) return null
            val root = projectPath.ifBlank { file?.parent.orEmpty() }
            val values = mapOf(
                "workspaceFolder" to root,
                "file" to file?.path.orEmpty(),
                "fileBasename" to file?.name.orEmpty(),
                "fileBasenameNoExtension" to file?.nameWithoutExtension.orEmpty(),
                "fileDirname" to (file?.parent ?: root),
                "fileExt" to (file?.extension?.takeIf { it.isNotEmpty() }?.let { ".$it" } ?: "")
            )
            fun expand(text: String) = variable.replace(text) { values.getValue(it.groupValues[1]) }
            val cwd = profile.cwd?.trim()?.takeIf { it.isNotEmpty() }?.let(::expand) ?: root
            val dir = when {
                cwd.startsWith("/") || cwd == "~" || cwd.startsWith("~/") || root.isBlank() || cwd == root -> cwd
                else -> root.trimEnd('/') + "/" + cwd.removePrefix("./")
            }
            if (profile.env.orEmpty().keys.any { !envKey.matches(it) }) return null
            val exports = profile.env.orEmpty().entries.joinToString("") { (key, value) ->
                "export $key=${quote(expand(value))}\n"
            }
            val args = profile.args.orEmpty().joinToString("") { " " + quote(expand(it)) }
            val complete = expandCommand(command, values) + args
            if (listOf(dir, exports, complete).any { '\u0000' in it }) return null
            return RunCommand(complete, dir, exports)
        }

        // Existing templates use both quoted and unquoted placeholders. Insert paths literally in either case.
        private fun expandCommand(text: String, values: Map<String, String>): String = buildString {
            var quoting = ' '
            var pos = 0
            for (match in variable.findAll(text)) {
                while (pos < match.range.first) {
                    val c = text[pos++]
                    append(c)
                    if (c == '\\' && quoting != '\'' && pos < match.range.first) append(text[pos++])
                    else if (c == quoting) quoting = ' '
                    else if (quoting == ' ' && (c == '"' || c == '\'')) quoting = c
                }
                val value = values.getValue(match.groupValues[1])
                when (quoting) {
                    '"' -> value.forEach { if (it in "\\\"$`") append('\\'); append(it) }
                    '\'' -> append(value.replace("'", "'\\''"))
                    else -> append(quote(value))
                }
                pos = match.range.last + 1
            }
            append(text.substring(pos))
        }
    }
}
