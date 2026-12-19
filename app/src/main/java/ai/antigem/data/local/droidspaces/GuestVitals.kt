package ai.antigem.data.local.droidspaces

import ai.antigem.data.ide.RunCommand
import kotlinx.serialization.json.*

/** A manually refreshed snapshot. Never read a root account's access bits or process arguments. */
internal data class GuestVitals(
    val uptime: String, val ip: String, val ramKb: Long?, val limitKb: Long?, val cpuPermill: Int?,
    val diskKb: Long?, val freeKb: Long?, val initState: String?, val access: Map<String, String>,
    val processes: List<String>
) {
    companion object {
        internal fun command(details: Droidspaces.Details, share: ProjectsShare?, options: GuestOptions): String {
            val guest = details.container
            val user = Droidspaces.setupAccount(details, share) ?: throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
            val named = Droidspaces.named(guest)
            val paths = listOf("/home/${user.name}/projects") + options.settings.shares.map {
                require(it in GuestSettings.folders)
                GuestSettings.mount(it)
            }
            val script = $$"""
                export LC_ALL=C PATH=/usr/sbin:/usr/bin:/sbin:/bin
                [ "$(id -u)" = '$${user.uid}' ] && [ "$(cat /proc/1/comm)" = systemd ] || exit 45
                df -kP / | awk 'NR==2 {print "disk",$2,$4}'
                printf 'init %s\n' "$(systemctl is-system-running 2>/dev/null)"
                for p in $${paths.joinToString(" ")}; do
                    mode=absent
                    if grep -Fq " $p " /proc/self/mountinfo; then
                        mode=denied
                        if [ -x "$p" ] && ls -A -- "$p" >/dev/null 2>&1; then
                            if [ -w "$p" ]; then mode=rw; else mode=ro; fi
                        fi
                    fi
                    echo "access $p $mode"
                done
                ps -e -o pid=,comm= 2>/dev/null | head -n 100 | sed 's/^/pid /'
            """.trimIndent()
            return Droidspaces.workspaceGuard(guest, share) + Droidspaces.guard(guest) +
                "; $named --json info && exec $named --user=${user.name} run -- /bin/sh -c ${RunCommand.quote(script)}"
        }

        internal fun parse(guest: Droidspaces.Container, output: String): GuestVitals {
            val rows = output.trimEnd().lines()
            val info = Json.parseToJsonElement(rows.first()).jsonObject
            if (guest.pid == null || info["pid"]?.jsonPrimitive?.intOrNull != guest.pid ||
                info["name"]?.jsonPrimitive?.content != guest.name) throw Droidspaces.Failure(Droidspaces.Problem.CHANGED)
            val disk = rows.firstOrNull { it.startsWith("disk ") }?.split(' ')
            val init = rows.firstOrNull { it.startsWith("init ") }?.substringAfter(' ')
                ?.takeIf { it.matches(Regex("[a-z-]{1,24}")) }
            val permissions = rows.filter { it.startsWith("access ") }.mapNotNull { line ->
                val parts = line.split(' ')
                if (parts.size == 3 && parts[2] in listOf("ro", "rw", "denied", "absent")) parts[1] to parts[2] else null
            }.toMap()
            val proc = rows.filter { it.startsWith("pid ") }.take(100)
                .map { it.drop(4).trim().take(32) }.filter { it.matches(Regex("[0-9]+ +[ -~]+")) }
            return GuestVitals(
                info["uptime"]?.jsonPrimitive?.content.orEmpty().take(32),
                info["ip"]?.jsonPrimitive?.content.orEmpty().take(48),
                info["ram_used_kb"]?.jsonPrimitive?.longOrNull,
                info["ram_limit_kb"]?.jsonPrimitive?.longOrNull,
                info["cpu_permill"]?.jsonPrimitive?.intOrNull,
                disk?.getOrNull(1)?.toLongOrNull(), disk?.getOrNull(2)?.toLongOrNull(), init, permissions, proc
            )
        }
    }
}
