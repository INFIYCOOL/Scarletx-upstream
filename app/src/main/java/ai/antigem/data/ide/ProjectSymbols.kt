package ai.antigem.data.ide

internal data class SourceSymbol(val name: String, val location: EditorLocation)
internal data class SymbolIndex(val symbols: List<SourceSymbol>, val partial: Boolean = false) {
    /** Open buffers have the newest contents, even if all their declarations have just been deleted. */
    fun withBuffers(open: SymbolIndex, paths: Set<String>) = SymbolIndex(
        open.symbols + symbols.filterNot { it.location.path in paths }, partial || open.partial
    )
}

/** Lexical declarations shared with the bridge, with no project evaluation or language server dependency. */
internal class ProjectSymbols private constructor(private val patterns: Map<String, List<Regex>>) {
    companion object {
        const val ASSET = "ide/declarations.rules"
        private const val MAX_PER_BUFFER = 512 * 1024
        private const val MAX_TOTAL = 2 * 1024 * 1024
        private const val MAX_SYMBOLS = 3000
        private val identifiers = Regex("""[A-Za-z_][A-Za-z_0-9]{0,127}""")
        private val languageWords = mapOf(
            "kt,kts" to "abstract actual as break by class companion const constructor continue data else enum expect false final for fun if import in infix init inline interface internal is lateinit null object open operator out override package private protected public return sealed suspend this throw true try typealias val var when while",
            "java" to "abstract boolean break byte catch char class double else enum extends false final for if implements import instanceof int interface long new null package private protected public record return static String super switch this throw throws true try void while",
            "c,h,cpp,cc,cxx,hpp,cs" to "auto bool break case char class const constexpr continue default double else enum extern false float for if inline int long namespace private protected public return sizeof static struct switch true typedef unsigned virtual void while",
            "py,pyi" to "async await break class continue def elif else except False finally for from if import in lambda None pass raise return self True try while with yield",
            "js,mjs,cjs,jsx,ts,tsx" to "async await break catch class const default else export extends false for from function if import interface let new null return static switch this throw true try type undefined var while",
            "go" to "break case chan const continue default defer else fallthrough false for func go if import interface map nil package range return select string struct switch true type var",
            "rs" to "async await break const continue crate else enum false fn for if impl let loop match mod mut pub return self static struct trait true type unsafe use where while",
            "sh,bash,zsh" to "break case continue done echo elif else esac exit export false fi for function if local printf return then true while"
        ).flatMap { (extensions, words) -> extensions.split(',').map { it to words.split(' ') } }.toMap()

        fun load(rules: String): ProjectSymbols {
            val patterns = mutableMapOf<String, MutableList<Regex>>()
            for (line in rules.lineSequence().map { it.trim() }) {
                if (line.isEmpty() || line.startsWith('#')) continue
                val regex = Regex(line.substringAfter(' '))
                for (ext in line.substringBefore(' ').split(',')) patterns.getOrPut(ext) { mutableListOf() } += regex
            }
            return ProjectSymbols(patterns)
        }

        /** Accept only well-formed relative source locations from a bridge. */
        fun fromDisk(root: String, file: String, name: String, line: Int, column: Int): SourceSymbol? {
            if (!identifiers.matches(name) || line < 1 || column < 1 || file.startsWith('/') ||
                file.split('/').any { it == ".." || it == "." || it.isBlank() }) return null
            val path = BuildDiagnostics.projectPath(root, root, file) ?: return null
            return SourceSymbol(name, EditorLocation(path, line, column))
        }

        /** Prefix calculated by Sora's completion thread. Values and file contents never appear in the popup. */
        fun completions(index: SymbolIndex, path: String, prefix: String): List<String> {
            if (prefix.length < 2 || !identifiers.matches(prefix)) return emptyList()
            val extension = path.substringAfterLast('.', "").lowercase()
            val words = languageWords[extension] ?: return emptyList()
            val result = linkedSetOf<String>()
            fun matches(name: String) = name.length > prefix.length && name.startsWith(prefix, ignoreCase = true)
            for (current in listOf(true, false)) {
                for (symbol in index.symbols) {
                    if ((symbol.location.path == path) == current && matches(symbol.name)) result += symbol.name
                    if (result.size >= 24) return result.toList()
                }
            }
            for (word in words) if (matches(word)) result += word
            return result.take(24)
        }
    }

    /** Active buffer first. Bound memory and work on large or generated files. */
    fun openBuffers(root: String, buffers: List<Pair<String, String>>, activePath: String?): SymbolIndex {
        val symbols = mutableListOf<SourceSymbol>()
        var scanned = 0
        var partial = false
        for ((path, text) in buffers.sortedBy { it.first != activePath }) {
            val rules = patterns[path.substringAfterLast('.', "").lowercase()] ?: continue
            if (BuildDiagnostics.projectPath(root, root, path) != path) continue
            val count = minOf(text.length, MAX_PER_BUFFER, MAX_TOTAL - scanned)
            if (count < text.length) partial = true
            if (count == 0) continue
            scanned += count
            val sample = text.take(count)
            if ('\u0000' in sample) continue
            for ((number, line) in sample.lineSequence().withIndex()) {
                if (line.length !in 1..1024 || line.isBlank()) continue
                val code = line.trimStart()
                if (code.startsWith("return ") || code.startsWith("throw ") || code.startsWith("new ") || code.startsWith("else ")) continue
                val match = rules.firstNotNullOfOrNull { it.find(line)?.groups?.get(1) } ?: continue
                symbols += SourceSymbol(match.value, EditorLocation(path, number + 1, match.range.first + 1))
                if (symbols.size >= MAX_SYMBOLS) return SymbolIndex(symbols, true)
            }
        }
        return SymbolIndex(symbols, partial)
    }
}
