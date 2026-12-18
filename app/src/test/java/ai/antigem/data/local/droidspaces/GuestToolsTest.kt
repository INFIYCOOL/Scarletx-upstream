package ai.antigem.data.local.droidspaces

import ai.antigem.data.androiddev.*
import ai.antigem.data.androiddev.AndroidDevManager.Component
import ai.antigem.data.local.LinuxRuntime
import java.util.zip.GZIPInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GuestToolsTest {
    @get:Rule val folder = TemporaryFolder()
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
    private val container = Droidspaces.Container("lab", 211, profile = GuestSystem.NOBLE)
    private val user = GuestSystem.NOBLE.account
    private val guest = LinuxRuntime.Guest(container, user)
    private val tools = GuestTools(guest, share)
    private val details = Droidspaces.Details(container, "nat", "systemd", true, false, listOf(user))
    private fun env(free: Long = 5_000_000L, extra: List<String> = emptyList()) =
        checkNotNull(ToolEnvironment.parse((listOf("META\tarch\taarch64", "META\tuser\tubuntu",
            "META\tos\tUbuntu 24.04.5 LTS", "META\tsdk\t/opt/antigem/android-sdk", "META\tfreeKiB\t$free",
            "APT\t17", "APT\t21") + extra + "END").map { "AGV\t$it" }))
    private val android = listOf(ToolGroup.BOOTSTRAP, "platforms;android-36", "platforms;android-35",
        "build-tools;36.0.0", "ndk;28.2.13676358", "cmake;3.22.1", "platform-tools")
    private val catalog = AndroidCatalog(android.associateWith { ToolPackage(it, license = "terms", bytes = 1024) },
        mapOf("terms" to "Fixture"))
    private val inventory = ToolInventory(tools.target, env(), catalog, null)
    private fun order(ids: List<String>) = GuestToolOrder(tools, inventory, requireNotNull(inventory.plan(ids.toSet(), false, false)))

    @Test fun requiresTheSelectedManagedAccountPidShareAndProfile() {
        assertTrue(tools.matches(details, share))
        assertFalse(tools.matches(details.copy(container = container.copy(pid = 990)), share))
        assertFalse(tools.matches(details.copy(users = listOf(user.copy(uid = 1001))), share))
        assertFalse(tools.matches(details, share.copy(root = "/data/local/other")))
        assertFalse(tools.matches(details, null))
        assertFalse(tools.matches(details.copy(init = "init"), share))
        assertFalse(tools.matches(details.copy(unprivileged = false), share))
        val hostUid = user.copy(uid = share.owner)
        assertTrue(GuestTools(guest.copy(user = hostUid), share)
            .matches(details.copy(unprivileged = false, users = listOf(hostUid)), share))
        assertTrue(runCatching { GuestTools(guest.copy(container = container.copy(profile = GuestSystem.TRIXIE)), share) }.isFailure)
        assertTrue(runCatching { GuestTools(guest.copy(container = container.copy(pid = null)), share) }.isFailure)
    }

    @Test fun onlyReviewedVersionsAndLicensesReachSetup() {
        val request = order(android + "jdk;17")
        assertEquals(listOf(Component.BASE, Component.SDK, Component.LAUNCHER, Component.ADB), request.steps)
        assertTrue(runCatching { request.script(env(), false) }.isFailure)
        val script = request.script(env(), true)
        for (arg in android + listOf("jdk;17", "--confirm", "--accept-licenses")) assertTrue(arg, "'$arg'" in script)
        assertFalse("jdk;21" in script || "chrootctl" in script || "projects" in script)
        assertTrue(runCatching { GuestToolOrder(tools, inventory, extra = Component.CONTAINER) }.isFailure)
        val jdk = order(listOf("jdk;21"))
        assertEquals(listOf(Component.JAVA), jdk.steps)
        assertFalse("--accept-licenses" in jdk.script(env(), false))
    }

    @Test fun rejectStalePackagesWrongAccountPolicyAndInsufficientGuestSpace() {
        val request = order(listOf("jdk;17"))
        assertEquals(PlanIssue.SPACE, request.issue(env(500L)))
        for (line in listOf("META\tpolicy\tlegacy", "META\tarch\tx86_64", "META\tos\tUbuntu 26.04",
                "META\tuser\troot", "META\tsdk\t/root/android-sdk", "PKG\tjdk;17\t17\t/jdk\t/bin/javac\tpresent")) {
            assertEquals(line, PlanIssue.TARGET, request.issue(env(extra = listOf(line))))
        }
        assertFalse(request.verified(env()))
        assertTrue(request.verified(env(extra = listOf("PKG\tjdk;17\t17\t/jdk\t/bin/javac\tpresent"))))
        assertEquals(PlanIssue.BOOTSTRAP, order(listOf(android[1])).issue(env()))
        assertEquals(PlanIssue.JAVA, order(listOf(ToolGroup.BOOTSTRAP)).issue(env()))
        assertEquals(PlanIssue.TARGET, GuestToolOrder(tools, inventory, extra = Component.FLUTTER).issue(env()))
    }

    @Test fun verifiedArchiveAndInteractiveStagingExcludeShellHistoryAndPasswords() {
        val file = folder.newFile("bundle 1.tgz")
        val scripts = listOf("android-setup.sh", "android-toolchain.sh", "adev", "adev-chroot", "adev-new")
        val manifest = """{"packageApi":2,"files":[${scripts.joinToString { "\"$it\"" }}]}"""
        val commands = GuestToolOrder(tools, inventory, extra = Component.BASE).script(env(), false)
        val hash = GuestToolBundle.pack(file, commands) { if (it == "files.json") manifest.toByteArray() else it.toByteArray() }
        val names = mutableListOf<String>()
        TarArchiveInputStream(GZIPInputStream(file.inputStream())).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                names += entry.name
                if (entry.name == "install") assertEquals(commands, tar.readBytes().decodeToString())
            }
        }
        assertEquals(listOf("files.json") + scripts + "install", names)
        val args = GuestToolBundle.args(tools, file, hash).last()
        for (word in listOf("211", "/Containers/lab/", "--user=ubuntu --stdin", "--user=ubuntu run", "sudo -k --",
            "flock -n", "/usr/bin/script -qec", "sha256sum -c", hash)) assertTrue(word, word in args)
        for (bad in listOf("NOPASSWD", "sudo -S", "chrootctl", " start ", "sdkmanager", "password")) assertFalse(bad in args)
        assertTrue(runCatching { GuestToolBundle.pack(file, commands) { "{}".toByteArray() } }.isFailure)
    }
}
