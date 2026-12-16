package ai.antigem.data.ide

import java.util.UUID

/** An address in the picker. Terminal output can never request execution. */
internal data class QuickSearch(val category: String = "", val query: String = "", val command: String = "") {
    private fun resolve(categories: List<QuickCategory>): QuickSearch {
        if (!query.startsWith('@')) return this
        val text = query.drop(1)
        val match = categories.filter { it.name.isNotBlank() &&
            (text.equals(it.name, true) || text.startsWith(it.name + ":", true)) }
            .maxByOrNull { it.name.length } ?: return this
        return QuickSearch(match.id, text.drop(match.name.length).removePrefix(":").trim())
    }

    companion object {
        fun parse(text: String, book: QuickLibrary): QuickSearch? {
            if (!text.startsWith('/')) return null
            val name = text.drop(1).takeWhile { !it.isWhitespace() }
            if (!QuickAliases.valid(name)) return null
            val rest = text.drop(name.length + 1).trim()
            if (name == book.searchAlias) return QuickSearch(query = rest).resolve(book.categories)
            book.categories.find { it.shortcut == name }?.let { return QuickSearch(it.id, rest) }
            return book.commands.find { it.alias == name }?.let { QuickSearch(query = rest, command = it.id) }
        }
    }
}

/**
 * Load one tab's alias snapshot in the interactive Bash, after login profiles.
 * No prompt text, clipboard or terminal output is ever executed by the app.
 * Direct commands stay in Bash and can only run by invoking a local function.
 */
internal class QuickSlash {
    private val marker = "antigem-quick-${UUID.randomUUID()}:"

    fun receive(title: String): String? {
        if (!title.startsWith(marker)) return null
        val text = title.removePrefix(marker)
        if (text.length > 1050 || text.any(Char::isISOControl) || !text.startsWith('/')) return null
        return text.takeIf { QuickAliases.valid(it.drop(1).substringBefore(' ')) }
    }

    // The launcher passes only a private path (Termux) or an inherited here-document
    // (Ubuntu). No command text or saved values are part of argv or the environment.
    fun prompt(): String = $$"""
        if [[ ${ANTIGEM_QUICK_FD-} == 9 ]]; then
            __ag_register <&9
            exec 9<&-
        elif [[ -n ${ANTIGEM_QUICK_TABLE-} && -r $ANTIGEM_QUICK_TABLE ]]; then
            __ag_register < "$ANTIGEM_QUICK_TABLE"
        else
            __ag_register <<< $'q\n$${QuickAliases.builtins.joinToString("\\n")}'
        fi
    """.trimIndent().let(::promptWith)

    /** Guests receive names only, never the command bodies, direct permissions or values.
     * Reserve space for shell quoting inside the Droidspaces 4096-byte login command. */
    fun guestPrompt(book: QuickLibrary): String {
        val names = sequenceOf(book.searchAlias) + book.categories.asSequence().map { it.shortcut } +
            book.commands.asSequence().filter { it.project.isEmpty() }.map { it.alias }
        val lines = buildString {
            for (name in names.filter(QuickAliases::valid).distinct()) {
                if (length + name.length + 2 > 1024) break
                append(name).append("\\n")
            }
        }
        return promptWith("__ag_register <<< $'${lines}'")
    }

    private fun promptWith(registration: String): String = $$"""
        : ag_quick_start
        if [[ ${#PROMPT_COMMAND[@]} == 1 && $PROMPT_COMMAND == ': ag_quick_start'*': ag_quick_end' ]]; then
            unset PROMPT_COMMAND
        elif [[ ${PROMPT_COMMAND[0]-} == ': ag_quick_start'*': ag_quick_end' ]]; then
            PROMPT_COMMAND[0]=''
        fi
        if [[ -z ${POSIXLY_CORRECT-} ]] && ! declare -F __antigem_quick >/dev/null; then
            declare -gA __ag_direct=()
            function __antigem_quick {
                local __ag_name="${1-}"
                [[ $__ag_name =~ ^[a-z][a-z0-9_-]{0,31}$ ]] || return 1
                shift
                if [[ -n ${__ag_direct[$__ag_name]-} ]]; then
                    [[ $# == 0 && -z ${__ag_running-} ]] || return 2
                    local __ag_running=1
                    builtin eval -- "${__ag_direct[$__ag_name]}"
                    return
                fi
                local text="$*"
                [[ -t 1 && ${#text} -le 512 && $text != *[[:cntrl:]]* ]] || return 1
                builtin printf '\033[22;0t\033]2;$$marker/%s %s\007\033[23;0t' "$__ag_name" "$text"
            }
            function __ag_register {
                local name body
                while IFS=$'\t' read -r name body; do
                    [[ $name =~ ^[a-z][a-z0-9_-]{0,31}$ ]] || continue
                    [[ ! -e /$name && ! -L /$name ]] && ! declare -F "/$name" >/dev/null || continue
                    builtin eval "function /$name { __antigem_quick $name \"\$@\"; }"
                    if [[ -n $body ]]; then __ag_direct[$name]="$body"; fi
                done
            }
            $${registration.replace("\n", "\n            ")}
            unset -f __ag_register
            unset ANTIGEM_QUICK_FD ANTIGEM_QUICK_TABLE
        fi
        : ag_quick_end
    """.trimIndent()

    // Ubuntu's systemd profile sets PROMPT_COMMAND as a Bash array in the outer
    // su -l shell. Bash cannot export arrays. env supplies a scalar to the child.
    fun login(): String = $$"""
        if [ "${SHELL##*/}" = bash ] && [ -x /usr/bin/env ] && [ -z "${PROMPT_COMMAND:-}" ]; then
            if command -v __ag_open_table >/dev/null 2>&1; then
                __ag_open_table && export ANTIGEM_QUICK_FD=9
            fi
            exec /usr/bin/env PROMPT_COMMAND=$${RunCommand.quote(prompt())} "$SHELL" -l
        fi
        exec "${SHELL:-/bin/bash}" -l
    """.trimIndent()
}
