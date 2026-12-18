package ai.antigem.data.agent.jev

import ai.antigem.data.agent.claude.ClaudeConfigManager
import ai.antigem.data.agent.claude.ClaudeMcpAddRequest
import ai.antigem.data.agent.codex.CodexChatBackend
import ai.antigem.data.agent.dsh.DshChatBackend
import ai.antigem.data.agent.dsh.DshMcpServer
import ai.antigem.data.agent.opencode.OpenCodeChatBackend
import ai.antigem.data.remote.AndroidLocalBridgeServer
import android.content.Context
import android.util.Log

/**
 * JevMcpSeeder - makes jev reachable by every agent, once, without the user wiring it by hand.
 *
 * The jev tool is served by the app's local bridge at /jev, but only Antigravity's config was ever seeded with
 * it: Claude, Codex, OpenCode and DeepSeek never got the server, so their agents were told to use jev_batch
 * and had no such tool. This adds it through each harness's own save API (so the URL/header format is theirs,
 * never hand-written here).
 *
 * Each harness has its own "seeded" flag: it is added once, and if the user removes it later it stays removed.
 * A harness added to the app later has no flag yet, so it gets seeded too (no global version to bump).
 */
object JevMcpSeeder {

    private const val PREFS = "jev_mcp_seed"

    private fun url(): String {
        val port = AndroidLocalBridgeServer.instance?.boundPort ?: AndroidLocalBridgeServer.DEFAULT_PORT
        return "http://127.0.0.1:$port/jev"
    }

    /**
     * Adds jev to any harness that lacks it and was never seeded. Safe to call on every start.
     * [headers] is the local server's auth header (X-Device-Id → key).
     */
    suspend fun seedOnce(
        context: Context,
        headers: Map<String, String>,
        claude: ClaudeConfigManager?,
        codex: CodexChatBackend?,
        openCode: OpenCodeChatBackend?,
        dsh: DshChatBackend?
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        fun seeded(key: String) = prefs.getBoolean(key, false)
        fun markSeeded(key: String) = prefs.edit().putBoolean(key, true).apply()

        // Claude Code: its loaded list is the source of truth. Not loaded yet → ask, and retry next start.
        if (claude != null && !seeded("claude")) {
            if (claude.mcpServers.value.isEmpty()) {
                claude.loadMcp(null)
            } else {
                if (claude.mcpServers.value.none { it.name == JevEngine.MCP_NAME }) {
                    claude.addMcp(
                        ClaudeMcpAddRequest(name = JevEngine.MCP_NAME, transport = "http", url = url(), headers = headers),
                        null
                    )
                    Log.i("Jev", "jev_mcp added to Claude")
                }
                markSeeded("claude")
            }
        }

        if (codex != null && !seeded("codex")) {
            codex.mcpServerNames().onSuccess { names ->
                if (JevEngine.MCP_NAME !in names) {
                    codex.addRemoteMcp(JevEngine.MCP_NAME, url(), headers)
                        .onSuccess { Log.i("Jev", "jev_mcp added to Codex"); markSeeded("codex") }
                        .onFailure { Log.w("Jev", "seed codex failed: ${it.message}") }
                } else {
                    markSeeded("codex")
                }
            }.onFailure { Log.w("Jev", "seed codex failed: ${it.message}") }
        }

        if (openCode != null && !seeded("opencode")) {
            openCode.client.mcpList().onSuccess { list ->
                if (list.none { it.name == JevEngine.MCP_NAME }) {
                    openCode.client.addRemoteMcp(JevEngine.MCP_NAME, url(), headers)
                        .onSuccess { Log.i("Jev", "jev_mcp added to OpenCode"); markSeeded("opencode") }
                        .onFailure { Log.w("Jev", "seed opencode failed: ${it.message}") }
                } else {
                    markSeeded("opencode")
                }
            }.onFailure { Log.w("Jev", "seed opencode failed: ${it.message}") }
        }

        if (dsh != null && !seeded("dsh")) {
            val current = dsh.settings.config.value?.mcp
            if (current != null) {
                if (current.none { it.name == JevEngine.MCP_NAME }) {
                    dsh.settings.saveMcp(
                        current + DshMcpServer(
                            name = JevEngine.MCP_NAME,
                            transport = "streamable-http",
                            url = url(),
                            headers = headers
                        )
                    ) { err ->
                        if (err == null) { Log.i("Jev", "jev_mcp added to DeepSeek"); markSeeded("dsh") }
                        else Log.w("Jev", "seed dsh failed: $err")
                    }
                } else {
                    markSeeded("dsh")
                }
            }
        }
    }
}
