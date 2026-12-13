package ai.antigem.data.ide

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class ProjectSymbolsTest {
    private val source = "agy_ide_bridge/pkg/handlers/editorassets/ide/declarations.rules"
    private val rules = ProjectSymbols.load(listOf(File(source), File("../$source")).first { it.isFile }.readText())
    private val root = "/src/app"

    @Test fun unsavedKotlinAndJavaDeclarationsUseExactColumns() {
        val a = "$root/A.kt"
        val files = listOf(
            "$root/B.java" to "public class Main {\n    public static void start(String[] args) {\n        return work();\n}\n}",
            a to "private val hidden = \"confidential\"\n  fun greet() = Unit\n// fun comment()\n",
            "$root/.env" to "var TOKEN=confidential",
            "/src/app2/C.kt" to "object WrongProject",
            "$root/test.py" to "async def helper():\n    pass",
            "$root/main.go" to "func (client *Client) Run() {}",
            "$root/src/abc.ts" to "export async function fetchDetails() {}",
            "$root/lib.cpp" to "static int add(int, int);"
        )
        val index = rules.openBuffers(root, files, a)
        assertFalse(index.partial)
        assertEquals(listOf("hidden","greet","Main","start","helper","Run","fetchDetails","add"), index.symbols.map { it.name })
        assertEquals(EditorLocation(a, 2, 7), index.symbols[1].location)
    }

    @Test fun rejectUnexpectedBridgePathsAndIdentifiers() {
        for (path in listOf("../app/X.kt", "/src/app/X.kt", "file:///test", "dir/../x", "dir/\nkt", "")) {
            assertNull(ProjectSymbols.fromDisk(root, path, "valid", 1, 1))
        }
        assertNull(ProjectSymbols.fromDisk(root, "A.kt", "my text", 1, 1))
        assertNull(ProjectSymbols.fromDisk(root, "A.kt", "myText", 0, 1))
        assertEquals("$root/Test App/A.kt", ProjectSymbols.fromDisk(root, "Test App/A.kt", "main", 2, 3)!!.location.path)
    }

    @Test fun completionsFavorCurrentFileAndRemoveStaleNames() {
        val file = "$root/A.kt"
        val disk = SymbolIndex(listOf(
            SourceSymbol("testRemoved", EditorLocation(file,1)),
            SourceSymbol("testAcrossFiles", EditorLocation("$root/B.kt",2)),
            SourceSymbol("testHere", EditorLocation("$root/B.kt",3))
        ))
        val memory = rules.openBuffers(root, listOf(file to "fun testHere() {}"), file)
        val index = disk.withBuffers(memory, setOf(file))
        assertEquals(listOf("testHere", "testAcrossFiles"), ProjectSymbols.completions(index, file, "tes"))
        assertTrue("suspend" in ProjectSymbols.completions(index, file, "sus"))
        assertTrue(ProjectSymbols.completions(index, file, "t").isEmpty())
        assertTrue(ProjectSymbols.completions(index, "$root/private.env", "tes").isEmpty())
        assertTrue(disk.withBuffers(SymbolIndex(emptyList()), setOf(file)).symbols.none { it.name == "testRemoved" })
    }

    @Test fun truncatedTabsAndLongLinesStayBounded() {
        val file = "$root/A.kt"
        val index = rules.openBuffers(root, listOf(file to "val a = 1\n".repeat(9000)), file)
        assertTrue(index.partial)
        assertEquals(3000, index.symbols.size)
        val large = rules.openBuffers(root, listOf(file to "fun ignored() = " + "x".repeat(700000)), file)
        assertTrue(large.partial)
        assertTrue(large.symbols.isEmpty())
        val binary = rules.openBuffers(root, listOf(file to "fun hidden() = 0\n\u0000"), file)
        assertTrue(binary.symbols.isEmpty())
    }
}
