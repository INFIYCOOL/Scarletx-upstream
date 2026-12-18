package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.RunCommand
import ai.antigem.data.local.chroot.ChrootScripts

/** A selection is resolved to literal APT names before confirmation. No commands from a catalog. */
internal data class LinuxPackages(val packages: List<String> = emptyList(), val upgrade: Boolean = false,
                                  val nodeSource: Boolean = false) {
    init {
        require(if (upgrade) packages.isEmpty() && !nodeSource else packages.isNotEmpty() || nodeSource)
        require(valid(packages))
    }

    fun guestArgs(details: Droidspaces.Details, share: ProjectsShare?): Array<String> {
        require(!nodeSource)
        val user = requireNotNull(Droidspaces.setupAccount(details, share))
        val container = details.container
        val operation = if (upgrade) "upgrade" else "install --no-install-recommends " + packages.joinToString(" ")
        // sudo reads exclusively from this private PTY. Keep apt's interactive review and refuse removals.
        val command = "sudo -k && sudo -- /usr/bin/apt-get update && sudo -- /usr/bin/apt-get --no-remove $operation"
        val login = $$"""
            set -eu
            export PATH=/usr/sbin:/usr/bin:/sbin:/bin
            [ -t 0 ] && [ -t 1 ] && [ "$(id -u)" = '$${user.uid}' ] && [ "$(id -un)" = '$${user.name}' ] || exit 45
            [ "$(cat /proc/1/comm)" = systemd ] && cd "$HOME" || exit 45
            export SHELL=/bin/sh
            exec /usr/bin/script -qec '$$command' /dev/null
        """.trimIndent()
        val remote = "/bin/sh -c " + RunCommand.quote(login)
        require(remote.toByteArray().size < 4096)
        val host = Droidspaces.workspaceGuard(container, share) + "${Droidspaces.guard(container)}; " +
            "exec ${Droidspaces.named(container)} --user=${user.name} run -- ${RunCommand.quote(remote)}"
        return arrayOf("sh", "-c", "exec su -c ${RunCommand.quote(host)}")
    }

    companion object {
        // A trailing minus is APT's removal modifier. Reject regexes, wildcards, versions and CLI flags.
        fun valid(names: List<String>): Boolean = names.sumOf { it.length + 1 } <= 1800 &&
            names.all { ChrootScripts.isPackageName(it) && !it.endsWith('-') &&
                Regex("[a-z0-9][a-z0-9+.-]*(?::[a-z0-9][a-z0-9-]*)?").matches(it) }
    }
}
