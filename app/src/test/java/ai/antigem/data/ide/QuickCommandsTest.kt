package ai.antigem.data.ide

import java.io.File
import com.termux.terminal.TerminalEmulator
import com.termux.terminal.TerminalOutput
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QuickCommandsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun slashShortcutsRecognizeOnlyWholeNamesAndThisSession() {
        assertEquals(QuickSearch(), QuickSearch.parse("/q"))
        assertEquals(QuickSearch("git", "push --tags"), QuickSearch.parse("/git   push --tags "))
        assertEquals(QuickSearch("", "freier Speicher"), QuickSearch.parse("/q freier Speicher"))
        val custom = QuickCategory(name = "Mein NAS", icon = QuickIcon.Server)
        val search = QuickSearch.parse("/q @mein nas: status")!!
        assertEquals(QuickSearch(custom.id, "status"), search.resolve(listOf(custom)))
        assertEquals(search, search.resolve(QuickCategory.defaults))
        listOf("/git/config", "/github", "/usr/bin", "git", " /q").forEach { assertNull(QuickSearch.parse(it)) }
        val slash = QuickSlash()
        val prefix = Regex("antigem-quick-[0-9a-f-]+:").find(slash.prompt())!!.value
        QuickCategory.defaults.forEach { category ->
            assertTrue(slash.prompt().contains("function /${category.id} "))
            val text = "$prefix/${category.id} Größe"
            assertEquals(QuickSearch(category.id, "Größe"), slash.receive(text))
            assertNull(QuickSlash().receive(text))
        }
        assertNull(slash.receive("$prefix/git x\u001b]2;"))
        assertNull(slash.receive("$prefix/git " + "x".repeat(1100)))
    }

    @Test fun bundledTerminalRestoresTheTabAfterRepeatedSplitRequests() {
        val slash = QuickSlash()
        val marker = Regex("antigem-quick-[0-9a-f-]+:").find(slash.prompt())!!.value
        val requests = mutableListOf<QuickSearch>()
        val output = object : TerminalOutput() {
            override fun titleChanged(oldTitle: String?, newTitle: String?) {
                slash.receive(newTitle.orEmpty())?.let(requests::add)
            }
            override fun write(bytes: ByteArray, offset: Int, count: Int) = fail("unexpected response")
            override fun onCopyTextToClipboard(text: String) = fail("unexpected clipboard")
            override fun onPasteTextFromClipboard() = fail("unexpected paste")
            override fun onBell() = fail("unexpected bell")
            override fun onColorsChanged() = Unit
        }
        val terminal = TerminalEmulator(output, 80, 24, 2000, null)
        val signal = "\u001b[22;0t\u001b]2;$marker/git Größe\u0007\u001b[23;0t"
        val bytes = ("\u001b]2;MyTab\u0007" + signal.repeat(2)).toByteArray()
        bytes.forEach { terminal.append(byteArrayOf(it), 1) }
        assertEquals(listOf(QuickSearch("git", "Größe"), QuickSearch("git", "Größe")), requests)
        assertEquals("MyTab", terminal.title)
    }

    @Test fun movingVisibleCommandsPreservesOtherFoldersHistoryAndBothExportFormats() {
        val a = QuickCommand(name = "Alpha", body = "pwd")
        val hidden = a.copy(id = "hidden", project = QuickLibrary.scope("local", "/elsewhere"))
        val b = a.copy(id = "b", name = "Beta", pinned = true)
        val c = a.copy(id = "c", name = "Charlie")
        val book = QuickLibrary(commands = listOf(hidden, a, b, c)).used(c)
        assertEquals(listOf(b, a, c), book.visible(""))
        val sorted = book.orderCommands(listOf(a, b))
        assertEquals(listOf(a, hidden, b, c), sorted.commands)
        assertEquals(listOf(a, b, c), sorted.visible(""))
        assertEquals(listOf(c), sorted.recentFor(""))
        assertEquals(c.id, sorted.put(c.copy(pinned = true)).visible("").first().id)
        assertTrue(runCatching { sorted.orderCommands(listOf(b, b)) }.isFailure)
        assertTrue(runCatching { sorted.orderCommands(listOf(b.copy(name = "unknown"))) }.isFailure)
        for (format in QuickFormat.entries) {
            assertEquals(sorted, QuickArchive.read(QuickArchive.export(sorted, format, true).inputStream()))
        }
        val categories = book.categories
        assertEquals(categories.reversed(), categories.reorderVisible(categories.reversed()))
    }

    @Test fun reviewPersistsOnlyExplicitValuesAndKeepsVariableDescriptionsAndOrder() {
        val project = QuickLibrary.scope("local", "/here")
        val a = QuickVariable("HOST", "My host", "before")
        val b = QuickVariable("PORT", "Port")
        val book = QuickLibrary(variables = listOf(a, b))
        val values = mapOf("PORT" to "443", "HOST" to "after", "USER" to "test")
        assertEquals(book, book.rememberValues(project, values, emptyMap()))
        val local = book.rememberValues(project, values, mapOf("HOST" to project, "USER" to ""))
        assertEquals(a, local.variablesFor("")["HOST"])
        assertEquals(a.copy(project = project, value = "after"), local.variablesFor(project)["HOST"])
        assertEquals(b, local.variablesFor(project)["PORT"])
        assertEquals("test", local.variablesFor("")["USER"]!!.value)
        assertTrue(runCatching { local.rememberValues(project, values, mapOf("HOST" to "")) }.isFailure)
        assertTrue(runCatching { book.rememberValues(project, values, mapOf("HOST" to "other")) }.isFailure)
        assertEquals(listOf(a.copy(value = "after"), b), book.rememberValues(project, values, mapOf("HOST" to "")).variables)
    }

    @Test fun gitSuggestionsRespectTheSelectedRemoteAndNestedBranchNames() {
        val refs = QuickGitRefs(listOf("dev"), listOf("origin", "org"),
            listOf("origin/main", "org/feature/name"))
        assertEquals(refs.remotes, refs.choices("REMOTE"))
        assertEquals(refs.local, refs.choices("BRANCH"))
        assertEquals(listOf("org/feature/name"), refs.choices("REMOTE_BRANCH", "org"))
        assertEquals(refs.tracking, refs.choices("REMOTE_BRANCH"))
        assertTrue(refs.choices("MESSAGE").isEmpty())
    }

    @Test fun renameRewritesExactArgumentsAndPreservesShellVariablesAndOtherFolders() {
        val global = QuickVariable("MAIL", value = "default")
        val local = global.copy(project = "A", value = "local")
        val shared = QuickCommand(name = "shared", body = "echo @[\$MAIL] @[\$MAIL] \$MAIL @[\$MAIL_BOX]")
        val scoped = shared.copy(id = "a", project = "A")
        val other = shared.copy(id = "b", project = "B")
        val book = QuickLibrary(commands = listOf(shared, scoped, other), variables = listOf(global, local))
        val expected = "echo @[\$ADDRESS] @[\$ADDRESS] \$MAIL @[\$MAIL_BOX]"
        val renamed = book.editVariable(global, global.copy(name = "ADDRESS"))!!
        assertEquals(listOf(expected, scoped.body, expected), renamed.commands.map { it.body })
        assertEquals("local", renamed.variablesFor("A")["MAIL"]?.value)
        assertFalse("MAIL" in renamed.variablesFor("B"))
        val folder = book.editVariable(local, local.copy(name = "ADDRESS", description = "new"))!!
        assertEquals(listOf(shared.body, expected, other.body), folder.commands.map { it.body })
        assertEquals("new", folder.variablesFor("A")["ADDRESS"]?.description)
        assertEquals("default", folder.variablesFor("B")["MAIL"]?.value)
        val occupied = book.put(QuickVariable("ADDRESS"))
        assertNull(occupied.editVariable(global, global.copy(name = "ADDRESS")))
        assertNull(book.editVariable(global, global.copy(name = "no space")))
        assertNull(book.editVariable(local, global))
        assertEquals("updated", book.editVariable(global, global.copy(value = "updated"))!!.variablesFor("")["MAIL"]?.value)
    }

    @Test fun argumentsStayLiteralInTerminalAndInRun() {
        val template = QuickTemplate.parse("printf '%s\\n' @[\$MAIL] @[\$MAIL]")!!
        val data = "O'Neil \" \$(echo BAD) \$HOME \${file} ; echo BAD # @[\$MAIL]"
        val values = mapOf("MAIL" to data)
        val run = template.resolve(values, "/a", null)!!
        assertEquals(listOf("MAIL"), template.names)
        assertFalse(data in run.command)
        for (command in listOf(template.line(values)!!, run.exports + run.executable)) {
            val p = ProcessBuilder("sh", "-c", command).directory(folder.root).start()
            assertEquals("$data\n$data\n", p.inputStream.bufferedReader().readText())
            assertEquals(0, p.waitFor())
        }
    }

    @Test fun shellAndIdePlaceholdersAreDifferent() {
        val t = QuickTemplate.parse("printf '%s\\n' \"\$HOME\" \${file} @[\$MAIL]")!!
        assertNull(t.resolve(mapOf("MAIL" to "a"), "/a", null))
        val cmd = t.resolve(mapOf("MAIL" to "a"), "/a", "/a/x y")!!
        assertTrue(cmd.executable.contains("\"\$HOME\" '/a/x y'"))
        assertTrue(cmd.command.contains("@[\$MAIL]"))
        assertEquals("pwd", QuickTemplate.parse("pwd")!!.line(emptyMap()))
    }

    @Test fun cannotSmuggleKeysOrAccidentallySubmit() {
        val t = QuickTemplate.parse("echo @[\$A]")!!
        for (v in listOf("", "hello\npwd", "\r", "\u001b[201~", "\u007f", "\t", "\u0000", "x".repeat(4097))) {
            assertNull(t.line(mapOf("A" to v)))
            assertNull(t.resolve(mapOf("A" to v), "", null))
        }
        assertNull(t.line(emptyMap()))
        assertNull(t.line(mapOf("A" to "Ü".repeat(2100))))
        val two = QuickTemplate.parse("pwd\necho @[\$A]")!!
        assertNull(two.line(mapOf("A" to "a")))
        assertNotNull(two.resolve(mapOf("A" to "a"), "", null))
        for (bad in listOf("echo '@[\$A]'", "echo @[\$1]", "echo @[\$A", "echo @[\$A]x", "echo \"@[\$A]\"",
            "echo x@[\$A]", "echo `echo @[\$A]`", "cat <<EOF\n @[\$A]\nEOF", "echo \$(echo @[\$A])")) {
            assertNull(bad, QuickTemplate.parse(bad))
        }
    }

    @Test fun scopesAndDefaults() {
        val a = QuickLibrary.scope("local", "/a/")
        val b = QuickLibrary.scope("ubuntu", "/a")
        assertNotEquals(a, b)
        assertEquals(a, QuickLibrary.scope("local", "/a"))
        val cmd = QuickCommand(name = "my command", body = "echo @[\$MAIL]", project = a)
        val v = QuickVariable("MAIL", value = "here", project = a)
        val lib = QuickLibrary().put(cmd).put(v).put(QuickVariable("MAIL", value = "other"))
        assertTrue(cmd in lib.visible(a))
        assertFalse(cmd in lib.visible(b))
        assertEquals("here", lib.variablesFor(a)["MAIL"]!!.value)
        assertEquals("other", lib.variablesFor(b)["MAIL"]!!.value)
        assertEquals(listOf(cmd), lib.references(v, a))
        assertTrue(QuickLibrary.defaults.all { QuickTemplate.parse(it.body) != null })
        val edited = lib.commands.last().copy(name = "changed", pinned = true)
        val restored = lib.copy(commands = listOf(edited)).addMissing()
        assertEquals(edited, restored.visible(a).first())
        assertEquals(QuickLibrary.defaults.size, restored.commands.size)
        assertTrue(restored.commands.count { "git " in it.body } >= 10)
    }

    @Test fun persistentAndStaleOrDamagedWritesFailClosed() = runBlocking {
        val store = QuickCommandStore(folder.root)
        val before = store.load()
        val after = before.put(QuickVariable("MAIL", "Contact", "example@example.invalid"))
        store.save(before, after)
        assertEquals(after, QuickCommandStore(folder.root).load())
        assertTrue(runCatching { store.save(before, before) }.isFailure)
        val file = File(folder.root, "quick-commands-v1.json")
        file.writeText("damaged")
        assertTrue(runCatching { store.load() }.isFailure)
        assertTrue(runCatching { store.save(after, before) }.isFailure)
        assertEquals("damaged", file.readText())
    }
}
