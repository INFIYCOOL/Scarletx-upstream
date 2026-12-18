package ai.antigem.data.ide

import java.io.File
import java.net.URI

/** Editor positions use one-based line and column numbers, as reported by compilers. */
internal data class EditorLocation(val path: String, val line: Int, val column: Int = 1)
internal data class BuildProblem(val location: EditorLocation, val message: String, val warning: Boolean)

/** A bounded, local interpretation of terminal text. Parsing never reads files or opens URLs. */
internal object BuildDiagnostics {
    private val colors = Regex("""\u001b\[[0-9;?]*[a-zA-Z]""")
    private val python = Regex("""^File "([^"]+)", line (\d+)(?:, (.*))?$""")
    private val location = Regex("""^(.+?):(?:\s*\((\d+),\s*(\d+)\)|(\d+)(?::(\d+))?)(?:\s*:\s*|\s+|$)(.*)$""")
    private val severity = Regex("""^(e|w|error|warning):\s+""", RegexOption.IGNORE_CASE)
    private val extension = Regex("""\.[A-Za-z][A-Za-z0-9_+-]{0,20}$""")

    /** Use the remote Linux spelling too. Android cannot canonicalize a server or chroot path. */
    fun projectPath(root: String, cwd: String, reference: String): String? {
        if (!root.startsWith('/') || root.startsWith("//")) return null
        val base = File(root).normalize().path.trimEnd('/')
        if (base.isBlank()) return null
        val path = if (reference.startsWith("file:/")) {
            val uri = runCatching { URI(reference.replace(" ", "%20")) }.getOrNull() ?: return null
            if (uri.rawAuthority != null || uri.rawQuery != null || uri.rawFragment != null) return null
            uri.path ?: return null
        } else reference
        if (path.isBlank() || path.startsWith("//") || path.startsWith("~") || ':' in path || '\\' in path ||
            path.any { it.isISOControl() }) return null
        val dir = if (cwd.startsWith('/')) File(cwd) else File(base, cwd)
        val file = (if (path.startsWith('/')) File(path) else File(dir, path)).normalize().path
        return file.takeIf { it.startsWith("$base/") && it != "$base/" }
    }

    fun parse(output: String, root: String, cwd: String): List<BuildProblem> {
        val result = linkedSetOf<BuildProblem>()
        var rustMessage: String? = null
        for (raw in output.takeLast(512 * 1024).lineSequence()) {
            if (raw.length > 4096) continue
            val line = colors.replace(raw, "").trim()
            if (line.startsWith("error[") || line.startsWith("error:") || line.startsWith("warning:")) {
                rustMessage = line
            }
            val level = severity.find(line)?.groupValues?.get(1)?.lowercase()
            val arrow = line.startsWith("-->")
            val source = line.replaceFirst(severity, "").removePrefix("-->").trimStart()
            val py = python.matchEntire(source)
            val match = py ?: location.matchEntire(source) ?: continue
            val g = match.groupValues
            val path = projectPath(root, cwd, g[1]) ?: continue
            if (!extension.containsMatchIn(path.substringAfterLast('/'))) continue
            val row = (if (py != null || g[2].isNotEmpty()) g[2] else g[4]).toIntOrNull() ?: continue
            val col = (if (py != null) "" else g[3].ifEmpty { g[5] }).ifEmpty { "1" }.toIntOrNull() ?: continue
            if (row <= 0 || col <= 0) continue
            val message = when {
                py != null -> g[3]
                arrow -> rustMessage ?: g[6]
                else -> g[6]
            }.trim()
            if (arrow) rustMessage = null
            if (level == null && !arrow && py == null && message.isEmpty()) continue
            val warning = level == "w" || level == "warning" || message.startsWith("warning:", ignoreCase = true)
            result += BuildProblem(EditorLocation(path, row, col), message.take(500), warning)
            if (result.size >= 160) break
        }
        return result.toList()
    }
}
