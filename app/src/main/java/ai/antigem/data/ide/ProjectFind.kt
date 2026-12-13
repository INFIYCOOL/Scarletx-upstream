package ai.antigem.data.ide

internal data class ProjectHit(val location: EditorLocation, val preview: String = "", val inEditor: Boolean = false)
internal data class FindResults(val hits: List<ProjectHit>, val partial: Boolean = false, val openOnly: Boolean = false)

internal data class ProjectFind(val root: String, val query: String, val files: Boolean, val matchCase: Boolean) {
    val valid get() = root.startsWith("/") && root.trimEnd('/').isNotBlank() && query.isNotBlank() &&
        query.none { it.isISOControl() } && query.toByteArray().size <= 512

    fun fromBridge(relative: String, line: Int, column: Int, preview: String): ProjectHit? {
        if (relative.startsWith("/") || relative.length > 768 || relative.split('/').any { it.isBlank() || it.startsWith('.') } ||
            line !in 1..524289 || column !in 1..524289 || preview.length > 256) return null
        val path = BuildDiagnostics.projectPath(root, root, relative) ?: return null
        return ProjectHit(EditorLocation(path, line, column), preview.filterNot { it.isISOControl() && it != '\t' })
    }

    /** Prefer the currently visible text, even after the last occurrence in a file was deleted. */
    fun withBuffers(disk: FindResults?, buffers: List<Pair<String, String>>): FindResults {
        require(valid)
        val hits = mutableListOf<ProjectHit>()
        val paths = buffers.mapTo(mutableSetOf()) { it.first }
        var partial = disk?.partial == true
        var total = 0
        for ((path, text) in buffers.distinctBy { it.first }) {
            if (BuildDiagnostics.projectPath(root, root, path) != path) continue
            if (hits.size == 200) { partial = true; break }
            if (files) {
                if (path.removePrefix(root.trimEnd('/') + "/").contains(query, ignoreCase = !matchCase)) {
                    hits += ProjectHit(EditorLocation(path, 1), inEditor = true)
                }
                continue
            }
            if (text.length > 524288 || total + text.length > 2097152) { partial = true; continue }
            total += text.length
            for ((i, line) in text.lineSequence().withIndex()) {
                val at = line.indexOf(query, ignoreCase = !matchCase)
                if (at < 0) continue
                val excerpt = line.substring(maxOf(0, at - 60), minOf(line.length, at + 180)).trim()
                hits += ProjectHit(EditorLocation(path, i + 1, at + 1), excerpt, true)
                if (hits.size >= 200) { partial = true; break }
            }
        }
        val remaining = disk?.hits.orEmpty().filterNot { it.location.path in paths }
        return FindResults((hits + remaining).take(200), partial || hits.size + remaining.size > 200, disk == null)
    }
}
