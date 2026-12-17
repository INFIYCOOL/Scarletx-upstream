package ai.antigem.data.local.droidspaces

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RootfsCatalogTest {
    private val source = RootfsSource.official
    private val url = "https://example.org/ubuntu.tar.xz"
    private val ubuntu = """{"name":"Ubuntu 24.04.04 LTS - Minimal","architecture":"aarch64","download_url":"$url","size_bytes":100,"sha256":"${UbuntuGuest.SHA256}"}"""
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)

    @Test fun catalogsMatchBothFormatsAndIsolateBadRows() {
        val lxc = ubuntu.replace("Ubuntu 24.04.04 LTS - Minimal", "Debian GNU/Linux trixie")
            .replace("ubuntu.tar.xz", "trixie/rootfs.tar.xz")
        val badArch = ubuntu.replace("aarch64", "x86_64").replace("ubuntu.tar", "intel.tar")
        val results = RootfsCatalog.parse(source, "[null,{},$badArch,$lxc,$ubuntu,$ubuntu]")
        assertEquals(listOf(GuestSystem.NOBLE, GuestSystem.TRIXIE), results.map { it.system })
        assertTrue(results.all { it.supported })
        for ((value, system) in listOf("Ubuntu jammy" to GuestSystem.JAMMY, "Ubuntu resolute" to GuestSystem.RESOLUTE,
            "Debian GNU/Linux bookworm" to GuestSystem.BOOKWORM, "Ubuntu stonking" to null, "OpenWrt" to null,
            "Ubuntu 24x04" to null, "Ubuntu 24.04 or Ubuntu 22.04" to null))
            assertEquals(system, GuestSystem.identify("", value))
    }

    @Test fun unsupportedImagesAreNeverPassedToTheInstaller() {
        val ok = RootfsImage.fallback
        for (invalid in listOf(ok.copy(bytes = 0), ok.copy(bytes = RootfsImage.MAX_BYTES + 1),
            ok.copy(sha256 = "abc"), ok.copy(system = null), ok.copy(url = "http://example.org/image.tar.xz"),
            ok.copy(url = "https://example.org/rootfs.zip"))) {
            assertFalse(invalid.supported)
            assertTrue(runCatching { UbuntuGuest.Install(File("test"), share, 64, image = invalid) }.isFailure)
        }
    }

    @Test fun sourcesRequireHttpsAndTheCatalogDoesNotSupplyShellArguments() {
        for (invalid in listOf("file:///tmp/rootfs.json", "http://example.org", "https://a:b@example.org/file",
            "https://example.org/a\nb", "https://example.org/#foo"))
            assertTrue(runCatching { RootfsSource("repo", invalid) }.isFailure)
        assertTrue(RootfsSources.decode("{invalid").isEmpty())
        assertEquals(1, RootfsSources.decode("""[{"name":"repo","url":"$url"},{}]""").size)
        val image = RootfsImage.fallback.copy(name = "unsafe ' text", url = "https://example.org/custom.tar.gz",
            system = GuestSystem.TRIXIE)
        val command = UbuntuGuest.Install(File("test"), share, 64, name = "lab", image = image).command("true")
        assertFalse(command.contains("unsafe"))
        assertFalse(command.contains("example.org"))
        assertTrue(command.contains("'/data/local/antigem/ubuntu-26.04/home/ubuntu/projects:/home/debian/projects:rw:owner=1000'"))
        assertTrue(command.endsWith("'lab' 'debian-13' '70914816' 'gz' >/dev/null"))
    }

    @Test fun generateDistinctNamesAndRejectPaths() {
        assertEquals("ubuntu-2404-3", GuestSystem.NOBLE.suggestedName(setOf("ubuntu-2404","ubuntu-2404-2")))
        for (name in listOf("", "..", "x/", "a b", "A", "a-", "a\nb", "-b", "0a", "a".repeat(33)))
            assertFalse(name, GuestSystem.validName(name))
    }

    @Test fun keepMetadataOnLiveRowsAndNeverGuessAmongTwoRunningGuests() = runBlocking {
        val rows = """{"total":2,"running":[{"name":"lab","pid":77},{"name":"ubuntu-2404","pid":79}]}""" +
            "\nname=lab\nprofile=lab:debian-13\nname=ubuntu-2404\n"
        val client = Droidspaces { command, _ -> assertTrue("--json show" in command); rows }
        assertNull(client.runningUbuntu())
        val guest = client.containers().first { it.name == "lab" }
        assertEquals(77, guest.pid)
        assertEquals(GuestSystem.TRIXIE, guest.managed)
        val details = Droidspaces.Details(guest, "nat", "systemd", true, false, listOf(GuestSystem.TRIXIE.account))
        val cmd = Droidspaces.setupSudoArgs(details, share).last()
        assertTrue(cmd.contains("/Containers/lab/"))
        assertTrue(cmd.contains("/usr/bin/passwd debian"))
        assertFalse(cmd.contains("ubuntu-2404"))
        assertTrue(runCatching { Droidspaces.parseInventory(rows.replace("debian-13", "unknown")) }.isFailure)
    }
}
