package ai.antigem.data.ide

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class QuickArchiveTest {
    @get:Rule val folder = TemporaryFolder()
    private val category = QuickCategory(name = "Mein \"Bauen\" & <Git> 🛠", icon = QuickIcon.Build)
    private val project = QuickLibrary.scope("ubuntu:device", "/project")
    private val cmd = QuickCommand(name = "Werkzeug", body = "echo '<a>&'\nprintf '%s' @[\$MAIL]",
        project = project, pinned = true, category = category.id, description = "Ä<ö> & \"text\"", icon = QuickIcon.Key)
    private val book = QuickLibrary(largeTargets = true).put(category).put(cmd)
        .put(QuickVariable("MAIL", "Kontakt", "private@example.org", project)).used(cmd)

    @Test fun oldDataKeepsEditsAndDeletions() = runBlocking {
        val old = """{"version":1,"commands":[{"id":"status","name":"Edited","body":"git status","project":"","pinned":true},{"id":"mine","name":"Custom","body":"pwd"}],"variables":[]}"""
        val file = File(folder.root, "quick-commands-v1.json")
        file.writeText(old)
        val store = QuickCommandStore(folder.root)
        val migrated = store.load()
        assertEquals(old, file.readText())
        assertEquals("git", migrated.commands[0].category)
        assertTrue(migrated.commands[0].pinned)
        assertEquals("Edited", migrated.commands[0].name)
        assertEquals("personal", migrated.commands[1].category)
        assertFalse(migrated.commands.any { it.id == "pull" })
        val next = migrated.put(category)
        store.save(migrated, next)
        assertEquals(next, store.load())
    }

    @Test fun roundTripsBothFormatsIncludingSettingsAndOptionalValues() {
        for (format in QuickFormat.entries) {
            val full = QuickArchive.export(book, format, includeValues = true)
            assertEquals(book, QuickArchive.read(full.inputStream()))
            val safe = QuickArchive.export(book, format, includeValues = false)
            assertFalse(safe.decodeToString().contains("private@example.org"))
            assertEquals(book.copy(variables = book.variables.map { it.copy(value = "") }), QuickArchive.read(safe.inputStream()))
        }
    }

    @Test fun recentCommandsAreScopedDeduplicatedAndBounded() {
        assertTrue(book.recentFor("").isEmpty())
        assertEquals(listOf(cmd), book.used(cmd).recentFor(project))
        val many = book.commands.fold(book) { b, c -> b.used(c) }
        assertEquals(15, many.recent.size)
        assertEquals(book.commands.last().id, many.recent.first())
        assertTrue(book.remove(cmd).recent.isEmpty())
        assertEquals("personal", book.remove(category).commands.first().category)
        assertTrue(runCatching { book.remove(QuickCategory.defaults.first()) }.isFailure)
    }

    @Test fun rejectDamagedOrUntrustedFilesBeforeReplacement() {
        val json = QuickArchive.export(book, QuickFormat.JSON, true).decodeToString()
        val xml = QuickArchive.export(book, QuickFormat.XML, true).decodeToString()
        val cases = listOf("{}", "{", "<html/>", "<antigem-quick-menu/>", json.replace("\"version\":1", "\"version\":2"),
            json.replace("\"category\":\"git\"", "\"category\":\"absent\""),
            json.replace("\"id\":\"diff\"", "\"id\":\"log\""),
            xml.replace("version=\"1\"", "version=\"2\""),
            xml.replace("<command ", "<unexpected "), xml.replace("pwd</command>", "&#10;</command>"),
            "<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///missing'>]>" + xml.substringAfter("?>"), xml.dropLast(10))
        for (s in cases) assertTrue(s.take(50), runCatching { QuickArchive.read(s.byteInputStream()) }.isFailure)
        assertTrue(runCatching { QuickArchive.read(byteArrayOf(-1).inputStream()) }.isFailure)
        assertTrue(runCatching { QuickArchive.localBytes(book.copy(recent = listOf("missing"))) }.isFailure)
    }

    @Test fun historyDoesNotOverwriteConcurrentEditsOrBlockAnEditor() = runBlocking {
        val store = QuickCommandStore(folder.root)
        val first = store.load()
        val item = first.commands.first()
        store.recordUse(item)
        store.save(first, first.put(category))
        assertEquals(listOf(item.id), store.load().recent)
        val edited = store.load().put(item.copy(name = "edited"))
        store.save(store.load(), edited)
        store.recordUse(item)
        assertEquals(edited, store.load())
        store.save(edited, book, replace = true)
        assertEquals(book, store.load())
    }
}
