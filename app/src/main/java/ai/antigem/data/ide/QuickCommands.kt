package ai.antigem.data.ide

import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.Serializable

/** Application-private templates, never loaded from a repository or a remote host. */
@Serializable
internal data class QuickCommand(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val body: String,
    val project: String = "",
    val pinned: Boolean = false
)

@Serializable
internal data class QuickVariable(
    val name: String,
    val description: String = "",
    val value: String = "",
    val project: String = ""
) {
    val token get() = "@[\$$name]"
    val valid get() = QuickTemplate.name.matches(name) && description.length <= 512 &&
        value.length <= 4096 && (description + value).none { it.isISOControl() }
}

@Serializable
internal data class QuickLibrary(
    val version: Int = 1,
    val commands: List<QuickCommand> = defaults,
    val variables: List<QuickVariable> = emptyList()
) {
    companion object {
        val defaults = listOf(
            QuickCommand("status", "git status", "git status -sb"),
            QuickCommand("log", "git log", "git log --oneline --decorate -12"),
            QuickCommand("diff", "git diff", "git diff"),
            QuickCommand("staged", "git diff --staged", "git diff --staged"),
            QuickCommand("branches", "git branch", "git branch -vv"),
            QuickCommand("switch", "git switch", "git switch -- @[\$BRANCH]"),
            QuickCommand("add", "git add", "git add -- @[\$PATHSPEC]"),
            QuickCommand("commit", "git commit", "git commit -m @[\$MESSAGE]"),
            QuickCommand("fetch", "git fetch", "git fetch"),
            QuickCommand("pull", "git pull", "git pull --ff-only"),
            QuickCommand("push", "git push", "git push"),
            QuickCommand("upstream", "git push -u", "git push -u origin HEAD"),
            QuickCommand("gradle", "Gradle", "./gradlew tasks"),
            QuickCommand("pwd", "pwd", "pwd"),
            QuickCommand("ls", "ls", "ls -la")
        )

        fun scope(target: String, path: String): String {
            if (path.isBlank()) return ""
            val input = target + "\u0000" + path.trimEnd('/').ifEmpty { "/" }
            return MessageDigest.getInstance("SHA-256").digest(input.toByteArray()).joinToString("") {
                (it.toInt() and 255).toString(16).padStart(2, '0')
            }
        }
    }

    fun visible(project: String) = commands.filter { it.project.isEmpty() || it.project == project }
        .sortedByDescending { it.pinned }

    fun variablesFor(project: String) = variables.filter { it.project.isEmpty() || it.project == project }
        .sortedBy { it.project.isNotEmpty() }.associateBy { it.name }

    fun put(item: QuickCommand): QuickLibrary {
        require(item.name.isNotBlank() && item.name.length <= 128 && item.name.none { it.isISOControl() })
        require(QuickTemplate.parse(item.body) != null)
        return copy(commands = if (commands.any { it.id == item.id }) commands.map { if (it.id == item.id) item else it }
            else listOf(item) + commands)
    }

    fun put(item: QuickVariable): QuickLibrary {
        require(item.valid)
        return copy(variables = variables.filterNot { it.project == item.project && it.name == item.name } + item)
    }

    /** Restore deleted examples only. An edited or pinned example stays as the user left it. */
    fun addMissing() = copy(commands = commands + defaults.filter { d -> commands.none { it.id == d.id } })

    fun references(item: QuickVariable, project: String) = visible(project).filter { cmd ->
        item.token in cmd.body && (item.project.isEmpty() || cmd.project.isEmpty() || cmd.project == item.project)
    }
}

internal class QuickTemplate private constructor(val body: String, val names: List<String>) {
    companion object {
        val name = Regex("[A-Za-z_][A-Za-z0-9_]{0,63}")
        private val token = Regex("""@\[\$([A-Za-z_][A-Za-z0-9_]{0,63})]""")
        private val separators = " \n;|&"

        // Values are arguments, not shell fragments. Templates with no tokens stay ordinary shell scripts.
        // For token templates insist on unquoted, whole words in simple commands. No heredocs or nested parsers.
        fun parse(text: String): QuickTemplate? {
            if (text.isBlank() || text.length > 16384 || text.any { it.isISOControl() && it != '\n' }) return null
            if ("@[\$" !in text) return QuickTemplate(text, emptyList())
            var quote: Char? = null
            var i = 0
            val names = linkedSetOf<String>()
            while (i < text.length) {
                val c = text[i]
                if (text.startsWith("@[\$", i)) {
                    if (quote != null || i == 0 || text[i - 1] != ' ') return null
                    val m = token.matchAt(text, i) ?: return null
                    i = m.range.last + 1
                    if (i < text.length && text[i] !in separators) return null
                    names += m.groupValues[1]
                    continue
                }
                if (c == '\\' && quote != '\'') {
                    if (i + 1 >= text.length || text.startsWith("@[\$", i + 1)) return null
                    i += 2
                    continue
                }
                if (quote != '\'' && (c == '`' || text.startsWith("$(", i) || text.startsWith("\$'", i))) return null
                if (quote == null && (c == '(' || c == ')' || text.startsWith("<<", i))) return null
                if (quote == c) quote = null else if (quote == null && (c == '\'' || c == '"')) quote = c
                i++
            }
            return if (quote == null && names.size <= 32) QuickTemplate(text, names.toList()) else null
        }
    }

    private fun valid(values: Map<String, String>) = names.all { key ->
        values[key]?.let { it.isNotEmpty() && it.length <= 4096 && it.none(Char::isISOControl) } == true
    }

    /** Only one inert line can be pasted. Sending Enter remains a separate user action. */
    fun line(values: Map<String, String>): String? {
        if (!valid(values) || '\n' in body) return null
        val line = token.replace(body) { RunCommand.quote(values.getValue(it.groupValues[1])) }
        return line.takeIf { it.toByteArray().size <= 4095 }
    }

    /** Pass data separately from the display command and from IDE path substitutions. */
    fun resolve(values: Map<String, String>, folder: String, activeFile: String?): RunCommand? {
        if (!valid(values)) return null
        val keys = names.withIndex().associate { it.value to "__ANTIGEM_QUICK_${it.index}" }
        val script = token.replace(body) { "\"\$${keys.getValue(it.groupValues[1])}\"" }
        val vars = keys.entries.joinToString("") { (key, env) ->
            "$env=${RunCommand.quote(values.getValue(key))}\n"
        }
        return RunCommand.quick(body, script, vars, folder, activeFile)
    }
}
