package ai.antigem.data.x11

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.TimeUnit

/** Exercise the real /bin/sh and tar pipeline in a fake /usr/share, without a display or root. */
class XkbFilesTest {
    @get:Rule val tmp = TemporaryFolder()

    private val share get() = tmp.root.resolve("share").apply { mkdirs() }
    private val old get() = share.resolve("X11/xkb")
    private val modern get() = share.resolve("xkeyboard-config-2")
    private val copy get() = tmp.root.resolve("copy").apply { mkdirs() }

    private fun populate(dir: File, value: String = "keyboard") {
        for (path in listOf("rules/base", "rules/evdev", "keycodes/evdev", "types/complete",
                "compat/complete", "symbols/us", "symbols/de", "symbols/at")) {
            dir.resolve(path).apply { parentFile?.mkdirs(); writeText(value) }
        }
    }

    private fun transfer(withTar: Boolean = true): Int {
        val script = XkbFiles.exportCommand.replace("/usr/share/", "./")
        val process = ProcessBuilder("/bin/sh", "-c", script)
            .directory(share)
            .redirectError(tmp.root.resolve("stderr"))
            .apply { if (!withTar) environment()["PATH"] = tmp.root.resolve("empty").path }
            .start()
        try {
            XkbFiles.extract(process.inputStream, copy)
            assertTrue(process.waitFor(10, TimeUnit.SECONDS))
            return process.exitValue()
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    @Test fun followsUbuntusTopLevelLinkAndCopiesTheEntireTree() {
        populate(modern)
        old.parentFile?.mkdirs()
        Files.createSymbolicLink(old.toPath(), Paths.get("../xkeyboard-config-2"))
        assertEquals(0, transfer())
        assertNull(XkbFiles.missingFile(copy))
        for (file in modern.walk().filter { it.isFile }) {
            assertArrayEquals(file.readBytes(), copy.resolve(file.relativeTo(modern)).readBytes())
        }
        assertFalse(copy.resolve("xkb").exists())
    }

    @Test fun preservesClassicDirectoryAndInternalAliasesWithoutDependingOnUbuntu() {
        populate(old, "classic")
        populate(modern, "other")
        val rules = old.resolve("rules")
        Files.createSymbolicLink(rules.resolve("xorg").toPath(), Paths.get("base"))
        Files.createLink(rules.resolve("alias").toPath(), rules.resolve("evdev").toPath())
        assertEquals(0, transfer())
        share.deleteRecursively()
        assertNull(XkbFiles.missingFile(copy))
        assertEquals("classic", copy.resolve("rules/xorg").readText())
        assertEquals("classic", copy.resolve("rules/alias").readText())
        assertFalse(Files.isSymbolicLink(copy.resolve("rules/xorg").toPath()))
    }

    @Test fun fallsBackWhenTheClassicLocationIsIncomplete() {
        populate(old)
        old.resolve("keycodes/evdev").writeText("")
        populate(modern, "current")
        assertEquals(0, transfer())
        assertEquals("current", copy.resolve("keycodes/evdev").readText())
        assertNull(XkbFiles.missingFile(copy))
    }

    @Test fun reportsAbsentAndIncompletePackageAndRejectsAnEmptyCache() {
        assertEquals(XkbFiles.MISSING, transfer())
        populate(old)
        old.resolve("symbols/us").delete()
        assertEquals(XkbFiles.MISSING, transfer())
        assertTrue(tmp.root.resolve("stderr").readText().contains("symbols/us"))
        copy.resolve("rules").mkdirs()
        copy.resolve("keycodes").mkdirs()
        assertEquals("rules/evdev", XkbFiles.missingFile(copy))
        populate(copy)
        copy.resolve("types/complete").writeText("")
        assertEquals("types/complete", XkbFiles.missingFile(copy))
    }

    @Test fun distinguishesTarFailureFromMissingKeyboardData() {
        populate(modern)
        assertEquals(127, transfer(withTar = false))
        assertNotNull(XkbFiles.missingFile(copy))
    }

    @Test fun refusesLinksOutsideTheCopy() {
        populate(old)
        val outside = tmp.root.resolve("outside").apply { writeText("unchanged") }
        Files.createSymbolicLink(old.resolve("rules/xorg").toPath(), Paths.get("../../outside"))
        assertThrows(IllegalArgumentException::class.java) { transfer() }
        assertFalse(copy.resolve("rules/xorg").exists())
        assertEquals("unchanged", outside.readText())
    }
}
