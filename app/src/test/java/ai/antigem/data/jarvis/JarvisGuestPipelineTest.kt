package ai.antigem.data.jarvis

import ai.antigem.domain.model.AgentKind
import ai.antigem.domain.model.ChatAttachment
import ai.antigem.domain.model.ChatMessage
import ai.antigem.domain.model.MessageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The in-chat pipeline: only the trigger reaches Jarvis, and what context Jarvis gets. */
class JarvisGuestPipelineTest {

    @Test
    fun onlyTheTriggerReachesJarvisAndAgentCommandsStayWithTheChat() {
        assertNull(JarvisGuest.parse("/agent fix the test"))
        assertNull(JarvisGuest.parse("/chat now"))
        assertNull(JarvisGuest.parse("/jarvisstop now"))
        assertEquals("", JarvisGuest.parse("/jarvis"))
        assertEquals("what now", JarvisGuest.parse("/jarvis what now"))
    }

    @Test
    fun theDecisionRoutesEveryJarvisCommandWhenInChatIsOn() {
        assertEquals(JarvisGuest.Command.Question("what now"), JarvisGuest.command("/jarvis what now", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.Usage, JarvisGuest.command("/jarvis", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.Stop, JarvisGuest.command("/jarvis stop", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("/agent fix the test", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("/chat now", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("/jarvisstop now", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("hello", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.Autopilot("ship it"), JarvisGuest.command("/jarvis-autopilot ship it", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.AutopilotUsage, JarvisGuest.command("/jarvis-autopilot", inChatEnabled = true))
        assertEquals(JarvisGuest.Command.StopAutopilot, JarvisGuest.command("/jarvis-autopilot stop", inChatEnabled = true))
    }

    @Test
    fun turningInChatOffPassesTheTriggerThroughToTheAgent() {
        // the message must not be swallowed: it reaches the chat's agent as ordinary text
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("/jarvis what now", inChatEnabled = false))
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("/jarvis stop", inChatEnabled = false))
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("/jarvis-autopilot ship it", inChatEnabled = false))
        assertEquals(JarvisGuest.Command.AgentMessage, JarvisGuest.command("hello", inChatEnabled = false))
    }

    @Test
    fun theGuestGetsTheChatsRecentContextAndAttachments() {
        val history = listOf(
            message(MessageRole.USER, "how is the pipeline wired?"),
            message(MessageRole.ASSISTANT, "Slash commands call Jarvis; replies are tagged."),
            message(MessageRole.USER, "and follow-ups?")
        )
        val text = JarvisContext.format(
            title = "Jarvis pipeline",
            agent = AgentKind.CLAUDE,
            project = "/home/antigem/Antigem-Fork",
            history = history,
            attachments = listOf(attachment("notes.md", "/home/antigem/notes.md")),
            cloud = false
        )
        assertTrue(text.contains("The chat you were called into, \"Jarvis pipeline\""))
        assertTrue(text.contains("Claude Code"))
        assertTrue(text.contains("/home/antigem/Antigem-Fork"))
        assertTrue(text.contains("[User] how is the pipeline wired?"))
        assertTrue(text.contains("[Assistant] Slash commands call Jarvis"))
        assertTrue(text.contains("[User] and follow-ups?"))
        assertTrue(text.contains("notes.md (/home/antigem/notes.md)"))
        assertTrue(text.contains("the user's current message is what you answer"))
    }

    @Test
    fun cloudChatsGetAttachmentNamesNotLocalPaths() {
        val text = JarvisContext.format(
            title = "cloud chat",
            agent = AgentKind.AGY,
            project = null,
            history = listOf(message(MessageRole.USER, "here")),
            attachments = listOf(attachment("shot.png", "/hidden/path/shot.png")),
            cloud = true
        )
        assertTrue(text.contains("shot.png"))
        assertTrue(!text.contains("/hidden/path/shot.png"))
    }

    @Test
    fun theNewestMessagesSurviveTheBudget() {
        val old = message(MessageRole.USER, "old ".repeat(2000))
        val recent = message(MessageRole.ASSISTANT, "the newest answer")
        val text = JarvisContext.format(
            title = "t", agent = AgentKind.AGY, project = null,
            history = listOf(old, recent), attachments = emptyList(), cloud = false, budget = 400
        )
        assertTrue(text.contains("[Assistant] the newest answer"))
        assertTrue(!text.contains("old ".repeat(100)))
    }

    private fun message(role: MessageRole, content: String) = ChatMessage(
        id = "m-$role-${content.take(8)}",
        conversationId = "c",
        role = role,
        content = content
    )

    private fun attachment(name: String, path: String) = ChatAttachment(
        id = "a", name = name, path = path
    )
}