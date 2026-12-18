package ai.antigem.data.local.droidspaces

import org.junit.Assert.*
import org.junit.Test

class EngineTest {
    private val share = ProjectsShare("/data/local/antigem/ubuntu-26.04", "ubuntu", 10459)
    private val full = """{"version":"7.6.0","requirements_met":1,"root":1,"kernel_version":1,"pid_ns":1,"mnt_ns":1,"uts_ns":1,"ipc_ns":1,"pivot_root":1,"procfs":1,"sysfs":1,"seccomp":1,"user_ns":1,"cgroup2":1,"cgroup_ns":1,"net_ns":1,"veth":1,"bridge":0,"pty":1,"devpts":1,"ext4":1,"loop":1,"idmapped_binds":1}"""
    private val header = "v7.6.0\ndirect\nabsent\nprojects\n"

    @Test fun noExternalAppStorageOrPartialAndroidSubfolder() {
        assertEquals("/data/local/antigem/droidspaces/bin/droidspaces", Droidspaces.BINARY)
        val user = Droidspaces.Account("dev", 1000, "/bin/bash")
        assertEquals("--bind=/data/local/antigem/ubuntu-26.04/home/ubuntu/projects:/home/dev/projects:rw:owner=1000",
            share.bind(user))
        for (root in listOf("/", "/data/local/../etc", "/data/local/./x", "/data//local/a", "/sdcard/x",
            "/data/local/bad:rw", "/data/local/x y", Droidspaces.BASE, Droidspaces.BASE + "/bin")) {
            assertTrue(root, runCatching { share.copy(root = root) }.isFailure)
        }
        for (userName in listOf("root", "../etc", "a;id", "z:ro", "x/y")) {
            assertTrue(runCatching { share.copy(user = userName) }.isFailure)
        }
        assertTrue(runCatching { share.copy(owner = -1) }.isFailure)
    }

    @Test fun statusDoesNotInventBootOrMountState() {
        val status = EngineStatus.parse(header, share, false)
        assertFalse(status.daemon)
        assertEquals(EngineStatus.Module.ABSENT, status.module)
        assertEquals(share, status.projects)
        assertNull(status.checks)
        val other = EngineStatus.parse("v7.6.0\ndaemon\ndisabled\nunavailable", share, false)
        assertTrue(other.daemon)
        assertNull(other.projects)
        assertEquals(EngineStatus.Module.DISABLED, other.module)
        for (bad in listOf("root", header + full, header.replace("direct", "maybe"),
            header.replace("projects", "ok"), header.replace("v7.6.0", "v7.4.0"))) {
            assertTrue(runCatching { EngineStatus.parse(bad, share, false) }.isFailure)
        }
        assertTrue(runCatching { EngineStatus.parse(header, share, true) }.isFailure)
    }

    @Test fun failedOrMissingKernelChecksAreNeverSuccess() {
        for (key in listOf("requirements_met", "root", "pid_ns", "mnt_ns", "uts_ns", "ipc_ns",
            "kernel_version", "pivot_root", "procfs", "sysfs", "seccomp")) {
            val check = EngineChecks.parse(full.replace("\"$key\":1", "\"$key\":0"))
            assertFalse(key, check.supported)
            assertTrue(key in check.missing)
        }
        assertFalse(EngineChecks.parse("""{"version":"7.6.0","requirements_met":1}""").supported)
        assertTrue(runCatching { EngineChecks.parse(full.replace("7.6.0", "7.5.0")) }.isFailure)
    }

    @Test fun natAllowsBridgelessButIsolationAndOwnerMappingAreSeparate() {
        val ok = EngineStatus.parse(header + full, share, true).checks!!
        assertTrue(ok.supported && ok.nat && ok.isolated && ok.systemd && ok.terminal && ok.image && ok.mapping)
        assertFalse(EngineChecks(ok.passed - "veth").nat)
        assertFalse(EngineChecks(ok.passed - "net_ns").nat)
        assertFalse(EngineChecks(ok.passed - "user_ns").isolated)
        assertFalse(EngineChecks(ok.passed - "cgroup_ns").systemd)
        assertFalse(EngineChecks(ok.passed - "devpts").terminal)
        assertFalse(EngineChecks(ok.passed - "loop").image)
        val plain = EngineChecks(ok.passed - "idmapped_binds")
        assertTrue(plain.supported)
        assertFalse(plain.mapping)
    }

    @Test fun pinnedManifestRequiresExactlyTheExpectedFiles() {
        val names = listOf("droidspaces", "busybox", "service.sh", "module.prop", "rootfs_jail.sh",
            "post_extract_fixes.sh", "validate_rootfs.sh", "sparsemgr.sh")
        val list = names.joinToString("\n") { "${"9".repeat(64)}  $it" } + "\n"
        assertTrue(Engine.verifyManifest(list.toByteArray()).matches(Regex("[a-f0-9]{64}")))
        for (bad in listOf(list.substringAfter('\n'), list.replace("busybox", "../busybox"),
            list.replace("module.prop", "service.sh"), list + list, list.drop(1))) {
            assertTrue(runCatching { Engine.verifyManifest(bad.toByteArray()) }.isFailure)
        }
    }
}
