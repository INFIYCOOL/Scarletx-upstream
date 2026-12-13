package ai.antigem.data.websync.sync

import android.content.Context
import ai.antigem.data.preferences.AuthPreferences
import kotlinx.coroutines.flow.firstOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Declarative schema & two-way read/write registry for Android app settings exposed to Web Sync.
 * Reads and mutates strictly through [AuthPreferences] so Android DataStore and in-memory StateFlows stay in sync.
 * Hardware/security-sensitive settings (Device Admin, Private Space crypto, SSH keys) are intentionally excluded.
 */
class WebSyncSettingsRegistry(context: Context) {

    enum class SettingType { BOOLEAN, ENUM, NUMBER }

    data class SettingDescriptor(
        val key: String,
        val category: String,
        val title: String,
        val description: String,
        val type: SettingType,
        val options: List<String> = emptyList(),
        val min: Double? = null,
        val max: Double? = null,
        val step: Double? = null,
        val read: suspend (AuthPreferences) -> Any,
        val write: suspend (AuthPreferences, Any) -> Boolean
    )

    private val authPrefs = AuthPreferences(context.applicationContext)

    private val descriptors: List<SettingDescriptor> = listOf(
        SettingDescriptor(
            key = "app_theme_mode",
            category = "Appearance",
            title = "Theme Mode",
            description = "Follow system or force Dark / Light theme",
            type = SettingType.ENUM,
            options = listOf("SYSTEM", "DARK", "LIGHT"),
            read = { it.themeMode.firstOrNull() ?: "SYSTEM" },
            write = { prefs, v ->
                val s = v.toString().uppercase()
                if (s in listOf("SYSTEM", "DARK", "LIGHT")) { prefs.saveThemeMode(s); true } else false
            }
        ),
        SettingDescriptor(
            key = "chat_font_scale",
            category = "Appearance",
            title = "Chat Font Scale",
            description = "Scale factor for chat message text",
            type = SettingType.NUMBER,
            min = 0.75, max = 1.6, step = 0.05,
            read = { it.chatFontScale.firstOrNull()?.toDouble() ?: 1.0 },
            write = { prefs, v ->
                val f = v.toString().toFloatOrNull()?.coerceIn(0.75f, 1.6f) ?: return@SettingDescriptor false
                prefs.saveChatFontScale(f)
                true
            }
        ),
        SettingDescriptor(
            key = "working_animation_enabled",
            category = "Appearance",
            title = "Working Animation",
            description = "Show animated spinner while agents are thinking",
            type = SettingType.BOOLEAN,
            read = { it.workingAnimationEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.saveWorkingAnimationEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "chat_dividers_enabled",
            category = "Appearance",
            title = "Chat Dividers",
            description = "Show subtle dividers between messages",
            type = SettingType.BOOLEAN,
            read = { it.chatDividersEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.saveChatDividersEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "group_chats_by_workspace",
            category = "Chats",
            title = "Group Chats by Workspace",
            description = "Group sidebar conversations by project folder",
            type = SettingType.BOOLEAN,
            read = { it.groupChatsByWorkspace.firstOrNull() ?: false },
            write = { prefs, v -> prefs.saveGroupChatsByWorkspace(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "group_agent_steps",
            category = "Chats",
            title = "Group Agent Steps",
            description = "Collapse intermediate tool steps into step pills",
            type = SettingType.BOOLEAN,
            read = { it.groupAgentSteps.firstOrNull() ?: true },
            write = { prefs, v -> prefs.saveGroupAgentSteps(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "chat_link_open_mode",
            category = "Chats",
            title = "Chat Link Opening",
            description = "How tapped web and localhost links in chat open",
            type = SettingType.ENUM,
            options = listOf("ASK", "IN_APP", "EXTERNAL"),
            read = { it.chatLinkOpenMode.firstOrNull() ?: "ASK" },
            write = { prefs, v ->
                val s = v.toString().uppercase()
                if (s in listOf("ASK", "IN_APP", "EXTERNAL")) { prefs.saveChatLinkOpenMode(s); true } else false
            }
        ),
        SettingDescriptor(
            key = "group_steps_min",
            category = "Chats",
            title = "Fold Agent Steps After",
            description = "Steps in a row before they fold into one progress pill (0 = always)",
            type = SettingType.NUMBER,
            min = 0.0, max = 10.0, step = 1.0,
            read = { it.groupStepsMin.firstOrNull() ?: 2 },
            write = { prefs, v ->
                val n = ((v as? Number)?.toInt() ?: v.toString().toIntOrNull())?.coerceIn(0, 10)
                    ?: return@SettingDescriptor false
                prefs.saveGroupStepsMin(n); true
            }
        ),
        SettingDescriptor(
            key = "show_message_stats",
            category = "Chats",
            title = "Show Message Stats",
            description = "Display token usage and latency below assistant replies",
            type = SettingType.BOOLEAN,
            read = { it.showMessageStats.firstOrNull() ?: false },
            write = { prefs, v -> prefs.saveShowMessageStats(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "command_auto_execution_policy",
            category = "Commands & Permissions",
            title = "Command Auto-Execution",
            description = "Approval policy for agent terminal commands",
            type = SettingType.ENUM,
            options = listOf("OFF", "AUTO", "EAGER"),
            read = { prefs ->
                // the daemon stores CASCADE_COMMANDS_AUTO_EXECUTION_*; the web UI shows the short token
                val raw = prefs.commandAutoExecutionPolicy.firstOrNull() ?: ""
                listOf("OFF", "AUTO", "EAGER").firstOrNull { raw.endsWith("_$it", ignoreCase = true) } ?: "OFF"
            },
            write = { prefs, v ->
                val token = v.toString().uppercase().removePrefix("CASCADE_COMMANDS_AUTO_EXECUTION_")
                if (token in listOf("OFF", "AUTO", "EAGER", "PROCEED")) {
                    prefs.setCommandAutoExecutionPolicy("CASCADE_COMMANDS_AUTO_EXECUTION_$token")
                    true
                } else false
            }
        ),
        SettingDescriptor(
            key = "command_sandbox_enabled",
            category = "Commands & Permissions",
            title = "Command Sandbox",
            description = "Run agent commands inside sandboxed constraints",
            type = SettingType.BOOLEAN,
            read = { it.commandSandboxEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setCommandSandboxEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "require_approval_for_file_edits",
            category = "Commands & Permissions",
            title = "Approve File Edits",
            description = "Require confirmation before agents edit files",
            type = SettingType.BOOLEAN,
            read = { it.requireApprovalForFileEdits.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setRequireApprovalForFileEdits(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "is_terminal_tool_enabled",
            category = "Tools",
            title = "Terminal Tool",
            description = "Allow agents to run terminal commands",
            type = SettingType.BOOLEAN,
            read = { it.isTerminalToolEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setTerminalToolEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "is_file_tool_enabled",
            category = "Tools",
            title = "File Tool",
            description = "Allow agents to read and modify workspace files",
            type = SettingType.BOOLEAN,
            read = { it.isFileToolEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setFileToolEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "is_web_search_tool_enabled",
            category = "Tools",
            title = "Web Search Tool",
            description = "Allow agents to search the web",
            type = SettingType.BOOLEAN,
            read = { it.isWebSearchToolEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setWebSearchToolEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "is_web_reader_tool_enabled",
            category = "Tools",
            title = "Web Reader Tool",
            description = "Allow agents to fetch and read web pages",
            type = SettingType.BOOLEAN,
            read = { it.isWebReaderToolEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setWebReaderToolEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "is_choices_tool_enabled",
            category = "Tools",
            title = "Choices Questionnaire Tool",
            description = "Allow agents to ask structured multiple-choice questions",
            type = SettingType.BOOLEAN,
            read = { it.isChoicesToolEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setChoicesToolEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "is_math_tool_enabled",
            category = "Tools",
            title = "Math Tool",
            description = "Allow agents to evaluate math expressions",
            type = SettingType.BOOLEAN,
            read = { it.isMathToolEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setMathToolEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "is_interactive_ui_tool_enabled",
            category = "Tools",
            title = "Interactive UI Tool",
            description = "Allow agents to render interactive HTML widgets",
            type = SettingType.BOOLEAN,
            read = { it.isInteractiveUiToolEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setInteractiveUiToolEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "is_automation_tool_enabled",
            category = "Tools",
            title = "Automation Tool",
            description = "Allow agents to run Android automation actions",
            type = SettingType.BOOLEAN,
            read = { it.isAutomationToolEnabled.firstOrNull() ?: true },
            write = { prefs, v -> prefs.setAutomationToolEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "default_approval_scope",
            category = "Commands & Permissions",
            title = "Default Approval Scope",
            description = "Default scope when approving tool or command requests",
            type = SettingType.ENUM,
            options = listOf("ONCE", "SESSION", "PROJECT", "ALWAYS"),
            read = { prefs ->
                val raw = prefs.defaultApprovalScope.firstOrNull() ?: ""
                when {
                    raw.endsWith("_CONVERSATION", ignoreCase = true) -> "SESSION"
                    raw.endsWith("_PROJECT", ignoreCase = true) -> "PROJECT"
                    raw.endsWith("_GLOBAL", ignoreCase = true) || raw.endsWith("_PERMANENT", ignoreCase = true) -> "ALWAYS"
                    else -> "ONCE"
                }
            },
            write = { prefs, v ->
                val daemonValue = when (v.toString().uppercase()) {
                    "ONCE" -> "PERMISSION_SCOPE_ONCE"
                    "SESSION" -> "PERMISSION_SCOPE_CONVERSATION"
                    "PROJECT" -> "PERMISSION_SCOPE_PROJECT"
                    "ALWAYS" -> "PERMISSION_SCOPE_GLOBAL"
                    else -> null
                }
                if (daemonValue != null) { prefs.setDefaultApprovalScope(daemonValue); true } else false
            }
        ),
        SettingDescriptor(
            key = "context_window_limit",
            category = "AI & Context",
            title = "Context Window Limit",
            description = "Maximum token/context budget per conversation",
            type = SettingType.NUMBER,
            min = 4096.0,
            max = 1000000.0,
            step = 4096.0,
            read = { it.contextWindowLimit.firstOrNull() ?: 4096 },
            write = { prefs, v ->
                val num = ((v as? Number)?.toInt() ?: v.toString().toIntOrNull())?.coerceIn(4096, 1000000)
                    ?: return@SettingDescriptor false
                prefs.setContextWindowLimit(num); true
            }
        ),
        SettingDescriptor(
            key = "gemmy_enabled",
            category = "Appearance",
            title = "Gemmy Pet",
            description = "Show the interactive Gemmy companion in the UI",
            type = SettingType.BOOLEAN,
            read = { it.isGemmyEnabled.firstOrNull() ?: false },
            write = { prefs, v -> prefs.setGemmyEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "use_ssh_terminal",
            category = "Environment & Device",
            title = "Use SSH Terminal",
            description = "Route terminal commands over SSH instead of local shell",
            type = SettingType.BOOLEAN,
            read = { it.useSshTerminal.firstOrNull() ?: false },
            write = { prefs, v -> prefs.setUseSshTerminal(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "local_tools_enabled",
            category = "Environment & Device",
            title = "Local Tools",
            description = "Enable on-device local tools and binaries",
            type = SettingType.BOOLEAN,
            read = { it.isLocalToolsEnabled.firstOrNull() ?: false },
            write = { prefs, v -> prefs.setLocalToolsEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "terminal_launcher_enabled",
            category = "Environment & Device",
            title = "Terminal Launcher",
            description = "Show quick terminal launcher in the app",
            type = SettingType.BOOLEAN,
            read = { it.isTerminalLauncherEnabled.firstOrNull() ?: false },
            write = { prefs, v -> prefs.setTerminalLauncherEnabled(asBool(v)); true }
        ),
        SettingDescriptor(
            key = "terminal_launcher_style",
            category = "Environment & Device",
            title = "Terminal Launcher Style",
            description = "Visual style of the quick terminal launcher",
            type = SettingType.ENUM,
            options = listOf("FLOATING", "DOCKED", "MINIMAL"),
            read = { it.terminalLauncherStyle.firstOrNull() ?: "FLOATING" },
            write = { prefs, v -> prefs.setTerminalLauncherStyle(v.toString()); true }
        ),
        SettingDescriptor(
            key = "is_dev_mode_enabled",
            category = "Developer",
            title = "Developer Mode",
            description = "Show raw payloads, telemetry, and diagnostics",
            type = SettingType.BOOLEAN,
            read = { it.isDevModeEnabled.firstOrNull() ?: false },
            write = { prefs, v -> prefs.setDevModeEnabled(asBool(v)); true }
        )
    )

    suspend fun exportAllJson(): JSONArray {
        val arr = JSONArray()
        for (d in descriptors) {
            val value = runCatching { d.read(authPrefs) }.getOrNull()
            arr.put(JSONObject().apply {
                put("key", d.key)
                put("category", d.category)
                put("title", d.title)
                put("description", d.description)
                put("type", d.type.name.lowercase())
                if (d.options.isNotEmpty()) put("options", JSONArray(d.options))
                if (d.min != null) put("min", d.min)
                if (d.max != null) put("max", d.max)
                if (d.step != null) put("step", d.step)
                put("value", value)
            })
        }
        return arr
    }

    suspend fun updateSetting(key: String, rawValue: Any?): Boolean {
        if (rawValue == null) return false
        val desc = descriptors.firstOrNull { it.key == key } ?: return false
        return runCatching { desc.write(authPrefs, rawValue) }.getOrDefault(false)
    }

    private fun asBool(v: Any): Boolean = when (v) {
        is Boolean -> v
        is String -> v.equals("true", ignoreCase = true) || v == "1"
        is Number -> v.toInt() != 0
        else -> false
    }
}
