package ai.antigem.data.local.droidspaces

import org.junit.Assert.*
import org.junit.Test

class GuestPackagesTest {
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
    private val guest = Droidspaces.Container("lab", 211, profile = GuestSystem.TRIXIE)
    private val user = GuestSystem.TRIXIE.account
    private val details = Droidspaces.Details(guest, "nat", "systemd", true, false, listOf(user))

    @Test fun packageNamesCannotChangeTheOperation() {
        for (invalid in listOf("", "apt-", "--help", "../a.deb", "curl;id", "a b", "a*","a=b", "curl\nid", "a:"))
            assertTrue(invalid, runCatching { LinuxPackages(listOf(invalid)) }.isFailure)
        assertTrue(runCatching { LinuxPackages(List(1000) { "aa" }) }.isFailure)
        assertTrue(runCatching { LinuxPackages(listOf("curl"), upgrade = true) }.isFailure)
        assertTrue(runCatching { LinuxPackages(nodeSource = true).guestArgs(details, share) }.isFailure)
    }

    @Test fun privateTaskIsBoundToLoginAndOnlyAptGetsSudo() {
        val request = LinuxPackages(listOf("g++", "curl:arm64", "docker.io"))
        val cmd = request.guestArgs(details, share).last()
        for (word in listOf("/Containers/lab/", "211", "--user=debian run", "/usr/bin/script -qec",
            "sudo -k && sudo -- /usr/bin/apt-get update", "--no-remove install --no-install-recommends g++ curl:arm64 docker.io"))
            assertTrue(word, cmd.contains(word))
        for (bad in listOf("NOPASSWD", "sudo -S", "sudo sh", " -y ", " start ", "chrootctl"))
            assertFalse(bad, cmd.contains(bad))
        assertTrue(runCatching { request.guestArgs(details.copy(users = listOf(user.copy(uid = 1001))), share) }.isFailure)
        assertTrue(runCatching { request.guestArgs(details.copy(container = guest.copy(pid = null)), share) }.isFailure)
        assertTrue(runCatching { request.guestArgs(details, null) }.isFailure)
        val privileged = details.copy(unprivileged = false, users = listOf(user.copy(uid = share.owner)))
        assertTrue(LinuxPackages(upgrade = true).guestArgs(privileged, share).last().contains("--no-remove upgrade"))
    }
}
