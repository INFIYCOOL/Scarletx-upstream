package ai.antigem.data.ide

import org.junit.Assert.*
import org.junit.Test

class BuildDiagnosticsTest {
    @Test fun kotlinFileUrisSpacesAndDeduplication() {
        val log = listOf(
            "\u001b[31me: file:///home/Test%20App/src/A+B.kt:142:19 Unresolved reference 'Build'.\u001b[0m",
            "e: file:///home/Test%20App/src/A+B.kt:142:19 Unresolved reference 'Build'.",
            "w: /home/Test App/src/Old.kt: (3, 10): Deprecated",
            "  > Task :app:compileDebugKotlin FAILED"
        ).joinToString("\n")
        val problems = BuildDiagnostics.parse(log, "/home/Test App/", "/home/Test App")
        assertEquals(2, problems.size)
        assertEquals(EditorLocation("/home/Test App/src/A+B.kt", 142, 19), problems[0].location)
        assertEquals("Unresolved reference 'Build'.", problems[0].message)
        assertFalse(problems[0].warning)
        assertEquals(EditorLocation("/home/Test App/src/Old.kt", 3, 10), problems[1].location)
        assertTrue(problems[1].warning)
    }

    @Test fun compilerLocationsUseRunFolderAndProjectRoot() {
        val log = """
            ../Main.java:31: error: cannot find symbol
            ./src/a.c:6:2: warning: unused variable
            error[E0425]: cannot find value
               --> src/lib.rs:3:8
              File "tests/a.py", line 8, in run
            /work/app/res/layout/main.xml:14: error: resource not found
        """.trimIndent()
        val p = BuildDiagnostics.parse(log, "/work/app", "/work/app/native")
        assertEquals(5, p.size)
        assertEquals(EditorLocation("/work/app/Main.java", 31), p[0].location)
        assertTrue(p[1].warning)
        assertEquals(EditorLocation("/work/app/native/src/a.c", 6, 2), p[1].location)
        assertEquals("error[E0425]: cannot find value", p[2].message)
        assertEquals(EditorLocation("/work/app/native/tests/a.py", 8), p[3].location)
        assertEquals(14, p[4].location.line)
    }

    @Test fun invalidPathsAndLocationsAreIgnored() {
        val log = """
            e: /work/app2/Other.kt:1:1 Foreign project
            e: file:///work/app/%2E%2E/a.kt:9:3 error
            e: file://host/work/app/a.kt:4:2 remote uri
            e: file:///work/app/a%00.kt:4:2 control byte
            e: file:///work/app/a.kt?token=key:4:2 query
            https://other.example/x.java:1: warning: test
            ../../escape.cpp:9:2: error: outside
            a.cpp:0:1: invalid
            b.cpp:1:0: invalid
            file.c:99999999999999:1: too large
            /proc/self/mem:12:34: entry
            ./bad.kt:2:3
        """.trimIndent()
        assertTrue(BuildDiagnostics.parse(log, "/work/app", "/work/app").isEmpty())
        assertNull(BuildDiagnostics.projectPath("/", "/work", "/a.kt"))
        assertNull(BuildDiagnostics.projectPath("work", "work", "a.kt"))
        assertEquals("/work/app/a.kt", BuildDiagnostics.projectPath("/work/app", "./src", "../a.kt"))
    }

    @Test fun boundedWhenLogsAreLarge() {
        val log = (1..500).joinToString("\n") { "Main.kt:$it:1: " + "x".repeat(800) }
        val p = BuildDiagnostics.parse(log, "/src", "/src")
        assertEquals(160, p.size)
        assertEquals(500, p.first().message.length)
    }
}
