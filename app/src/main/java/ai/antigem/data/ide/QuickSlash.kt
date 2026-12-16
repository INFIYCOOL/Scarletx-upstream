package ai.antigem.data.ide

import java.util.UUID

/** An address in the picker. It cannot select, insert or execute a command. */
internal data class QuickSearch(val category: String = "", val query: String = "") {
    fun resolve(categories: List<QuickCategory>): QuickSearch {
        if (category.isNotEmpty() || !query.startsWith('@')) return this
        val text = query.drop(1)
        val match = categories.filter { it.name.isNotBlank() &&
            (text.equals(it.name, true) || text.startsWith(it.name + ":", true)) }
            .maxByOrNull { it.name.length } ?: return this
        return QuickSearch(match.id, text.drop(match.name.length).removePrefix(":").trim())
    }

    companion object {
        private val builtins = QuickCategory.defaults.map { it.id }
        val shortcuts = listOf("q") + builtins

        // Also accepted in the app's search box, including when Bash is unavailable.
        fun parse(text: String): QuickSearch? {
            if (!text.startsWith('/')) return null
            val name = text.drop(1).takeWhile { !it.isWhitespace() }
            if (name !in shortcuts) return null
            return QuickSearch(if (name == "q") "" else name, text.drop(name.length + 1).trim())
        }
    }
}

/**
 * Bash only accepts slash-named functions in its normal mode. Use its first prompt
 * to define them in this shell, without editing dotfiles or hooking terminal input.
 * The bundled terminal delivers OSC 2 synchronously. Save/restore its title around
 * each request so the same search can be repeated without changing the tab name.
 */
internal class QuickSlash {
    private val marker = "antigem-quick-${UUID.randomUUID()}:"

    fun receive(title: String): QuickSearch? {
        if (!title.startsWith(marker)) return null
        val text = title.removePrefix(marker)
        if (text.length > 1050 || text.any(Char::isISOControl)) return null
        return QuickSearch.parse(text)
    }

    fun prompt(): String = buildString {
        // A profile may have appended its own hook or converted this to an array.
        // Unset only the standalone initializer and leave composite hooks intact.
        append(": ag_quick_start; ")
        append("if [[ \${#PROMPT_COMMAND[@]} == 1 && \$PROMPT_COMMAND == ': ag_quick_start;'*': ag_quick_end' ]]; then unset PROMPT_COMMAND; fi; ")
        append("if [[ -z \${POSIXLY_CORRECT-} ]] && ! declare -F __antigem_quick >/dev/null; then ")
        append("function __antigem_quick { local name=\"\${1-}\"; shift; local text=\"\$*\"; ")
        append("[[ -n \$name && \$name != *[!a-z]* ]] || return 1; ")
        append("[[ -t 1 && \${#text} -le 512 && \$text != *[[:cntrl:]]* ]] || return 1; ")
        append("builtin printf '\\033[22;0t\\033]2;$marker/%s %s\\007\\033[23;0t' \"\$name\" \"\$text\"; }; ")
        for (name in QuickSearch.shortcuts) {
            // Fixed names only. Never shadow a real path or an existing shell function.
            append("if [[ ! -e /$name && ! -L /$name ]] && ! declare -F /$name >/dev/null; then ")
            append("function /$name { __antigem_quick $name \"\$@\"; }; fi; ")
        }
        append("fi; : ag_quick_end")
    }

    fun login(): String = """
        if [ "${'$'}{SHELL##*/}" = bash ] && [ -z "${'$'}{PROMPT_COMMAND:-}" ]; then
            export PROMPT_COMMAND=${RunCommand.quote(prompt())}
        fi
        exec "${'$'}{SHELL:-/bin/bash}" -l
    """.trimIndent()
}
