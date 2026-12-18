package ai.antigem.data.local.chroot

import org.junit.Assert.*
import org.junit.Test

class ChrootShareTest {
    private val share = ChrootBind("/storage/emulated/0/Photos [2024]", "/home/me/photos", true)
    private val root = "/data/local/ubuntu"

    @Test fun invalidModeCannotTurnIntoAWritableShare() {
        val config = ChrootConfig.parse(mapOf("BINDS" to
            "/a|/home/me/x;/b|/home/me/y|unknown;${share.source}|${share.target}|ro;/z|/other|rw|ro"))
        assertEquals(listOf(share), config.binds)
    }

    @Test fun onlyExactMountInThisRootCountsAndShowsItsActualMode() {
        fun mount(path: String, options: String = "rw") = ChrootMount(path, "fuse", "/dev/fuse", options)
        val state = ChrootStatus(true, ChrootNsMode.PRIVATE, 10, null, null, 0,
            listOf(mount(root), mount("$root/home/me"), mount("$root${share.target}2"),
                mount("/data/other${share.target}")), emptyList(), ChrootConfig(), emptyMap(), path = root)
        assertNull(state.mountFor(share))
        val writable = state.copy(mounts = listOf(mount(root + share.target, "rw,nodev")))
        assertEquals(false, writable.mountFor(share)?.readOnly)
        val readOnly = state.copy(mounts = listOf(mount(root + share.target, "ro,noexec")))
        assertEquals(true, readOnly.mountFor(share.copy(target = share.target + "/"))?.readOnly)
    }
}
