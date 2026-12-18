package ai.antigem.data.daemon

import org.junit.Assert.*
import org.junit.Test

class GitOverviewTest {
    private val legacy = """{
        "branch":"work","remote":"origin","destinations":["ssh://example.org/org/repo"],
        "ssh":true,"agentSocket":false,"sshConfig":true,"customSSH":false,"review":"push-token"
    }"""
    private val info = gitWire.decodeFromString<GitPushInfo>(legacy)
    private val link = "antigem-0123456789abcdef0123"
    private val report = gitWire.decodeFromString<GitOverview>("""{
        "push":$legacy,"baseBranch":"main","local":{"state":"local","active":"abc"},
        "fork":{"state":"cached","url":"ssh://example.org/org/repo","active":"abc"},
        "mirror":{"state":"unset"},"original":{"state":"unchecked","url":"https://example.org/up/repo"},
        "compare":{"active":{"state":"equal"},"original":{"state":"known","behind":2,"subjects":["two","one"]}},
        "review":"overview-token","futureField":true
    }""")

    @Test fun previousBridgeCanStillReviewPushes() {
        assertEquals("push-token", info.review)
        assertNull(info.targetBranch)
        assertFalse(info.customSsh)
        assertNull(info.agentCommand())
    }

    @Test fun newFieldsUseTheBridgeWireNames() {
        val push = gitWire.decodeFromString<GitPushInfo>(legacy.dropLast(1) + """,
            "targetBranch":"trunk","agentLink":"$link","linkPresent":true,"linkActive":true}""")
        assertEquals("trunk", push.targetBranch)
        assertTrue(push.linkActive)
        assertEquals("overview-token", report.review)
        assertEquals(listOf("two", "one"), report.compare.getValue("original").subjects)
    }

    @Test fun savedTipsAreNotLiveAndMissingTipsNeverCountAsEqual() {
        assertFalse(report.synced)
        val live = report.fork.copy(state = "live")
        assertTrue(report.copy(fork = live).synced)
        assertFalse(report.copy(fork = live.copy(active = "def")).synced)
        assertFalse(report.copy(fork = live.copy(active = ""), local = GitSite("local")).synced)
    }

    @Test fun successfulKeyRecognitionDoesNotImplyServerAccess() {
        val rejected = report.fork.copy(state = "ssh", recognized = true, key = "~/.ssh/git")
        val failed = report.copy(fork = rejected)
        assertTrue(failed.needsAgentHelp)
        assertFalse(failed.synced)
        assertTrue(failed.canCheck)
        assertFalse(report.copy(fork = rejected.copy(state = "live", viaAgent = true)).needsAgentHelp)
    }

    @Test fun onlyConfirmedSupportedSitesCanBeChecked() {
        assertTrue(report.canCheck)
        assertFalse(report.copy(review = "").canCheck)
        val custom = report.copy(push = info.copy(customSsh = true))
        assertTrue(custom.canRead(report.original))
        assertFalse(custom.canRead(report.fork))
        assertFalse(custom.copy(original = GitSite("unset")).canCheck)
        assertFalse(report.canRead(GitSite("multiple", report.fork.url)))
        assertFalse(report.canRead(GitSite("unchecked", "http://example.org/repo")))
        assertFalse(report.canRead(GitSite("unsupported", "/tmp/repo")))
    }

    @Test fun onlyKnownHistoryCanProveInclusion() {
        assertTrue(GitDistance("equal").includesSource)
        assertTrue(GitDistance("known", ahead = 3).includesSource)
        assertFalse(GitDistance("known", ahead = 3, behind = 1).includesSource)
        assertFalse(GitDistance("different").includesSource)
        assertFalse(GitDistance("unknown").includesSource)
    }

    @Test fun agentCommandsOnlyUseTheFixedSocketLocation() {
        val usable = info.copy(agentLink = link)
        assertEquals("test -S \"\$SSH_AUTH_SOCK\" && ln -s \"\$SSH_AUTH_SOCK\" \"\$HOME/.ssh/$link\"", usable.agentCommand())
        assertEquals("test -L \"\$HOME/.ssh/$link\" && unlink \"\$HOME/.ssh/$link\"", usable.copy(linkPresent = true).agentCommand())
        assertNull(usable.copy(customSsh = true).agentCommand())
        assertNull(usable.copy(agentSocket = true).agentCommand())
    }

    @Test fun bridgeCannotChooseShellTextOrFilePaths() {
        for (invalid in listOf("../$link", "id_rsa", "/tmp/$link", "$link\n", "$link;", "$link ", link.dropLast(1), link + "a")) {
            assertNull(info.copy(agentLink = invalid).agentCommand())
            assertNull(info.copy(agentLink = invalid, linkPresent = true).agentCommand())
        }
    }
}
