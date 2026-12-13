package ai.antigem.data.ide

import org.junit.Assert.*
import org.junit.Test

class ProjectFindTest {
    private val request = ProjectFind("/project", "a+b", files = false, matchCase = false)

    @Test fun staleMatchesAreReplacedAndOpenBuffersWin() {
        val disk = FindResults(listOf("one", "two", "three").map { request.fromBridge(it, 1, 1, "a+b")!! })
        val result = request.withBuffers(disk, listOf("/project/one" to "removed", "/project/two" to "\n👋 A+B",
            "/other/file" to "a+b"))
        assertEquals(2, result.hits.size)
        assertEquals(EditorLocation("/project/two", 2, 4), result.hits.first().location)
        assertTrue(result.hits.first().inEditor)
        assertFalse(result.hits.last().inEditor)
        assertFalse(result.openOnly)
        assertTrue(request.copy(matchCase = true).withBuffers(null, listOf("/project/one" to "A+B")).hits.isEmpty())
    }

    @Test fun boundsAndPaths() {
        for (path in listOf("//outside", "../outside", "a/../b", "/a", "C:\\file", ".env", "dir/.hidden/file")) {
            assertNull(path, request.fromBridge(path, 1, 1, "text"))
        }
        assertNull(request.fromBridge("name", 0, 1, ""))
        assertFalse(request.copy(query = "a\nb").valid)
        assertFalse(request.copy(query = "ö".repeat(300)).valid)
        val results = request.withBuffers(null, listOf("/project/ex" to "a+b\n".repeat(300)))
        assertTrue(results.openOnly && results.partial)
        assertEquals(200, results.hits.size)
        val names = request.copy(files = true).withBuffers(null, listOf("/project/A+B.txt" to "", "/project/b" to "a+b"))
        assertEquals("/project/A+B.txt", names.hits.single().location.path)
    }
}
