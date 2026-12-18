package ai.antigem.data.ide

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RunProfilesTest {
    private val current = "/home/me/project/.antigem/run.json"
    private val legacy = "/home/me/project/.ide/launch.json"
    private val profile = RunConfiguration("Run", command = "echo test")
    private val contents = """{"custom":1,"configurations":[{"name":"Run","command":"echo test","other":true}]}"""
    private val files = mutableMapOf<String, ProfileRead>()
    private var target = "ubuntu"
    private var writable = true
    private var writes = 0
    private val store = RunProfileStore({ target }, { files[it] ?: ProfileRead.Missing }) { path, text, previous ->
        writes++
        assertEquals((files[path] as? ProfileRead.Text)?.content, previous)
        if (writable) files[path] = ProfileRead.Text(text)
        writable
    }

    @Test fun missingCanBeCreatedAndReopenedFromBothViews() = runBlocking {
        val empty = store.load(current, legacy)
        assertTrue(empty.commands.isEmpty())
        assertNull(empty.error)
        assertTrue(store.save(empty, listOf(profile)))
        val loaded = store.load(current, legacy)
        assertEquals(listOf(profile), loaded.commands)
        assertEquals(current to loaded.text, store.open(loaded, profile))
        assertEquals(1, writes)
    }

    @Test fun migrateLegacyOnlyWhenPrimaryIsDefinitelyMissing() = runBlocking {
        files[legacy] = ProfileRead.Text(contents)
        val snapshot = store.load(current, legacy)
        assertEquals(legacy, snapshot.source)
        assertEquals(current to contents, store.open(snapshot, profile))
        assertEquals(files[current], files[legacy])
        files[current] = ProfileRead.Unavailable
        val offline = store.load(current, legacy)
        assertEquals(ProfileError.UNAVAILABLE, offline.error)
        assertFalse(store.save(offline, emptyList()))
        assertNull(store.open(offline, profile))
        assertEquals(1, writes)
    }

    @Test fun malformedCannotBeReplacedButCanBeRepaired() = runBlocking {
        for (text in listOf("broken", "{}", """{"configurations":{}}""")) {
            files[current] = ProfileRead.Text(text)
            val snapshot = store.load(current, legacy)
            assertEquals(ProfileError.INVALID, snapshot.error)
            assertFalse(store.save(snapshot, listOf(profile)))
            assertEquals(current to text, store.open(snapshot, profile))
        }
        assertEquals(0, writes)
    }

    @Test fun staleEditsFailedWritesAndDifferentTargetsNeverClobberTheFile() = runBlocking {
        val absent = store.load(current, legacy)
        files[current] = ProfileRead.Text(contents)
        assertFalse(store.save(absent, emptyList()))
        val snapshot = store.load(current, legacy)
        target = "remote"
        assertFalse(store.save(snapshot, emptyList()))
        target = "ubuntu"
        files[current] = ProfileRead.Unavailable
        assertFalse(store.save(snapshot, emptyList()))
        files[current] = ProfileRead.Text(contents + "\n")
        assertFalse(store.save(snapshot, emptyList()))
        assertEquals(0, writes)
        files[current] = ProfileRead.Text(contents)
        writable = false
        assertFalse(store.save(snapshot, emptyList()))
        assertEquals(ProfileRead.Text(contents), files[current])
    }

    @Test fun editingPreservesExtraFieldsAndEnvironment() = runBlocking {
        files[current] = ProfileRead.Text(contents)
        val edited = profile.copy(args = listOf("a b"), env = mapOf("PORT" to "4000"))
        assertTrue(store.save(store.load(current, legacy), listOf(edited)))
        val result = store.load(current, legacy)
        assertEquals(edited, result.commands.single())
        val savedText = requireNotNull(result.text)
        assertTrue(savedText.contains("\"custom\""))
        assertTrue(savedText.contains("\"other\""))
    }

    @Test fun commandAndArgumentsStayLiteralEvenWithSpacesAndQuotes() {
        val path = "/home/one's app/price $(echo boom) \"two\".py"
        val cfg = RunConfiguration("Run", command = "printf '%s\\n' \"\${file}\" '\${file}' \${file} \"\$EXTRA\"",
            cwd = "./android", args = listOf("a b", "one's", "\${fileBasename}"),
            env = mapOf("EXTRA" to "secret-\${workspaceFolder}"))
        val run = RunCommand.resolve(cfg, "/home/one's app", path)!!
        assertEquals("/home/one's app/android", run.folder)
        assertFalse(run.command.contains("secret"))
        val shell = ProcessBuilder("sh", "-c", run.exports + run.command).start()
        val out = shell.inputStream.bufferedReader().readLines()
        assertEquals(0, shell.waitFor())
        assertEquals(listOf(path, path, path, "secret-/home/one's app", "a b", "one's", path.substringAfterLast('/')), out)
        assertNull(RunCommand.resolve(cfg, "/home/one's app"))
    }

    @Test fun cwdDefaultsToProjectAndFilePlaceholdersRequireAnEditor() {
        val root = "/home/ubuntu/projects/test"
        assertEquals(root, RunCommand.resolve(profile, root, "$root/src/test.py")!!.folder)
        assertEquals("$root/src", RunCommand.resolve(profile.copy(cwd = "\${fileDirname}"), root, "$root/src/test.py")!!.folder)
        assertEquals("/abs", RunCommand.resolve(profile.copy(cwd = "/abs"), root)!!.folder)
        assertEquals("~/scripts", RunCommand.resolve(profile.copy(cwd = "~/scripts"), root)!!.folder)
        assertTrue(RunCommand.needsFile(profile.copy(env = mapOf("F" to "\${file}"))))
        assertNull(RunCommand.resolve(profile.copy(env = mapOf("NOT VALID" to "x")), root))
        assertNull(RunCommand.resolve(profile.copy(command = ""), root))
    }
}
