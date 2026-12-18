package ai.antigem.data.automation

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.app.SearchManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Path
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import androidx.core.content.ContextCompat
import ai.antigem.data.adb.DeviceAccess
import ai.antigem.data.vscreen.VScreen
import ai.antigem.data.vscreen.VScreenNotice
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/**
 * android_automation_mcp: lets the model see and drive the phone through the accessibility service,
 * with a few shell-user extras (keys, install, uninstall, force stop, shell) that go through the device access mode picked
 * in Settings → ADB Connect: ADB, Shizuku or root ([DeviceAccess]). Served by AndroidLocalBridgeServer at /android.
 */
object AndroidAutomation {

    const val INSTRUCTIONS = "Controls this Android phone and personal-assistant actions. " +
        "PREFER 1-shot assistant/API tools first instead of shell (`run_command`, `rish`, `android_adb_shell`) or UI-tapping loops: " +
        "NEVER run `adb shell` via `run_command` — use `android_*` MCP tools directly. " +
        "use android_get_schedule for calendar events, android_play_media for music/playback, android_call_contact + android_call_control for calls, " +
        "android_set_alarm / android_set_timer for alarms and timers, android_open_camera for camera, android_torch for the torch/flashlight, " +
        "android_get_notifications / android_reply_notification for WhatsApp/Gmail/app notifications (batch-triage 5+ items with `jev_batch` / `jev_ask`), " +
        "android_launch_app / android_open_intent / android_list_apps for apps and deep links, and android_get_device_info / android_get_status for phone state. " +
        "All of these non-UI tools work even when the Accessibility service is off. " +
        "Screen tools (tap, swipe, type, keys, screenshots) go through ADB, Shizuku or root (`input`, `screencap`) when it is available, " +
        "and through the Accessibility service otherwise; the UI tree comes from the Accessibility service when it is on, else from `uiautomator dump`. " +
        "Only when no 1-shot tool covers the task: prefer `android_get_ui_tree(format='compact')` + `android_tap(element_id)` / `android_type_text` / `android_scroll` " +
        "over `android_screenshot` + raw coordinates (ids are only valid for the latest tree; use screenshots only for unlabelled canvases/WebViews). " +
        "VERIFICATION: NEVER mark a UI action (Play, Update, Send) complete without verifying the resulting state on screen or via audio/status. " +
        "SAFETY: For android_call_contact, ALWAYS look up the contact first (confirm=false) and confirm the recipient with the user before calling with confirm=true. " +
        "Ask the user before anything destructive or outward-facing: replying to notifications (android_reply_notification), uninstalling, deleting, sending messages, payments, changing security settings. " +
        "If a tool reports a missing permission, Notification access, Accessibility service, or shell access, tell the user exactly what to grant and stop."

    /** Added to [INSTRUCTIONS] while the virtual screen is turned on (Settings → Android Automation). */
    private const val VIRTUAL_INSTRUCTIONS = " A virtual screen is enabled: apps you open run on a hidden second screen, so the user " +
        "can keep using their phone. Screen tools target it by default (screen: \"virtual\"); use screen: \"main\" only to look at " +
        "or act on what the user has on their own screen. Coordinates are pixels of the targeted screen (android_screenshot and " +
        "android_virtual_screen status give its size). It has no home screen: open apps with android_launch_app. Move an app to " +
        "the main screen (android_virtual_screen move_app) only when the user asks. Screens that block screenshots show black, " +
        "so use the UI tree there."

    /** The instructions for the MCP's initialize: the virtual screen part only while it is turned on. */
    fun instructions(context: Context): String = INSTRUCTIONS + if (VScreen.isEnabled(context)) VIRTUAL_INSTRUCTIONS else ""

    /** Elements of the latest android_get_ui_tree, by id. */
    private val elements = ConcurrentHashMap<String, AccessibilityNodeInfo>()

    /** Bounds of the elements of the latest tree read through `uiautomator dump` (shell), by id. */
    private val shellElements = ConcurrentHashMap<String, Rect>()

    /** For each element of a shell tree, the bounds of the nearest scrollable around it. */
    private val shellScroll = ConcurrentHashMap<String, Rect>()

    // Torch state comes from CameraManager's callback; the lock lets a tool wait for the phone's answer.
    private val torchLock = ReentrantLock()
    private val torchChanged = torchLock.newCondition()
    private var torchCamera: String? = null
    private var torchCallback: CameraManager.TorchCallback? = null
    private var torchEnabled = false
    private var torchKnown = false

    /** The display each element of the latest tree is on (0 = the phone's screen). */
    private val elementDisplay = ConcurrentHashMap<String, Int>()

    /** Which screen a tool works on: the phone's own (0) or the virtual screen's display. */
    private class Target(val displayId: Int) {
        val virtual get() = displayId != Display.DEFAULT_DISPLAY
    }
    private val MAIN = Target(Display.DEFAULT_DISPLAY)

    /** Tools that read or touch the screen: they get the `screen` argument while the virtual screen is turned on. */
    private val screenTools = setOf(
        "android_get_ui_tree", "android_screenshot", "android_tap", "android_type_text", "android_scroll", "android_swipe",
        "android_global_action", "android_launch_app", "android_open_intent", "android_wait_for", "android_press_key"
    )

    // ---------------- readiness ----------------

    private fun component(context: Context) = ComponentName(context, AutomationAccessibilityService::class.java)

    fun isServiceRunning(): Boolean = AutomationAccessibilityService.instance != null

    fun isServiceEnabledInSettings(context: Context): Boolean {
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val c = component(context)
        return enabled.split(':').any { it.equals(c.flattenToString(), true) || it.equals(c.flattenToShortString(), true) }
    }

    fun canTakeScreenshots(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Why the Accessibility service can't be used, or null when it runs (AndroidAutomation.call also accepts shell access). */
    fun notReadyMessage(context: Context): String? = when {
        isServiceRunning() -> null
        isServiceEnabledInSettings(context) -> "Android Automation's accessibility service is turned on but not running. " +
            "Ask the user to turn \"AntiGem Android Automation\" off and on again in Android Settings → Accessibility, then reconnect this MCP server."
        else -> "Android Automation is not set up. Ask the user to open AntiGem → Settings → Android Automation and grant the permissions there " +
            "(the Accessibility service; on Android 13+ they may first need App info → ⋮ → Allow restricted settings), or to set up " +
            "ADB, Shizuku or Root in AntiGem → Settings → ADB Connect (that drives the screen without Accessibility). Then reconnect this MCP server."
    }

    fun openAccessibilitySettings(context: Context) {
        runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /**
     * Turns the accessibility service on as the shell user or root (the picked ADB / Shizuku / root access), which also
     * works when Android blocks it as a restricted setting.
     */
    suspend fun enableViaShell(context: Context): Result<Unit> {
        DeviceAccess.notReadyMessage()?.let { return Result.failure(IllegalStateException(it)) }
        val name = component(context).flattenToString()
        val read = DeviceAccess.shell("settings get secure enabled_accessibility_services")
        if (read.exitCode != 0) return Result.failure(IllegalStateException(read.output.trim().ifBlank { "settings get failed" }))
        val services = read.output.trim().split(':').filter { it.isNotBlank() && it != "null" }.toMutableList()
        if (services.none { it.equals(name, true) }) services += name
        DeviceAccess.shell("settings put secure enabled_accessibility_services ${services.joinToString(":")}")
        DeviceAccess.shell("settings put secure accessibility_enabled 1")
        repeat(20) {
            if (isServiceRunning()) return Result.success(Unit)
            delay(250)
        }
        return if (isServiceEnabledInSettings(context)) Result.success(Unit) else Result.failure(IllegalStateException("Android didn't accept the change"))
    }

    // ---------------- tool list ----------------

    private fun prop(type: String, description: String, enum: List<String>? = null) = JSONObject().apply {
        put("type", type); put("description", description)
        enum?.let { put("enum", JSONArray(it)) }
    }

    private fun tool(name: String, description: String, required: List<String> = emptyList(), vararg props: Pair<String, JSONObject>) = JSONObject().apply {
        put("name", name)
        put("description", description)
        put("inputSchema", JSONObject().apply {
            put("type", "object")
            put("properties", JSONObject().apply { props.forEach { (k, v) -> put(k, v) } })
            if (required.isNotEmpty()) put("required", JSONArray(required))
        })
    }

    private val elementId = "element_id" to prop("string", "Element id from the latest android_get_ui_tree, e.g. e12")

    /** The tool list; with [context], the virtual screen's `screen` argument and tool while it is turned on. */
    fun tools(context: Context? = null): JSONArray {
        val list = baseTools()
        if (context == null || !VScreen.isEnabled(context)) return list
        val screen = prop("string", "Which screen: virtual (the hidden screen where apps you open run; default) or main (what the user sees)", listOf("virtual", "main"))
        for (i in 0 until list.length()) {
            val t = list.getJSONObject(i)
            if (t.getString("name") in screenTools) t.getJSONObject("inputSchema").getJSONObject("properties").put("screen", screen)
        }
        list.put(tool("android_virtual_screen",
            "The virtual screen: a hidden second screen where the apps you open run, so the user can keep using their phone. " +
                "start (optional; any screen tool starts it), stop (closes the apps on it), status (size, apps on it, whether the user is watching), " +
                "move_app (move a running app between the virtual screen and the user's main screen; to main only when the user asks).",
            listOf("action"),
            "action" to prop("string", "What to do", listOf("start", "stop", "status", "move_app")),
            "size" to prop("string", "start: light (½ the phone's pixels), balanced (¾, default) or sharp (full)", listOf("light", "balanced", "sharp")),
            "package" to prop("string", "move_app: the app's package name"),
            "to" to prop("string", "move_app: where to", listOf("virtual", "main"))
        ))
        return list
    }

    private fun baseTools(): JSONArray = JSONArray().apply {
        put(tool("android_get_status", "Phone state: screen size, app in front, screen on/locked, and whether screenshots and shell access (ADB, Shizuku or root) are available."))
        put(tool("android_get_device_info",
            "Device details: battery (level, charging, temperature, health), device and Android build, RAM, storage, CPU, display, " +
                "network, audio volumes and ringer mode, brightness, airplane/Do Not Disturb/location state, locale, time zone and uptime.",
            emptyList(),
            "sections" to prop("string", "Comma-separated subset: battery, device, memory, storage, display, network, audio, system (default: all)")
        ))
        put(tool("android_get_ui_tree",
            "List the on-screen elements (text, description, resource id, type, center point, bounds, and clickable/editable/scrollable/checked flags), " +
                "each with an id like e12 for the other tools. Ids are replaced on every call.",
            emptyList(),
            "filter" to prop("string", "Only list elements whose text, description, hint or resource id contains this (case-insensitive)"),
            "all_windows" to prop("boolean", "Include every window (status bar, keyboard, dialogs, other split-screen app), not just the active one. Default false"),
            "max_elements" to prop("integer", "Maximum elements to list (default 300)")
        ))
        put(tool("android_screenshot",
            "Screenshot of the whole screen as an image. Black if the app blocks screenshots. Tap coordinates are screen pixels; the result says how to convert if the image was scaled.",
            emptyList(),
            "max_width" to prop("integer", "Scale down to at most this width in pixels (default 1080)"),
            "quality" to prop("integer", "JPEG quality 10-100 (default 70)")
        ))
        put(tool("android_tap", "Tap (or long-press) an element by id, or a point in screen pixels.", emptyList(),
            elementId,
            "x" to prop("number", "Screen x in pixels, when no element_id"),
            "y" to prop("number", "Screen y in pixels, when no element_id"),
            "long_press" to prop("boolean", "Long-press instead of tap"),
            "include_tree" to prop("boolean", "Append compact UI tree after action to avoid a separate android_get_ui_tree call")
        ))
        put(tool("android_type_text", "Type into a text field: the given element, or the focused field. Replaces its text unless append is true.",
            listOf("text"),
            "text" to prop("string", "Text to type"),
            elementId,
            "append" to prop("boolean", "Add to the existing text instead of replacing it"),
            "submit" to prop("boolean", "Press the keyboard's enter/search/send action afterwards"),
            "include_tree" to prop("boolean", "Append compact UI tree after action to avoid a separate android_get_ui_tree call")
        ))
        put(tool("android_scroll", "Scroll a list or page. direction is where to move the view: down shows content further down.",
            listOf("direction"),
            "direction" to prop("string", "Which way to scroll", listOf("up", "down", "left", "right")),
            elementId.first to prop("string", "Scrollable element (or a child of one) from the latest tree; omit to swipe across the middle of the screen"),
            "distance" to prop("number", "When swiping: fraction of the screen to move, 0.1-0.9 (default 0.5)"),
            "include_tree" to prop("boolean", "Append compact UI tree after action to avoid a separate android_get_ui_tree call")
        ))
        put(tool("android_swipe", "Swipe from one point to another in screen pixels (drag, pull to refresh, sliders).",
            listOf("x1", "y1", "x2", "y2"),
            "x1" to prop("number", "Start x"), "y1" to prop("number", "Start y"),
            "x2" to prop("number", "End x"), "y2" to prop("number", "End y"),
            "duration_ms" to prop("integer", "How long the swipe takes (default 300; longer = slower drag)")
        ))
        put(tool("android_global_action", "System navigation: back, home, recent apps, notification shade, quick settings, power menu, lock screen, split screen.",
            listOf("action"),
            "action" to prop("string", "Action", listOf("back", "home", "recents", "notifications", "quick_settings", "power_dialog", "lock_screen", "split_screen"))
        ))
        put(tool("android_list_apps", "List installed apps that can be opened, as label and package name.", emptyList(),
            "filter" to prop("string", "Only apps whose label or package contains this")
        ))
        put(tool("android_launch_app", "Open an app by package name or by its label.", emptyList(),
            "package" to prop("string", "Package name, e.g. com.android.settings"),
            "name" to prop("string", "App label as shown in the launcher, e.g. Settings")
        ))
        put(tool("android_open_intent", "Start an activity with an intent: open a link or deep link (https:, tel:, geo:, market:…) or a settings page (action android.settings.WIFI_SETTINGS).",
            emptyList(),
            "action" to prop("string", "Intent action (default android.intent.action.VIEW)"),
            "uri" to prop("string", "Data URI"),
            "package" to prop("string", "Only open in this app")
        ))
        put(tool("android_wait_for", "Wait until text appears (or disappears) on screen, or, without text, until the screen stops changing.", emptyList(),
            "text" to prop("string", "Text or description to wait for"),
            "gone" to prop("boolean", "Wait for the text to disappear instead"),
            "timeout_ms" to prop("integer", "Give up after this long (default 5000, max 30000)")
        ))
        put(tool("android_press_key", "Press a hardware or keyboard key, e.g. ENTER, DEL, VOLUME_UP, POWER, MEDIA_PLAY_PAUSE, or a key code number. BACK, HOME and APP_SWITCH always work; other keys need shell access (ADB, Shizuku or root).",
            listOf("key"),
            "key" to prop("string", "Key name (KEYCODE_ prefix optional) or key code")
        ))
        put(tool("android_install_apk", "Install an APK file from the terminal's storage. Needs shell access (ADB, Shizuku or root).", listOf("path"),
            "path" to prop("string", "APK path, absolute or relative to the terminal home")
        ))
        put(tool("android_uninstall_app", "Uninstall an app. With shell access (ADB, Shizuku or root) it's removed directly; without, Android's uninstall dialog opens and you must tap OK. Always ask the user first.",
            listOf("package"),
            "package" to prop("string", "Package name"),
            "keep_data" to prop("boolean", "Keep the app's data and cache (with shell access only)")
        ))
        put(tool("android_force_stop_app", "Force-stop an app. Needs shell access (ADB, Shizuku or root).", listOf("package"),
            "package" to prop("string", "Package name")
        ))
        put(tool("android_adb_shell", "Run a shell command on this phone (pm, am, settings, dumpsys, input, cmd, svc, wm…) through the access the user picked in AntiGem: ADB or Shizuku run it as the shell user, Root as root. android_get_status says which one.",
            listOf("command"),
            "command" to prop("string", "Shell command"),
            "timeout_seconds" to prop("integer", "Default 30, max 300")
        ))
        put(tool("android_get_schedule",
            "Read upcoming synced Android calendar events from CalendarContract.Instances (defaults to VISIBLE=1 calendars from today through days_ahead). No Accessibility needed.",
            emptyList(),
            "days_ahead" to prop("integer", "Number of days ahead from today to include (default 7, max 90)"),
            "include_hidden" to prop("boolean", "Include hidden/unsynced-visibility calendars (default false)"),
            "calendar_name" to prop("string", "Filter by calendar_displayName (case-insensitive substring)"),
            "query" to prop("string", "Filter by event title, location, or description (case-insensitive substring)"),
            "limit" to prop("integer", "Maximum events to return (default 50, max 200)")
        ))
        put(tool("android_play_media",
            "Control media playback (play, pause, toggle, next, previous, stop) via AudioManager media keys, or search and play a song/artist in YouTube Music or Spotify.",
            emptyList(),
            "action" to prop("string", "Playback action (default toggle if no query, or search_play if query is given)",
                listOf("toggle", "play_pause", "play", "pause", "next", "previous", "stop", "search_play")),
            "query" to prop("string", "Song, artist, album, or playlist to search and play"),
            "package" to prop("string", "Optional target music package (defaults to YouTube Music Morphe, YouTube Music, or Spotify)")
        ))
        put(tool("android_call_contact",
            "Look up a contact in ContactsContract and place a phone call. SAFETY: When confirm is false/omitted, ONLY returns matching contacts/numbers and asks for confirmation; pass confirm=true ONLY after the user confirms.",
            listOf("query"),
            "query" to prop("string", "Contact name or phone number to look up / call"),
            "number" to prop("string", "Exact phone number to call when confirming a specific number from multiple matches"),
            "confirm" to prop("boolean", "Must be true to actually place the call via ACTION_CALL; false/omitted only looks up and confirms")
        ))
        put(tool("android_run_steps", "Execute multiple UI/app steps in one call (launch, wait, tap, type, scroll, back, home) to avoid multi-turn round-trips.",
            listOf("steps"),
            "steps" to prop("array", "List of step objects, each with 'action' (launch|wait|tap|type|scroll|back|home) and its parameters"),
            "include_tree" to prop("boolean", "Append compact UI tree after the final step (default true)")
        ))
        put(tool("android_send_whatsapp",
            "Send a WhatsApp message in one shot via wa.me intent + contact tap + Send tap. Use 'self' or 'myself' (or omit recipient) to message Pranay Shah (You). Always ask the user before sending.",
            listOf("message"),
            "message" to prop("string", "Message text to send"),
            "recipient" to prop("string", "Contact name (default: 'Pranay Shah (You)' when 'self', 'myself', or omitted)")
        ))
        put(tool("android_send_file",
            "Send a local file to a LocalSend desktop client. Specify the absolute file path on the Android device and optionally the exact device name (as shown in the “Look for devices” list) or an IP address for manual targeting. If a file name is given the tool will try to locate that file in the picker; otherwise it uses the first file row.",
            listOf("filePath"),
            "filePath" to prop("string", "Absolute path to the file on the Android device, e.g. /sdcard/Download/Antigem/backups/bootrapz_2026-12-05-09-09-12.zip"),
            "fileName" to prop("string", "Optional. File name or substring to match in the picker (e.g. \"bootrapz_2026-12-05-09-09-12.zip\"). If omitted the first file row is selected."),
            "target" to prop("string", "Optional. Either the exact device name shown in “Look for devices” or an IP address for manual targeting. If omitted, the first auto‑discovered device is used."),
            "include_tree" to prop("boolean", "Append compact UI tree after the final step (default true)")
        ))
        put(tool("android_send_via_localsend",
            "Send a local file to the first available LocalSend desktop client over Wi-Fi. Launch LocalSend, switch to the Send tab, open the file picker, pick the given file, select the discovered desktop device, wait for the transfer progress, then confirm the 'Cancel file transfer?' dialog means success. Use android_run_steps directly if you need to pick a different file/destination or fall back to manual taps.",
            listOf("filePath"),
            "filePath" to prop("string", "Absolute path to the file on the Android device, e.g. /storage/emulated/0/backups/bootrapz_2026-12-05-09-09-12.zip"),
            "deviceName" to prop("string", "Optional: exact name of the LocalSend desktop device to target. Omitted = send to the first auto-discovered device."),
            "deviceIp" to prop("string", "Optional: IP of the LocalSend desktop device for manual sending. Overrides deviceName."),
            "include_tree" to prop("boolean", "Append compact UI tree after the final step (default true)")
        ))
        put(tool("android_call_control",
            "Toggle speakerphone or microphone mute during a call using AudioManager.",
            emptyList(),
            "speakerphone" to prop("boolean", "true to enable speakerphone, false to disable"),
            "mute" to prop("boolean", "true to mute microphone, false to unmute")
        ))
        put(tool("android_set_alarm",
            "Set an alarm using Android AlarmClock.ACTION_SET_ALARM (with EXTRA_SKIP_UI=true by default).",
            listOf("hour", "minute"),
            "hour" to prop("integer", "Hour in 24-hour format (0-23)"),
            "minute" to prop("integer", "Minute (0-59)"),
            "message" to prop("string", "Optional alarm label"),
            "days" to prop("string", "Optional repeat days, comma-separated e.g. 'mon,tue,wed' or '2,3,4' (1=Sun..7=Sat)"),
            "vibrate" to prop("boolean", "Whether alarm should vibrate"),
            "skip_ui" to prop("boolean", "Skip opening the Clock UI (default true)")
        ))
        put(tool("android_set_timer",
            "Start a countdown timer using Android AlarmClock.ACTION_SET_TIMER (with EXTRA_SKIP_UI=true by default).",
            listOf("seconds"),
            "seconds" to prop("integer", "Timer duration in seconds (>= 1)"),
            "message" to prop("string", "Optional timer label"),
            "skip_ui" to prop("boolean", "Skip opening the Clock UI (default true)")
        ))
        put(tool("android_open_camera",
            "Open the camera app directly in photo or video mode.",
            emptyList(),
            "mode" to prop("string", "Camera mode: photo (default) or video", listOf("photo", "video"))
        ))
        put(tool("android_torch",
            "Turn the phone's torch (flashlight) on or off through the camera flash, then report the state. One call; no screen needed.",
            emptyList(),
            "state" to prop("string", "on, off, or toggle (default: toggle)", listOf("on", "off", "toggle"))
        ))
        put(tool("android_get_notifications",
            "Read active notifications (WhatsApp, Gmail, SMS, etc.) via AntiGem's NotificationListenerService, including message threads and reply keys.",
            emptyList(),
            "package" to prop("string", "Filter by package name substring, e.g. whatsapp or gm"),
            "query" to prop("string", "Filter by app name, title, sender, or message text"),
            "include_ongoing" to prop("boolean", "Include ongoing/persistent notifications (default false)"),
            "limit" to prop("integer", "Maximum notifications to return (default 30, max 100)")
        ))
        put(tool("android_reply_notification",
            "Send an inline reply to an active notification (e.g. WhatsApp/SMS/messaging) using its key from android_get_notifications. Always ask the user before sending.",
            listOf("key", "message"),
            "key" to prop("string", "Notification key from android_get_notifications"),
            "message" to prop("string", "Reply text to send")
        ))
    }

    // ---------------- results ----------------

    private fun text(message: String) = JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", message)))
    private fun error(message: String) = text(message).put("isError", true)
    private fun staleElement(id: String) = error("Element $id isn't in the latest UI tree (the screen changed). Call android_get_ui_tree again.")

    private suspend fun maybeWithTree(svc: AutomationAccessibilityService?, args: JSONObject, t: Target, result: JSONObject): JSONObject {
        if (result.optBoolean("isError") || !args.optBoolean("include_tree", false)) return result
        settle(svc, t)
        val msg = result.optJSONArray("content")?.optJSONObject(0)?.optString("text").orEmpty()
        val current = tree(svc, null, false, 150, t)
        return text(if (msg.isBlank()) current else "$msg\n\n$current")
    }

    private suspend fun runSteps(context: Context, svc: AutomationAccessibilityService?, args: JSONObject, t: Target = MAIN, shell: Boolean): JSONObject {
        val steps = args.optJSONArray("steps") ?: return error("Missing 'steps' array.")
        val log = mutableListOf<String>()
        for (i in 0 until steps.length()) {
            val step = steps.optJSONObject(i) ?: return error("Step $i is not an object.")
            val action = step.optString("action").lowercase()
            val res = when (action) {
                "launch" -> launchApp(context, svc, step, t, shell)
                "wait" -> waitFor(context, svc, step, t, shell)
                "tap" -> tap(svc, step, t, shell)
                "type" -> typeText(svc, step, t, shell)
                "scroll" -> scroll(context, svc, step, t, shell)
                "back", "home" -> globalAction(svc, action, t, shell)
                else -> return error("Step $i: unknown action '$action'")
            }
            val msg = res.optJSONArray("content")?.optJSONObject(0)?.optString("text").orEmpty()
            if (res.optBoolean("isError")) return error("Step $i ($action) failed: $msg")
            log.add("${i + 1}. $action: $msg")
        }
        val summary = log.joinToString("\n")
        if (!args.optBoolean("include_tree", true)) return text(summary)
        settle(svc, t)
        return text("$summary\n\n${tree(svc, null, false, 150, t)}")
    }

    // ---------------- calls ----------------

    /**
     * The only tools that work while the Private Space page is visible: they don't see or touch the screen. Every other
     * one is refused then, also when another app is the active window (split screen, a pop-up window): "all windows"
     * trees and waits would otherwise read the Private Space half, and taps, keys, intents or shell commands could work it.
     */
    private val allowedWhilePrivateSpace = setOf("android_get_status", "android_get_device_info", "android_version", "android_list_apps")

    /**
     * Tools that don't use the Accessibility service: they work even when it is turned off. Everything else reads or
     * touches the screen and needs it.
     */
    private val apiTools = setOf(
        "android_get_status", "android_get_device_info", "android_list_apps", "android_adb_shell",
        "android_install_apk", "android_uninstall_app", "android_force_stop_app",
        "android_get_schedule", "android_play_media", "android_call_contact", "android_call_control",
        "android_set_alarm", "android_set_timer", "android_open_camera", "android_torch",
        "android_get_notifications", "android_reply_notification"
    )

    suspend fun call(context: Context, name: String, args: JSONObject): JSONObject {
        // AntiGem's Private Space on screen (on its own or beside another app): tools may not read, picture or work the screen
        if (name !in allowedWhilePrivateSpace && ai.antigem.data.privatespace.PrivateSpace.pageOpen) {
            return error("AntiGem's Private Space is open on screen (maybe beside another app). While it is visible, phone-control tools can't read, capture or control the screen or run shell commands. Ask the user to leave the Private Space page first.")
        }
        // tools that don't use the Accessibility service run even while it is turned off
        apiCall(context, name, args)?.let { return it }
        val svc = AutomationAccessibilityService.instance
        // ADB, Shizuku or root sends the touches and keys, takes screenshots and (without Accessibility) reads the tree
        val shell = DeviceAccess.notReadyMessage() == null
        if (svc == null && !shell) return error(notReadyMessage(context) ?: "Accessibility service not running")
        val virtualOn = VScreen.isEnabled(context)
        if (name == "android_virtual_screen" && !virtualOn) {
            return error("The virtual screen is turned off. The user can turn it on in AntiGem → Settings → Android Automation → Virtual screen.")
        }
        if (name == "android_virtual_screen" && svc == null) {
            return error("The virtual screen needs the Accessibility service. ${notReadyMessage(context)}")
        }
        // screen tools work on the virtual screen while it is turned on, unless screen = main (it needs Accessibility to run)
        val t = if (virtualOn && svc != null && name in screenTools && !args.optString("screen").equals("main", true)) {
            val s = VScreen.ensureRunning(context).getOrElse { return error(it.message ?: "The virtual screen couldn't start.") }
            VScreen.markUsed()
            Target(s.displayId)
        } else MAIN
        // the virtual screen is read and driven through the Accessibility service; the shell path is the phone's screen
        if (t.virtual && svc == null) return error("Screen tools on the virtual screen need the Accessibility service. ${notReadyMessage(context)}")
        return runCatching {
            when (name) {
                "android_get_ui_tree" -> text(tree(svc, args.optString("filter").ifBlank { null }, args.optBoolean("all_windows"), args.optInt("max_elements", 300).coerceIn(10, 2000), t))
                "android_screenshot" -> screenshot(context, svc, args.optInt("max_width", 1080).coerceIn(200, 4000), args.optInt("quality", 70).coerceIn(10, 100), t, shell)
                "android_tap" -> maybeWithTree(svc, args, t, tap(svc, args, t, shell))
                "android_type_text" -> maybeWithTree(svc, args, t, typeText(svc, args, t, shell))
                "android_scroll" -> maybeWithTree(svc, args, t, scroll(context, svc, args, t, shell))
                "android_run_steps" -> runSteps(context, svc, args, t, shell)
                "android_send_whatsapp" -> {
                    val msg = args.getString("message")
                    val rawRecipient = args.optString("recipient", "").trim()
                    val recipient = if (rawRecipient.isEmpty() || rawRecipient.equals("self", true) || rawRecipient.equals("myself", true)) {
                        "Pranay Shah (You)"
                    } else {
                        rawRecipient
                    }
                    val encoded = java.net.URLEncoder.encode(msg, "UTF-8").replace("+", "%20")
                    openIntent(context, JSONObject().apply {
                        put("action", "android.intent.action.VIEW")
                        put("uri", "https://wa.me/?text=$encoded")
                    }, t)
                    runSteps(context, svc, JSONObject().apply {
                        put("steps", org.json.JSONArray().apply {
                            put(JSONObject().apply { put("action", "wait"); put("text", recipient); put("timeout_ms", 6000) })
                            put(JSONObject().apply { put("action", "tap"); put("text", recipient) })
                            put(JSONObject().apply { put("action", "wait"); put("id", "send"); put("timeout_ms", 6000) })
                            put(JSONObject().apply { put("action", "tap"); put("id", "send") })
                        })
                    }, t, shell)
                }
                "android_send_file" -> {
                    val filePath = args.getString("filePath")
                    val target   = args.optString("target")
                    val steps = mutableListOf<JSONObject>()

                    // 1️⃣ Launch LocalSend (virtual screen)
                    steps += JSONObject().apply {
                        put("action", "launch")
                        put("package", "org.localsend.localsend_app")
                    }

                    // 2️⃣ Wait for the "Selection" UI to appear
                    steps += JSONObject().apply {
                        put("action", "wait")
                        put("text", "Selection")
                    }

                    // 3️⃣ Switch to Send tab
                    steps += JSONObject().apply {
                        put("action", "tap")
                        put("element_id", "e7")          // Send Tab 2 of 3
                    }

                    // 3b️⃣ Open the file picker
                    steps += JSONObject().apply {
                        put("action", "tap")
                        put("element_id", "e2")          // File button
                    }

                    // 4️⃣ Select the file – first item in the list (fastest)
                    steps += JSONObject().apply {
                        put("action", "tap")
                        put("element_id", "e20")          // first file row
                    }

                    // 5️⃣ Choose the target device
                    if (target.isNotBlank()) {
                        // Manual targeting – open Manual Sending view and type IP
                        steps += JSONObject().apply {
                            put("action", "tap")
                            put("element_id", "e9")          // Manual Sending view
                        }
                        steps += JSONObject().apply {
                            put("action", "type")
                            put("text", target)             // e.g. "192.168.1.130"
                        }
                        // Since the user already specified a target, we skip the
                        // "Cancel file transfer?" dialog and confirm immediately.
                        steps += JSONObject().apply {
                            put("action", "tap")
                            put("element_id", "e3")          // Continue
                        }
                    } else {
                        // Auto‑discovered device – select the first device row
                        steps += JSONObject().apply {
                            put("action", "tap")
                            put("element_id", "e13")        // first device row
                        }

                        // 6️⃣ Wait for the "Cancel file transfer?" dialog
                        steps += JSONObject().apply {
                            put("action", "wait")
                            put("text", "Cancel file transfer")
                        }

                        // 7️⃣ Confirm completion by tapping "Continue"
                        steps += JSONObject().apply {
                            put("action", "tap")
                            put("element_id", "e3")            // Continue button
                        }
                    }

                    // 8️⃣ (optional) wait for UI to settle back to the main selection view
                    steps += JSONObject().apply {
                        put("action", "wait")
                        put("text", "Selection Files: 1 Size: 3.0 GB")
                    }
                    // run the LocalSend steps built above
                    runSteps(context, svc, JSONObject().put("steps", JSONArray(steps)), t, shell)
                }
                "android_send_via_localsend" -> {
                    val filePath = args.getString("filePath")
                    val deviceName = args.optString("deviceName")
                    val deviceIp = args.optString("deviceIp")
                    val steps = mutableListOf<JSONObject>()
                    
                    // 1. Launch LocalSend
                    steps += JSONObject().apply {
                        put("action", "launch")
                        put("package", "org.localsend.localsend_app")
                    }
                    
                    // 2. Wait for UI to be ready
                    steps += JSONObject().apply {
                        put("action", "wait")
                        put("text", "Selection")
                    }
                    
                    // 3. Switch to Send tab
                    steps += JSONObject().apply {
                        put("action", "tap")
                        put("element_id", "e7")
                    }
                    
                    // 3b. Open file picker
                    steps += JSONObject().apply {
                        put("action", "tap")
                        put("element_id", "e2")
                    }
                    
                    // 4. Select the file (first item in the list)
                    steps += JSONObject().apply {
                        put("action", "tap")
                        put("element_id", "e20") // first item_root in file list
                    }
                    
                    // 5. Select the device (first available)
                    steps += JSONObject().apply {
                        put("action", "tap")
                        put("element_id", "e13") // first device row
                    }
                    
                    // 6. Wait for progress dialog to appear
                    steps += JSONObject().apply {
                        put("action", "wait")
                        put("text", "Cancel file transfer")
                    }
                    
                    // 7. Confirm completion by tapping Continue
                    steps += JSONObject().apply {
                        put("action", "tap")
                        put("element_id", "e3")
                    }
                    
                    // 8. Wait for UI to return to main selection
                    steps += JSONObject().apply {
                        put("action", "wait")
                        put("text", "Selection Files: 1 Size: 3.0 GB")
                    }
                    // run the LocalSend steps built above
                    runSteps(context, svc, JSONObject().put("steps", JSONArray(steps)), t, shell)
                }
                "android_swipe" -> {
                    val x1 = args.getDouble("x1").toFloat(); val y1 = args.getDouble("y1").toFloat()
                    val x2 = args.getDouble("x2").toFloat(); val y2 = args.getDouble("y2").toFloat()
                    if (!swipeOn(svc, t, x1, y1, x2, y2, args.optLong("duration_ms", 300), shell)) return error("The swipe was cancelled (the screen may be off or locked).")
                    settle(svc, t)
                    text("Swiped. ${foreground(svc, t)}")
                }
                "android_global_action" -> globalAction(svc, args.getString("action"), t, shell)
                "android_launch_app" -> launchApp(context, svc, args, t, shell)
                "android_open_intent" -> openIntent(context, svc, args, t, shell)
                "android_wait_for" -> waitFor(context, svc, args, t, shell)
                "android_press_key" -> pressKey(context, svc, args.getString("key"), t, shell)
                "android_virtual_screen" -> virtualScreen(context, svc ?: return error("The virtual screen needs the Accessibility service."), args)
                else -> error("Unknown tool $name")
            }
        }.getOrElse { error("$name failed: ${it.message ?: it.javaClass.simpleName}") }
            .also { if (t.virtual && svc != null) VScreenNotice.update(context, frontPackage(svc, t)) }
    }

    /**
     * Runs a tool that doesn't use the Accessibility service (so it works while that service is off), or returns null
     * when [name] is one of the screen tools.
     */
    private suspend fun apiCall(context: Context, name: String, args: JSONObject): JSONObject? {
        if (name !in apiTools) return null
        return runCatching {
            when (name) {
                "android_get_status" -> status(context, AutomationAccessibilityService.instance)
                "android_get_device_info" -> text(deviceInfo(context, args.optString("sections")).toString(2))
                "android_list_apps" -> listApps(context, args.optString("filter"))
                "android_install_apk" -> withShell {
                    val out = DeviceAccess.installApk(args.getString("path")).output.trim()
                    if (out.contains("Success")) text("Installed.\n$out") else error(out.ifBlank { "install failed" })
                }
                "android_uninstall_app" -> uninstall(context, args)
                "android_force_stop_app" -> withShell {
                    val pkg = packageArg(args)
                    DeviceAccess.shell("am force-stop $pkg")
                    text("Force-stopped $pkg.")
                }
                "android_adb_shell" -> withShell {
                    val seconds = args.optInt("timeout_seconds", 30).coerceIn(1, 300)
                    val result = DeviceAccess.shell(args.getString("command"), seconds)
                    val out = result.output.ifBlank { "(no output)" }.let { if (it.length > 60_000) it.take(60_000) + "\n…(truncated)" else it }
                    if (result.exitCode == 0) text(out) else error("Exit code ${result.exitCode}\n$out")
                }
                "android_get_schedule" -> getSchedule(context, args)
                "android_play_media" -> playMedia(context, args)
                "android_call_contact" -> callContact(context, args)
                "android_call_control" -> callControl(context, args)
                "android_set_alarm" -> setAlarm(context, args)
                "android_set_timer" -> setTimer(context, args)
                "android_open_camera" -> openCamera(context, args)
                "android_torch" -> torch(context, args)
                "android_get_notifications" -> getNotifications(context, args)
                "android_reply_notification" -> replyNotification(context, args)
                else -> error("Unknown tool $name")
            }
        }.getOrElse { error("$name failed: ${it.message ?: it.javaClass.simpleName}") }
    }

    /** Runs [block] when the picked device access (ADB, Shizuku or root) can run commands now; else says why not. */
    private suspend fun withShell(block: suspend () -> JSONObject): JSONObject {
        DeviceAccess.notReadyMessage()?.let { return error(it) }
        return block()
    }

    private fun packageArg(args: JSONObject): String {
        val pkg = args.getString("package").trim()
        require(Regex("^[A-Za-z0-9_.]+$").matches(pkg)) { "invalid package name \"$pkg\"" }
        return pkg
    }

    private fun screenSize(context: Context): Pair<Int, Int> {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        context.getSystemService(WindowManager::class.java).defaultDisplay.getRealMetrics(metrics)
        return metrics.widthPixels to metrics.heightPixels
    }

    private fun foreground(svc: AutomationAccessibilityService?, t: Target = MAIN): String {
        svc ?: return ""
        if (t.virtual) return "In front on the virtual screen: ${frontPackage(svc, t) ?: "nothing (no app open there)"}"
        val pkg = mainRoot(svc)?.packageName ?: svc.foregroundPackage
        return "In front: ${pkg ?: "unknown"}"
    }

    /**
     * The phone's own screen's active window. While the virtual screen runs, Android's "active window" can be on it
     * (the display used last), so then it's taken from display 0's windows.
     */
    private fun mainRoot(svc: AutomationAccessibilityService?): AccessibilityNodeInfo? {
        if (!VScreen.state.value.running || Build.VERSION.SDK_INT < Build.VERSION_CODES.R || svc == null) return svc?.rootInActiveWindow
        val windows = windowsOn(svc, Display.DEFAULT_DISPLAY)
        val w = windows.firstOrNull { it.isActive } ?: windows.firstOrNull { it.isFocused }
            ?: windows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }
        return w?.root ?: svc.rootInActiveWindow?.takeIf { it.window?.displayId == Display.DEFAULT_DISPLAY }
    }

    private fun frontPackage(svc: AutomationAccessibilityService?, t: Target): String? =
        if (!t.virtual) (mainRoot(svc)?.packageName?.toString() ?: svc?.foregroundPackage)
        else topAppRoot(svc, t.displayId)?.packageName?.toString() ?: svc?.foregroundPackage(t.displayId)

    /** Windows on [displayId], top first (Android 11+). */
    private fun windowsOn(svc: AutomationAccessibilityService?, displayId: Int): List<android.view.accessibility.AccessibilityWindowInfo> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || svc == null) return emptyList()
        return svc.windowsOnAllDisplays.get(displayId).orEmpty().sortedByDescending { it.layer }
    }

    /** The topmost app window's content on [displayId]. */
    private fun topAppRoot(svc: AutomationAccessibilityService?, displayId: Int): AccessibilityNodeInfo? {
        val windows = windowsOn(svc, displayId)
        return windows.firstOrNull { it.type == android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION }?.root
            ?: windows.firstNotNullOfOrNull { it.root }
    }

    /** Size of the targeted screen in its pixels. */
    private fun screenSize(context: Context, t: Target): Pair<Int, Int> {
        if (!t.virtual) return screenSize(context)
        val s = VScreen.state.value
        return s.logicalWidth to s.logicalHeight
    }

    /** A short pause after an action when there is no Accessibility service to wait for the screen to settle. */
    private suspend fun settle(svc: AutomationAccessibilityService?, t: Target = MAIN) {
        if (svc != null) svc.awaitIdle(displayId = t.displayId) else delay(150)
    }

    /** Quotes [value] for `/system/bin/sh`. */
    private fun shQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    /**
     * A swipe (or, with equal points, a touch held for [ms]) on the targeted screen: `input swipe` through ADB, Shizuku
     * or root when [shell] is set, else the Accessibility service's gesture. The virtual screen goes through its helper.
     */
    private suspend fun swipeOn(svc: AutomationAccessibilityService?, t: Target, x1: Float, y1: Float, x2: Float, y2: Float, ms: Long, shell: Boolean): Boolean {
        if (t.virtual) {
            runCatching { return VScreen.swipe(x1, y1, x2, y2, ms) }
            // helper gone: shell or accessibility can still touch that display
        }
        if (shell) {
            val display = if (t.virtual) "-d ${t.displayId} " else ""
            if (DeviceAccess.shell("input ${display}swipe ${x1.toInt()} ${y1.toInt()} ${x2.toInt()} ${y2.toInt()} $ms", 15).exitCode == 0) return true
        }
        if (svc != null) return svc.gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, ms, t.displayId)
        return false
    }

    private suspend fun status(context: Context, svc: AutomationAccessibilityService?): JSONObject {
        val (w, h) = screenSize(context)
        val access = DeviceAccess.describe()
        val shell = DeviceAccess.notReadyMessage() == null
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        return text(JSONObject().apply {
            put("android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("screen_px", "${w}x$h")
            put("screen_on", power.isInteractive)
            put("locked", keyguard.isKeyguardLocked)
            put("accessibility_service", svc != null)
            put("notification_listener", AutomationNotificationListenerService.instance != null)
            put("foreground_package", svc?.let { mainRoot(it)?.packageName ?: it.foregroundPackage } ?: JSONObject.NULL)
            put("foreground_activity", svc?.foregroundClass ?: JSONObject.NULL)
            put("screenshots", if (shell || canTakeScreenshots()) "yes" else "through ${DeviceAccess.mode.value.label} (Android 10 and older)")
            put("shell_access", access)
            put("screen_control", when {
                shell && svc != null -> "$access first, accessibility for reading"
                shell -> "$access (accessibility off)"
                svc != null -> "accessibility"
                else -> "none"
            })
            if (VScreen.isEnabled(context) && svc != null) put("virtual_screen", virtualStatus(svc))
        }.toString(2))
    }

    // ---------------- virtual screen ----------------

    private fun virtualStatus(svc: AutomationAccessibilityService): JSONObject = JSONObject().apply {
        val s = VScreen.state.value
        put("running", s.running)
        if (s.running) {
            put("display_id", s.displayId)
            put("size_px", "${s.logicalWidth}x${s.logicalHeight}")
            put("density_dpi", s.dpi)
            put("foreground_package", frontPackage(svc, Target(s.displayId)) ?: JSONObject.NULL)
            put("trusted", s.trusted)
            put("keyboard_hidden", s.imeHidden)
            put("through", "${s.mode?.label} (${if (s.helperUid == 0) "root" else "shell"})")
            put("idle_seconds", ((System.currentTimeMillis() - VScreen.lastUsedAt) / 1000).coerceAtLeast(0))
            put("user_watching", VScreen.previewVisible.value)
        } else s.message?.let { put("last_message", it) }
        if (Build.VERSION.SDK_INT < 34) put("note", "Android 11–13: the keyboard or focus may sometimes jump to the user's screen.")
    }

    private suspend fun virtualScreen(context: Context, svc: AutomationAccessibilityService, args: JSONObject): JSONObject {
        when (args.getString("action")) {
            "start" -> {
                val size = VScreen.Size.of(args.optString("size").lowercase())
                val s = VScreen.ensureRunning(context, size).getOrElse { return error(it.message ?: "The virtual screen couldn't start.") }
                VScreen.markUsed()
                return text(JSONObject().put("started", true).put("virtual_screen", virtualStatus(svc)).toString(2) +
                    if (size != null && s.width != VScreen.pixelsFor(context, size).first) "\n(It was already running at another size; stop it first to change the size.)" else "")
            }
            "stop" -> {
                if (!VScreen.state.value.running) return text("The virtual screen isn't running.")
                VScreen.stop()
                return text("Stopped. Apps that were on it are closed.")
            }
            "status" -> {
                val st = virtualStatus(svc)
                if (VScreen.state.value.running) runCatching {
                    val id = VScreen.state.value.displayId
                    st.put("apps", JSONArray(VScreen.tasks().filter { it.displayId == id }.map { JSONObject().put("package", it.pkg).put("task_id", it.taskId).put("activity", it.activity) }))
                }
                return text(st.toString(2))
            }
            "move_app" -> {
                val pkg = packageArg(args)
                val toMain = when (args.optString("to").lowercase()) {
                    "main" -> true
                    "virtual" -> false
                    else -> return error("Give to: virtual or main.")
                }
                if (!toMain && VScreen.isOwnPackage(pkg)) return error("AntiGem itself can't go onto the virtual screen.")
                val s = VScreen.ensureRunning(context).getOrElse { return error(it.message ?: "The virtual screen couldn't start.") }
                VScreen.markUsed()
                val target = if (toMain) Display.DEFAULT_DISPLAY else s.displayId
                val task = VScreen.tasks().firstOrNull { it.pkg == pkg && it.displayId != target }
                    ?: return error(if (VScreen.tasks().any { it.pkg == pkg }) "$pkg is already on the ${if (toMain) "main" else "virtual"} screen." else "$pkg isn't running. Open it with android_launch_app.")
                if (!VScreen.moveTask(task.taskId, target)) return error("Android didn't move $pkg.")
                delay(400)
                val now = VScreen.tasks().firstOrNull { it.taskId == task.taskId }
                if (now != null && now.displayId != target) return error("$pkg moved itself back: it refuses to run on the ${if (toMain) "main" else "virtual"} screen.")
                return text("Moved $pkg to the ${if (toMain) "user's main screen" else "virtual screen"}.")
            }
            else -> return error("Unknown action. Use start, stop, status or move_app.")
        }
    }

    /**
     * Starts [intent] (for [pkg], when known) on the virtual screen. When that app's task already runs on the user's
     * screen it is moved over first, so nothing flashes up in front of the user.
     */
    private suspend fun launchVirtual(svc: AutomationAccessibilityService, t: Target, intent: Intent, pkg: String?): JSONObject {
        if (VScreen.isOwnPackage(pkg)) return error("AntiGem itself can't be opened on the virtual screen.")
        val note = if (pkg != null && VScreen.pullOver(pkg)) " It was open on the user's screen and is now on the virtual screen." else ""
        val code = VScreen.launch(intent)
        if (code < 0) return error("Android refused to start it on the virtual screen (result $code).")
        // its window shows up in accessibility a moment after the start
        val end = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < end && (pkg == null || topAppRoot(svc, t.displayId)?.packageName?.toString() != pkg)) delay(150)
        svc.awaitIdle(400, 3_000, t.displayId)
        // it went to the user's screen: bring it over
        if (pkg != null && !VScreen.keepOnVirtual(pkg)) return error("$pkg refuses to run on the virtual screen and is now on the user's screen.")
        svc.awaitIdle(300, 2_000, t.displayId)
        return text("Opened ${pkg ?: "it"} on the virtual screen.$note ${foreground(svc, t)}")
    }

    enum class TypeResult { OK, NO_SERVICE, NOT_RUNNING, NO_FIELD, REFUSED }

    /** The preview's text box: puts [text] into the focused field on the virtual screen (it has no keyboard). */
    fun typeOnVirtual(text: String): TypeResult {
        val svc = AutomationAccessibilityService.instance ?: return TypeResult.NO_SERVICE
        val s = VScreen.state.value
        if (!s.running) return TypeResult.NOT_RUNNING
        val field = windowsOn(svc, s.displayId).firstNotNullOfOrNull { w -> w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
            ?.takeIf { it.isEditable } ?: return TypeResult.NO_FIELD
        val ok = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        })
        return if (ok) TypeResult.OK else TypeResult.REFUSED
    }

    // ---------------- device info ----------------

    private fun deviceInfo(context: Context, sections: String): JSONObject {
        val wanted = sections.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()
        fun want(name: String) = wanted.isEmpty() || name in wanted
        val gb = 1024.0 * 1024 * 1024
        fun gib(bytes: Long) = "%.2f GB".format(bytes / gb)
        val info = JSONObject()

        if (want("battery")) info.put("battery", JSONObject().apply {
            val intent = context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val bm = context.getSystemService(android.os.BatteryManager::class.java)
            val level = intent?.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100) ?: 100
            put("level_percent", if (level >= 0) level * 100 / scale.coerceAtLeast(1) else bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY))
            put("status", when (intent?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)) {
                android.os.BatteryManager.BATTERY_STATUS_CHARGING -> "charging"
                android.os.BatteryManager.BATTERY_STATUS_FULL -> "full"
                android.os.BatteryManager.BATTERY_STATUS_DISCHARGING -> "discharging"
                android.os.BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "not charging"
                else -> "unknown"
            })
            put("plugged", when (intent?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0)) {
                android.os.BatteryManager.BATTERY_PLUGGED_AC -> "AC"
                android.os.BatteryManager.BATTERY_PLUGGED_USB -> "USB"
                android.os.BatteryManager.BATTERY_PLUGGED_WIRELESS -> "wireless"
                0 -> "unplugged"
                else -> "other"
            })
            put("health", when (intent?.getIntExtra(android.os.BatteryManager.EXTRA_HEALTH, -1)) {
                android.os.BatteryManager.BATTERY_HEALTH_GOOD -> "good"
                android.os.BatteryManager.BATTERY_HEALTH_OVERHEAT -> "overheat"
                android.os.BatteryManager.BATTERY_HEALTH_DEAD -> "dead"
                android.os.BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "over voltage"
                android.os.BatteryManager.BATTERY_HEALTH_COLD -> "cold"
                android.os.BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "failure"
                else -> "unknown"
            })
            intent?.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)?.takeIf { it != Int.MIN_VALUE }?.let { put("temperature_c", it / 10.0) }
            intent?.getIntExtra(android.os.BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }?.let { put("voltage_mv", it) }
            intent?.getStringExtra(android.os.BatteryManager.EXTRA_TECHNOLOGY)?.let { put("technology", it) }
            bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CURRENT_NOW).takeIf { it != Int.MIN_VALUE && it != 0 }?.let { put("current_now_ua", it) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) bm.computeChargeTimeRemaining().takeIf { it > 0 }?.let { put("charge_time_remaining_min", it / 60_000) }
            put("power_save_mode", context.getSystemService(PowerManager::class.java).isPowerSaveMode)
        })

        if (want("device")) info.put("device", JSONObject().apply {
            put("manufacturer", Build.MANUFACTURER)
            put("brand", Build.BRAND)
            put("model", Build.MODEL)
            put("device", Build.DEVICE)
            put("product", Build.PRODUCT)
            put("hardware", Build.HARDWARE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) put("soc", "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
            put("android_version", Build.VERSION.RELEASE)
            put("api_level", Build.VERSION.SDK_INT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) put("security_patch", Build.VERSION.SECURITY_PATCH)
            put("build", Build.DISPLAY)
            put("fingerprint", Build.FINGERPRINT)
            put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            put("cpu_cores", Runtime.getRuntime().availableProcessors())
        })

        if (want("memory")) info.put("memory", JSONObject().apply {
            val mi = android.app.ActivityManager.MemoryInfo()
            context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(mi)
            put("ram_total", gib(mi.totalMem))
            put("ram_available", gib(mi.availMem))
            put("ram_used_percent", ((mi.totalMem - mi.availMem) * 100 / mi.totalMem.coerceAtLeast(1)).toInt())
            put("low_memory", mi.lowMemory)
        })

        if (want("storage")) info.put("storage", JSONObject().apply {
            fun stat(dir: java.io.File) = runCatching { android.os.StatFs(dir.path) }.getOrNull()?.let {
                JSONObject().put("total", gib(it.totalBytes)).put("free", gib(it.availableBytes))
                    .put("used_percent", ((it.totalBytes - it.availableBytes) * 100 / it.totalBytes.coerceAtLeast(1)).toInt())
            }
            stat(android.os.Environment.getDataDirectory())?.let { put("internal", it) }
            context.getExternalFilesDirs(null).drop(1).filterNotNull().forEachIndexed { i, dir -> stat(dir)?.let { put("sd_card_${i + 1}", it) } }
        })

        if (want("display")) info.put("display", JSONObject().apply {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            val display = context.getSystemService(WindowManager::class.java).defaultDisplay
            @Suppress("DEPRECATION")
            display.getRealMetrics(metrics)
            put("resolution_px", "${metrics.widthPixels}x${metrics.heightPixels}")
            put("density_dpi", metrics.densityDpi)
            put("refresh_rate_hz", display.refreshRate.toInt())
            put("rotation_degrees", display.rotation * 90)
            put("font_scale", context.resources.configuration.fontScale)
            put("dark_mode", (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES)
            runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrNull()?.let { put("brightness_0_255", it) }
            runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC }.getOrNull()?.let { put("auto_brightness", it) }
            runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) }.getOrNull()?.let { put("screen_timeout_s", it / 1000) }
            put("screen_on", context.getSystemService(PowerManager::class.java).isInteractive)
            put("locked", context.getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        })

        if (want("network")) info.put("network", JSONObject().apply {
            val cm = context.getSystemService(android.net.ConnectivityManager::class.java)
            val caps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) cm.getNetworkCapabilities(cm.activeNetwork) else null
            put("connected", caps != null)
            if (caps != null) {
                put("type", when {
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
                    caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "bluetooth"
                    else -> "other"
                })
                put("vpn", caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN))
                put("internet_validated", caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED))
                put("metered", cm.isActiveNetworkMetered)
                put("down_kbps", caps.linkDownstreamBandwidthKbps)
                put("up_kbps", caps.linkUpstreamBandwidthKbps)
            }
            put("ip_addresses", JSONArray(runCatching {
                java.net.NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                    .flatMap { nif -> nif.inetAddresses.toList().filter { !it.isLinkLocalAddress }.map { "${nif.name}: ${it.hostAddress}" } }
            }.getOrDefault(emptyList())))
            put("airplane_mode", Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1)
            put("wireless_debugging", Settings.Global.getInt(context.contentResolver, "adb_wifi_enabled", 0) == 1)
        })

        if (want("audio")) info.put("audio", JSONObject().apply {
            val am = context.getSystemService(android.media.AudioManager::class.java)
            put("ringer_mode", when (am.ringerMode) {
                android.media.AudioManager.RINGER_MODE_SILENT -> "silent"
                android.media.AudioManager.RINGER_MODE_VIBRATE -> "vibrate"
                else -> "normal"
            })
            listOf(
                "media" to android.media.AudioManager.STREAM_MUSIC, "ring" to android.media.AudioManager.STREAM_RING,
                "notification" to android.media.AudioManager.STREAM_NOTIFICATION, "alarm" to android.media.AudioManager.STREAM_ALARM,
                "call" to android.media.AudioManager.STREAM_VOICE_CALL
            ).forEach { (label, stream) -> put("${label}_volume", "${am.getStreamVolume(stream)}/${am.getStreamMaxVolume(stream)}") }
            put("music_playing", am.isMusicActive)
            put("headphones_connected", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                am.getDevices(android.media.AudioManager.GET_DEVICES_OUTPUTS).any {
                    it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == android.media.AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == android.media.AudioDeviceInfo.TYPE_USB_HEADSET
                } else am.isWiredHeadsetOn)
        })

        if (want("system")) info.put("system", JSONObject().apply {
            val nm = context.getSystemService(android.app.NotificationManager::class.java)
            put("do_not_disturb", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                nm.currentInterruptionFilter != android.app.NotificationManager.INTERRUPTION_FILTER_ALL else false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                put("location_enabled", context.getSystemService(android.location.LocationManager::class.java).isLocationEnabled)
            put("developer_options", Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1)
            put("locale", java.util.Locale.getDefault().toLanguageTag())
            put("time_zone", java.util.TimeZone.getDefault().id)
            put("local_time", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US).format(java.util.Date()))
            put("uptime", android.os.SystemClock.elapsedRealtime().let { "%dd %02dh %02dm".format(it / 86_400_000, it / 3_600_000 % 24, it / 60_000 % 60) })
            put("shell_access", DeviceAccess.describe())
        })

        if (info.length() == 0) info.put("error", "No known sections in \"$sections\". Use battery, device, memory, storage, display, network, audio, system.")
        return info
    }

    // ---------------- UI tree ----------------

    private suspend fun uiTree(svc: AutomationAccessibilityService, filter: String?, allWindows: Boolean, max: Int, t: Target = MAIN): String {
        elements.clear()
        shellElements.clear()
        shellScroll.clear()
        elementDisplay.clear()
        val roots = if (t.virtual) {
            var windows = windowsOn(svc, t.displayId)
            // a window that just opened is reported a moment later; skip waiting if no task is running on the virtual display
            if (windows.isEmpty() && VScreen.tasks().any { it.displayId == t.displayId }) {
                repeat(8) { if (windows.isEmpty()) { Thread.sleep(150); windows = windowsOn(svc, t.displayId) } }
            }
            if (allWindows) windows.mapNotNull { w -> w.root?.let { "${w.title ?: it.packageName} (${windowType(w.type)})" to it } }
            else listOfNotNull(topAppRoot(svc, t.displayId)?.let { "${it.packageName}" to it })
        } else if (allWindows) svc.windows.mapNotNull { w -> w.root?.let { "${w.title ?: it.packageName} (${windowType(w.type)})" to it } }
        else listOfNotNull(mainRoot(svc)?.let { "${it.packageName}" to it })
        if (roots.isEmpty()) return if (t.virtual) "Nothing on the virtual screen yet: open an app with android_launch_app. (If one is open, its content isn't readable: try android_screenshot.)"
            else "No window content available (the screen may be off, or showing a secure lock screen)."
        val out = StringBuilder()
        var count = 0
        var truncated = false
        val rect = Rect()

        fun walk(node: AccessibilityNodeInfo, depth: Int) {
            if (!node.isVisibleToUser) return
            val label = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) node.hintText?.toString()?.trim().orEmpty() else ""
            val resId = node.viewIdResourceName?.substringAfter(":id/").orEmpty()
            val actionable = node.isClickable || node.isLongClickable || node.isEditable || node.isScrollable || node.isCheckable
            val matches = filter == null || listOf(label, desc, hint, resId).any { it.contains(filter, ignoreCase = true) }
            var childDepth = depth
            if ((actionable || label.isNotEmpty() || desc.isNotEmpty()) && matches) {
                if (count >= max) { truncated = true; return }
                val id = "e${++count}"
                elements[id] = node
                elementDisplay[id] = t.displayId
                node.getBoundsInScreen(rect)
                out.append("  ".repeat(depth)).append('[').append(id).append("] ").append(node.className?.toString()?.substringAfterLast('.') ?: "View")
                if (label.isNotEmpty()) out.append(" \"").append(label.take(120).replace('\n', ' ')).append('"')
                if (desc.isNotEmpty() && desc != label) out.append(" desc=\"").append(desc.take(120).replace('\n', ' ')).append('"')
                if (hint.isNotEmpty() && hint != label) out.append(" hint=\"").append(hint.take(60)).append('"')
                if (resId.isNotEmpty()) out.append(" id=").append(resId)
                out.append(" @").append(rect.centerX()).append(',').append(rect.centerY())
                out.append(" [").append(rect.left).append(',').append(rect.top).append(',').append(rect.right).append(',').append(rect.bottom).append(']')
                val flags = buildList {
                    if (node.isClickable) add("clickable")
                    if (node.isLongClickable) add("long-clickable")
                    if (node.isEditable) add("editable")
                    if (node.isScrollable) add("scrollable")
                    if (node.isCheckable) add(if (node.isChecked) "checked" else "unchecked")
                    if (node.isSelected) add("selected")
                    if (node.isFocused) add("focused")
                    if (!node.isEnabled) add("disabled")
                    if (node.isPassword) add("password")
                }
                if (flags.isNotEmpty()) out.append(' ').append(flags.joinToString(","))
                out.append('\n')
                if (filter == null) childDepth = depth + 1
            }
            for (i in 0 until node.childCount) {
                if (truncated) return
                node.getChild(i)?.let { walk(it, childDepth) }
            }
        }

        if (t.virtual) out.append("Virtual screen ").append(screenSizeText()).append('\n')
        roots.forEach { (title, root) ->
            out.append("Window: ").append(title).append('\n')
            walk(root, 1)
        }
        if (count == 0) out.append(if (filter != null) "No elements match \"$filter\".\n" else "No readable elements; try android_screenshot.\n")
        if (truncated) out.append("…more elements not shown; use filter or max_elements.\n")
        return out.toString()
    }

    private fun screenSizeText(): String = VScreen.state.value.let { "${it.logicalWidth}x${it.logicalHeight} px" }

    /** The UI tree: through the Accessibility service when it runs, else through `uiautomator dump` (shell). */
    private suspend fun tree(svc: AutomationAccessibilityService?, filter: String?, allWindows: Boolean, max: Int, t: Target = MAIN): String =
        if (svc != null) uiTree(svc, filter, allWindows, max, t) else shellTree(filter, max, t)

    /** The raw XML of the phone's screen through `uiautomator dump`, or null when shell can't read it (or for the virtual screen). */
    private suspend fun shellDumpXml(t: Target): String? {
        if (t.virtual) return null // uiautomator dump reads the main display only
        val file = "/data/local/tmp/antigem-ui.xml"
        val res = DeviceAccess.shell("uiautomator dump $file >/dev/null 2>&1 && cat $file; rm -f $file", 30)
        val xml = res.output
        return if (xml.contains("<hierarchy")) xml.substring(xml.indexOf('<')) else null
    }

    /** The UI tree through `uiautomator dump`, for when the Accessibility service is off. */
    private suspend fun shellTree(filter: String?, max: Int, t: Target): String {
        val xml = shellDumpXml(t)
        if (xml == null) {
            // no tree: old ids must not tap stale spots
            elements.clear()
            shellElements.clear()
            shellScroll.clear()
            elementDisplay.clear()
            return "The screen couldn't be read through shell (uiautomator dump failed: the screen may be off, locked or showing a secure window)."
        }
        return parseUiAutomatorXml(xml, filter, max, t)
    }

    private fun parseBounds(value: String?): Rect? {
        val match = Regex("\\[(-?\\d+),(-?\\d+)]\\[(-?\\d+),(-?\\d+)]").find(value ?: return null) ?: return null
        val (l, t, r, b) = match.destructured
        return Rect(l.toInt(), t.toInt(), r.toInt(), b.toInt())
    }

    /**
     * Lists a `uiautomator dump` in the same shape as [uiTree] and keeps its ids, bounds and nearest scrollable, so tap,
     * type and scroll work by element id without the Accessibility service.
     */
    private fun parseUiAutomatorXml(xml: String, filter: String?, max: Int, t: Target): String {
        elements.clear()
        shellElements.clear()
        shellScroll.clear()
        elementDisplay.clear()
        val out = StringBuilder()
        var count = 0
        var truncated = false
        val parser = android.util.Xml.newPullParser()
        try {
            parser.setInput(StringReader(xml))
        } catch (e: Exception) {
            return "Couldn't read the UI tree: ${e.message ?: e.javaClass.simpleName}"
        }
        var depth = 0
        val scrolls = ArrayDeque<Rect?>()
        var event: Int
        while (true) {
            event = try { parser.next() } catch (e: Exception) { break }
            if (event == XmlPullParser.END_DOCUMENT) break
            if (event == XmlPullParser.START_TAG) {
                if (parser.name != "node") continue
                depth++
                val label = parser.getAttributeValue(null, "text")?.trim().orEmpty()
                val desc = parser.getAttributeValue(null, "content-desc")?.trim().orEmpty()
                val hint = parser.getAttributeValue(null, "hint")?.trim().orEmpty()
                val className = parser.getAttributeValue(null, "class").orEmpty()
                val resId = parser.getAttributeValue(null, "resource-id")?.substringAfter(":id/").orEmpty()
                val clickable = parser.getAttributeValue(null, "clickable") == "true"
                val longClickable = parser.getAttributeValue(null, "long-clickable") == "true"
                val editable = className.endsWith("EditText")
                val scrollable = parser.getAttributeValue(null, "scrollable") == "true"
                val checkable = parser.getAttributeValue(null, "checkable") == "true"
                val checked = parser.getAttributeValue(null, "checked") == "true"
                val selected = parser.getAttributeValue(null, "selected") == "true"
                val focused = parser.getAttributeValue(null, "focused") == "true"
                val enabled = parser.getAttributeValue(null, "enabled") != "false"
                val password = parser.getAttributeValue(null, "password") == "true"
                val bounds = parseBounds(parser.getAttributeValue(null, "bounds"))
                val nearestScroll = if (scrollable && bounds != null) Rect(bounds) else scrolls.lastOrNull()
                scrolls.addLast(nearestScroll)
                val matches = filter == null || listOf(label, desc, hint, resId).any { it.contains(filter, true) }
                val actionable = clickable || longClickable || scrollable || checkable || editable
                if (bounds != null && (actionable || label.isNotEmpty() || desc.isNotEmpty()) && matches) {
                    if (count >= max) truncated = true else {
                        val id = "e${++count}"
                        shellElements[id] = Rect(bounds)
                        nearestScroll?.let { shellScroll[id] = Rect(it) }
                        elementDisplay[id] = t.displayId
                        out.append("  ".repeat(depth)).append('[').append(id).append("] ")
                            .append(className.substringAfterLast('.').ifEmpty { "View" })
                        if (label.isNotEmpty()) out.append(" \"").append(label.take(120).replace('\n', ' ')).append('"')
                        if (desc.isNotEmpty() && desc != label) out.append(" desc=\"").append(desc.take(120).replace('\n', ' ')).append('"')
                        if (hint.isNotEmpty() && hint != label) out.append(" hint=\"").append(hint.take(60)).append('"')
                        if (resId.isNotEmpty()) out.append(" id=").append(resId)
                        out.append(" @").append(bounds.centerX()).append(',').append(bounds.centerY())
                        out.append(" [").append(bounds.left).append(',').append(bounds.top).append(',').append(bounds.right).append(',').append(bounds.bottom).append(']')
                        val flags = buildList {
                            if (clickable) add("clickable")
                            if (longClickable) add("long-clickable")
                            if (editable) add("editable")
                            if (scrollable) add("scrollable")
                            if (checkable) add(if (checked) "checked" else "unchecked")
                            if (selected) add("selected")
                            if (focused) add("focused")
                            if (!enabled) add("disabled")
                            if (password) add("password")
                        }
                        if (flags.isNotEmpty()) out.append(' ').append(flags.joinToString(","))
                        out.append('\n')
                    }
                }
            } else if (event == XmlPullParser.END_TAG && parser.name == "node") {
                depth--
                if (scrolls.isNotEmpty()) scrolls.removeLast()
            }
        }
        out.insert(0, "Window: shell (uiautomator dump)\n")
        if (count == 0) out.append(if (filter != null) "No elements match \"$filter\".\n" else "No readable elements; try android_screenshot.\n")
        if (truncated) out.append("…more elements not shown; use filter or max_elements.\n")
        return out.toString()
    }

    private fun windowType(type: Int) = when (type) {
        android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION -> "app"
        android.view.accessibility.AccessibilityWindowInfo.TYPE_INPUT_METHOD -> "keyboard"
        android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM -> "system"
        android.view.accessibility.AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER -> "divider"
        else -> "other"
    }

    private fun element(args: JSONObject): Pair<String?, AccessibilityNodeInfo?> {
        val id = args.optString("element_id").trim().ifBlank { null } ?: return null to null
        return id to elements[id]?.takeIf { it.refresh() }
    }

    // ---------------- actions ----------------

    private suspend fun tapAt(svc: AutomationAccessibilityService?, x: Float, y: Float, long: Boolean, t: Target = MAIN, shell: Boolean = false): Boolean =
        if (t.virtual) swipeOn(svc, t, x, y, x, y, if (long) 700 else 50, shell)
        else if (shell) {
            val cmd = if (long) "input swipe ${x.toInt()} ${y.toInt()} ${x.toInt()} ${y.toInt()} 700"
                else "input tap ${x.toInt()} ${y.toInt()}"
            DeviceAccess.shell(cmd, 15).exitCode == 0 || svc?.gesture(Path().apply { moveTo(x, y) }, if (long) 700 else 60) == true
        } else svc?.gesture(Path().apply { moveTo(x, y) }, if (long) 700 else 60) == true

    /** The bounds of element [id] from the latest tree, read either through Accessibility or through shell. */
    private fun elementBounds(id: String): Rect? =
        elements[id]?.takeIf { it.refresh() }?.let { node -> Rect().also { node.getBoundsInScreen(it) } } ?: shellElements[id]

    private suspend fun tap(svc: AutomationAccessibilityService?, args: JSONObject, t: Target, shell: Boolean): JSONObject {
        val long = args.optBoolean("long_press")
        val (id, node) = element(args)
        val what: String
        if (id != null) {
            val on = Target(elementDisplay[id] ?: t.displayId)
            val clickable = node?.let { n -> generateSequence(n) { it.parent }.firstOrNull { if (long) it.isLongClickable else it.isClickable } }
            // shell first: a real touch on the middle of the element (the nearest clickable one)
            if (shell || node == null) {
                val bounds = clickable?.let { Rect().also { r -> it.getBoundsInScreen(r) } } ?: elementBounds(id) ?: return staleElement(id)
                if (!tapAt(svc, bounds.exactCenterX(), bounds.exactCenterY(), long, on, shell)) return error("Couldn't tap $id (the screen may be off or locked).")
            } else {
                val action = if (long) AccessibilityNodeInfo.ACTION_LONG_CLICK else AccessibilityNodeInfo.ACTION_CLICK
                if (clickable?.performAction(action) != true) {
                    // not clickable through accessibility (custom views, games): touch its center instead
                    val bounds = Rect().also { node.getBoundsInScreen(it) }
                    if (!tapAt(svc, bounds.exactCenterX(), bounds.exactCenterY(), long, on, shell)) return error("Couldn't tap $id (the screen may be off or locked).")
                }
            }
            what = id
        } else {
            if (!args.has("x") || !args.has("y")) return error("Give element_id, or x and y.")
            val x = args.getDouble("x").toFloat()
            val y = args.getDouble("y").toFloat()
            if (!tapAt(svc, x, y, long, t, shell)) return error("The tap was cancelled (the screen may be off or locked).")
            what = "${x.toInt()},${y.toInt()}"
        }
        settle(svc, t)
        return text("${if (long) "Long-pressed" else "Tapped"} $what. ${foreground(svc, t)}")
    }

    private fun focusField(svc: AutomationAccessibilityService?, t: Target): AccessibilityNodeInfo? =
        if (svc == null) null
        else if (t.virtual) windowsOn(svc, t.displayId).firstNotNullOfOrNull { w -> w.root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) }
        else mainRoot(svc)?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

    private suspend fun typeText(svc: AutomationAccessibilityService?, args: JSONObject, t: Target, shell: Boolean): JSONObject {
        val (id, node) = element(args)
        if (id != null && node == null && shellElements[id] == null) return staleElement(id)
        if (node != null && !node.isEditable) return error("$id is not a text field.")
        val text = args.getString("text")
        val append = args.optBoolean("append")
        val submit = args.optBoolean("submit")
        // shell first: `input text` types into the focused field, and can only send plain ASCII
        if (shell && !t.virtual && text.isNotEmpty() && text.all { it.code in 0x20..0x7e }) {
            if (id == null && svc != null && focusField(svc, t)?.isEditable != true) return error("No text field is focused. Tap one first, or pass its element_id.")
            if (id != null) {
                node?.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                if (node == null || !node.isFocused) {
                    val bounds = node?.let { n -> Rect().also { n.getBoundsInScreen(it) } } ?: shellElements[id] ?: return staleElement(id)
                    tapAt(svc, bounds.exactCenterX(), bounds.exactCenterY(), false, Target(elementDisplay[id] ?: t.displayId), shell)
                }
            }
            if (!append && svc != null) {
                // `input text` adds at the cursor: empty the field first
                val field = node ?: focusField(svc, t)
                if (field != null && field.isEditable) field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "")
                })
            } else if (append) {
                // append at the end of the text, like the accessibility path does
                DeviceAccess.shell("input keyevent 123", 10) // KEYCODE_MOVE_END
            }
            val res = DeviceAccess.shell("input text ${shQuote(text.replace(" ", "%s"))}", 20)
            if (res.exitCode != 0) return error("Typing through shell failed: ${res.output.trim().ifBlank { "input text failed" }}")
            var note = if (!append && svc == null) " (added: without the Accessibility service the old text can't be cleared first)" else ""
            if (submit) note += if (DeviceAccess.shell("input keyevent 66", 15).exitCode == 0) " Submitted." else " Couldn't press enter; tap the send/search button instead."
            settle(svc, t)
            return text("Typed.$note ${foreground(svc, t)}")
        }
        val s = svc ?: return error("Typing \"$text\" needs the Accessibility service: shell `input text` can only send plain ASCII.")
        val target = node ?: focusField(s, t)
            ?: return error("No text field is focused. Tap one first, or pass its element_id.")
        if (!target.isEditable) return error("${id ?: "The focused element"} is not a text field.")
        val showingHint = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && target.isShowingHintText
        val existing = if (append && !showingHint) target.text?.toString().orEmpty() else ""
        target.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, existing + text)
        })
        if (!ok) return error("The field didn't accept text. Try tapping it first, or android_adb_shell with `input text`.")
        var note = ""
        if (submit) {
            val submitted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                target.performAction(AccessibilityAction.ACTION_IME_ENTER.id)
            note = when {
                submitted -> " Submitted."
                t.virtual -> if (runCatching { VScreen.key(KeyEvent.KEYCODE_ENTER) }.getOrDefault(false)) " Pressed enter." else " Couldn't press enter; tap the send/search button instead."
                shell && DeviceAccess.shell("input keyevent 66", 15).exitCode == 0 -> " Pressed enter."
                else -> " Couldn't press enter (needs Android 11+ or shell access: ADB, Shizuku or root); tap the send/search button instead."
            }
        }
        settle(svc, t)
        return text("Typed.$note ${foreground(svc, t)}")
    }

    /** The start and end points of a swipe inside [bounds] that scrolls its content [direction]. */
    private fun scrollPoints(bounds: Rect, direction: String, d: Float): FloatArray {
        val h = bounds.height() * d / 2
        val w = bounds.width() * d / 2
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        return when (direction) {
            "down" -> floatArrayOf(cx, cy + h, cx, cy - h)
            "up" -> floatArrayOf(cx, cy - h, cx, cy + h)
            "right" -> floatArrayOf(cx + w, cy, cx - w, cy)
            else -> floatArrayOf(cx - w, cy, cx + w, cy)
        }
    }

    private suspend fun scroll(context: Context, svc: AutomationAccessibilityService?, args: JSONObject, t: Target, shell: Boolean): JSONObject {
        val direction = args.getString("direction").lowercase()
        val distance = args.optDouble("distance", 0.5).coerceIn(0.1, 0.9).toFloat()
        val (id, node) = element(args)
        if (id != null) {
            val on = Target(elementDisplay[id] ?: t.displayId)
            val scrollable = node?.let { n -> generateSequence(n) { it.parent }.firstOrNull { it.isScrollable } }
            val bounds = scrollable?.let { Rect().also { r -> it.getBoundsInScreen(r) } } ?: shellScroll[id]
            if (bounds == null) {
                if (node == null && shellElements[id] == null) return staleElement(id)
                return error("$id isn't inside anything scrollable. Omit element_id to swipe instead.")
            }
            if (shell || svc == null) {
                // shell first: swipe inside the scrollable like a finger would
                val p = scrollPoints(bounds, direction, distance)
                if (!swipeOn(svc, on, p[0], p[1], p[2], p[3], 350, shell)) return error("The scroll was cancelled (the screen may be off or locked).")
                settle(svc, on)
                return text("Scrolled $direction.")
            }
            node ?: return staleElement(id)
            val s = scrollable ?: return error("$id isn't inside anything scrollable. Omit element_id to swipe instead.")
            val specific = when (direction) {
                "up" -> AccessibilityAction.ACTION_SCROLL_UP
                "down" -> AccessibilityAction.ACTION_SCROLL_DOWN
                "left" -> AccessibilityAction.ACTION_SCROLL_LEFT
                else -> AccessibilityAction.ACTION_SCROLL_RIGHT
            }
            val generic = if (direction == "down" || direction == "right") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            val ok = s.performAction(specific.id) || s.performAction(generic)
            settle(svc, on)
            return if (ok) text("Scrolled $direction.") else error("It can't scroll $direction any further.")
        }
        val (w, h) = screenSize(context, t)
        val cx = w / 2f
        val cy = h / 2f
        // Swipe opposite to the direction of travel: to see content below, the finger moves up
        val (dx, dy) = when (direction) {
            "down" -> 0f to -h * distance / 2
            "up" -> 0f to h * distance / 2
            "right" -> -w * distance / 2 to 0f
            else -> w * distance / 2 to 0f
        }
        if (!swipeOn(svc, t, cx - dx, cy - dy, cx + dx, cy + dy, 350, shell)) return error("The swipe was cancelled (the screen may be off or locked).")
        settle(svc, t)
        return text("Scrolled $direction.")
    }

    private suspend fun globalAction(svc: AutomationAccessibilityService?, action: String, t: Target, shell: Boolean): JSONObject {
        if (t.virtual) when (action) {
            "back" -> {
                if (!VScreen.key(KeyEvent.KEYCODE_BACK)) return error("Back didn't reach the virtual screen.")
                settle(svc, t)
                return text("Done: back on the virtual screen. ${foreground(svc, t)}")
            }
            "home" -> return error("The virtual screen has no home screen; open another app with android_launch_app, or close everything with android_virtual_screen stop.")
        }
        // shell first: the keys and the status bar commands do the same as the global actions
        if (shell && !t.virtual) {
            val cmd = when (action) {
                "back" -> "input keyevent 4"
                "home" -> "input keyevent 3"
                "recents" -> "input keyevent 187"
                "notifications" -> "cmd statusbar expand-notifications"
                "quick_settings" -> "cmd statusbar expand-settings"
                "lock_screen" -> "input keyevent 223" // KEYCODE_SLEEP: screen off and locked
                else -> null
            }
            if (cmd != null && DeviceAccess.shell(cmd, 15).exitCode == 0) {
                settle(svc, t)
                return text("Done: $action. ${foreground(svc, t)}")
            }
        }
        val s = svc ?: return error("$action needs shell access (ADB, Shizuku or root) or the Accessibility service.")
        val code = when (action) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "power_dialog" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
            "split_screen" -> AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
            "lock_screen" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
                else return error("lock_screen needs Android 9+")
            else -> return error("Unknown action $action")
        }
        if (!s.performGlobalAction(code)) return error("Android refused $action.")
        s.awaitIdle()
        return text("Done: $action${if (t.virtual) " (always on the user's main screen)" else ""}. ${foreground(s)}")
    }

    private fun launchableApps(context: Context): List<Pair<String, String>> {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        return pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
    }

    private fun listApps(context: Context, filter: String): JSONObject {
        val apps = launchableApps(context).filter { filter.isBlank() || it.first.contains(filter, true) || it.second.contains(filter, true) }
        if (apps.isEmpty()) return text("No apps match \"$filter\".")
        return text(apps.take(500).joinToString("\n") { "${it.first} — ${it.second}" })
    }

    private fun startActivityBestEffort(context: Context, intent: Intent) {
        val starter: Context = AutomationAccessibilityService.instance ?: context
        starter.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun launchApp(context: Context, args: JSONObject, t: Target = MAIN): JSONObject {
        val name = args.optString("name").trim()
        val pkg = args.optString("package").trim()
            .ifBlank { args.optString("package_name").trim() }
            .ifBlank {
                if (name.isBlank()) return error("Give package or name.")
                val apps = launchableApps(context)
                (apps.firstOrNull { it.first.equals(name, true) } ?: apps.firstOrNull { it.first.contains(name, true) })?.second
                    ?: return error("No app called \"$name\". Use android_list_apps to see what's installed.")
            }
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return error("$pkg isn't installed or can't be opened.")
        if (t.virtual) {
            val opts = android.app.ActivityOptions.makeBasic().setLaunchDisplayId(t.displayId).toBundle()
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), opts)
            return text("Opened $pkg on the virtual screen.")
        }
        startActivityBestEffort(context, intent)
        return text("Opened $pkg.")
    }

    private fun openIntent(context: Context, args: JSONObject, t: Target = MAIN): JSONObject {
        val intent = Intent(args.optString("action").ifBlank { Intent.ACTION_VIEW })
        args.optString("uri").ifBlank { args.optString("url") }.ifBlank { null }?.let { intent.data = Uri.parse(it) }
        args.optString("package").ifBlank { args.optString("package_name") }.ifBlank { null }?.let { intent.setPackage(it) }
        if (intent.action == Intent.ACTION_VIEW && intent.data == null) return error("ACTION_VIEW needs a uri.")
        return try {
            startActivityBestEffort(context, intent)
            text("Started.")
        } catch (e: android.content.ActivityNotFoundException) {
            error("No app can handle that intent.")
        }
    }

    private suspend fun launchApp(context: Context, svc: AutomationAccessibilityService?, args: JSONObject, t: Target, shell: Boolean): JSONObject {
        val name = args.optString("name").trim()
        val pkg = args.optString("package").trim().ifBlank {
            if (name.isBlank()) return error("Give package or name.")
            val apps = launchableApps(context)
            (apps.firstOrNull { it.first.equals(name, true) } ?: apps.firstOrNull { it.first.contains(name, true) })?.second
                ?: return error("No app called \"$name\". Use android_list_apps to see what's installed.")
        }
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return error("$pkg isn't installed or can't be opened.")
        if (t.virtual) return launchVirtual(svc ?: return error("The virtual screen needs the Accessibility service."), t, intent, pkg)
        if (shell) {
            // shell first: `am start` opens it even when Android blocks background activity starts
            val component = intent.component?.flattenToShortString()
            val cmd = if (component != null) "am start -W -n $component" else "monkey -p $pkg -c android.intent.category.LAUNCHER 1"
            val res = DeviceAccess.shell(cmd, 30)
            if (res.exitCode != 0 || res.output.contains("Error")) return error(res.output.trim().ifBlank { "am start failed" })
            delay(200)
            return text("Opened $pkg. ${foreground(svc)}")
        }
        val s = svc ?: return error("Opening an app needs shell access (ADB, Shizuku or root) or the Accessibility service.")
        // Started from the accessibility service, which Android lets open activities from the background
        s.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        s.awaitIdle(500, 4_000)
        return text("Opened $pkg. ${foreground(s)}")
    }

    private suspend fun openIntent(context: Context, svc: AutomationAccessibilityService?, args: JSONObject, t: Target, shell: Boolean): JSONObject {
        val intent = Intent(args.optString("action").ifBlank { Intent.ACTION_VIEW })
        args.optString("uri").ifBlank { args.optString("url") }.ifBlank { null }?.let { intent.data = Uri.parse(it) }
        args.optString("package").ifBlank { args.optString("package_name") }.ifBlank { null }?.let { intent.setPackage(it) }
        if (intent.action == Intent.ACTION_VIEW && intent.data == null) return error("ACTION_VIEW needs a uri.")
        if (t.virtual) {
            @Suppress("DEPRECATION")
            val resolved = context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName?.takeIf { it != "android" }
            if (resolved == null && context.packageManager.queryIntentActivities(intent, 0).isEmpty()) return error("No app can handle that intent.")
            return launchVirtual(svc ?: return error("The virtual screen needs the Accessibility service."), t, intent, intent.`package` ?: resolved)
        }
        if (shell) {
            // shell first: `am start` starts it even when Android blocks background activity starts
            val cmd = buildString {
                append("am start -W")
                append(" -a ").append(shQuote(intent.action ?: Intent.ACTION_VIEW))
                intent.data?.let { append(" -d ").append(shQuote(it.toString())) }
                intent.`package`?.let { append(" -p ").append(shQuote(it)) }
            }
            val res = DeviceAccess.shell(cmd, 30)
            if (res.exitCode != 0 || res.output.contains("Error")) return error(res.output.trim().ifBlank { "am start failed" })
            delay(200)
            return text("Started. ${foreground(svc)}")
        }
        svc ?: return error("Starting an intent needs shell access (ADB, Shizuku or root) or the Accessibility service.")
        return try {
            startActivityBestEffort(context, intent)
            text("Started.")
        } catch (e: android.content.ActivityNotFoundException) {
            error("No app can handle that intent.")
        }
    }

    private fun xmlText(value: String): String =
        value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private suspend fun waitFor(context: Context, svc: AutomationAccessibilityService?, args: JSONObject, t: Target, shell: Boolean): JSONObject {
        val timeout = args.optLong("timeout_ms", 5_000).coerceIn(100, 30_000)
        val wanted = args.optString("text").ifBlank { null }
        if (wanted == null) {
            if (svc != null) svc.awaitIdle(500, timeout, t.displayId) else delay(timeout.coerceAtMost(1_500))
            return text("The screen is idle. ${foreground(svc, t)}")
        }
        val gone = args.optBoolean("gone")
        val end = System.currentTimeMillis() + timeout
        while (System.currentTimeMillis() < end) {
            val xml = if (svc == null) shellDumpXml(t) else null
            val found = if (svc != null) {
                val roots = if (t.virtual) windowsOn(svc, t.displayId).mapNotNull { it.root }
                    else svc.windows.mapNotNull { it.root }.ifEmpty { listOfNotNull(svc.rootInActiveWindow) }
                roots.any { root -> root.findAccessibilityNodeInfosByText(wanted).any { it.isVisibleToUser } }
            } else {
                xml != null && xml.contains(xmlText(wanted))
            }
            if (found != gone) {
                // the new tree's ids are usable right away (shell trees only)
                if (xml != null) parseUiAutomatorXml(xml, null, 300, t)
                return text(if (gone) "\"$wanted\" is gone." else "\"$wanted\" is on screen.")
            }
            delay(300)
        }
        return error("Timed out after ${timeout}ms: \"$wanted\" ${if (gone) "is still on screen" else "never appeared"}.")
    }

    /** Keys that belong to the phone, not to a screen: they keep going through the main path. */
    private val phoneKeys = Regex("^(VOLUME_.*|POWER|SLEEP|WAKEUP|MEDIA_.*|CAMERA|BRIGHTNESS_.*|MUTE|HEADSETHOOK|CALL|ENDCALL|NOTIFICATION|APP_SWITCH|ASSIST|VOICE_ASSIST|SOFT_SLEEP)$")

    private suspend fun pressKey(context: Context, svc: AutomationAccessibilityService?, key: String, t: Target = MAIN, shell: Boolean): JSONObject {
        val name = key.trim().uppercase().removePrefix("KEYCODE_")
        if (!Regex("^[A-Z0-9_]+$").matches(name)) return error("Invalid key \"$key\".")
        // Fast-path media keys in-process via AudioManager (avoids ~2s Shizuku input keyevent + settle)
        val mediaCode = when (name) {
            "MEDIA_PLAY_PAUSE", "85" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "MEDIA_PLAY", "126" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "MEDIA_PAUSE", "127" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "MEDIA_NEXT", "87" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "MEDIA_PREVIOUS", "88" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "MEDIA_STOP", "86" -> KeyEvent.KEYCODE_MEDIA_STOP
            "MEDIA_REWIND", "89" -> KeyEvent.KEYCODE_MEDIA_REWIND
            "MEDIA_FAST_FORWARD", "90" -> KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
            else -> null
        }
        if (mediaCode != null) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, mediaCode))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, mediaCode))
            return text("Pressed $name. ${foreground(svc)}".trim())
        }
        if (t.virtual) {
            val code = name.toIntOrNull() ?: KeyEvent.keyCodeFromString("KEYCODE_$name")
            if (code == KeyEvent.KEYCODE_UNKNOWN) return error("Unknown key \"$key\".")
            if (code == KeyEvent.KEYCODE_HOME) return error("The virtual screen has no home screen; open another app with android_launch_app.")
            if (!phoneKeys.matches(KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_"))) {
                if (!VScreen.key(code)) return error("$name didn't reach the virtual screen.")
                settle(svc, t)
                return text("Pressed $name on the virtual screen. ${foreground(svc, t)}")
            }
            // a phone key: the main path below
        }
        if (!shell) {
            val s = svc ?: return error("Pressing $name needs shell access (ADB, Shizuku or root) or the Accessibility service for BACK/HOME/APP_SWITCH.")
            val global = when (name) {
                "BACK", "4" -> AccessibilityService.GLOBAL_ACTION_BACK
                "HOME", "3" -> AccessibilityService.GLOBAL_ACTION_HOME
                "APP_SWITCH", "187" -> AccessibilityService.GLOBAL_ACTION_RECENTS
                else -> return error("Pressing $name needs shell access. ${DeviceAccess.notReadyMessage()}")
            }
            s.performGlobalAction(global)
            settle(s)
            return text("Pressed $name. ${foreground(s)}".trim())
        }
        val code = if (name.all(Char::isDigit)) name else "KEYCODE_$name"
        val result = DeviceAccess.shell("input keyevent $code", 15)
        if (result.exitCode != 0) return error(result.output.ifBlank { "input keyevent failed" })
        if (name !in setOf("VOLUME_UP", "VOLUME_DOWN", "VOLUME_MUTE", "MUTE", "24", "25", "164", "91")) {
            settle(svc)
        }
        return text("Pressed $name. ${foreground(svc)}".trim())
    }

    private suspend fun uninstall(context: Context, args: JSONObject): JSONObject {
        val pkg = packageArg(args)
        if (pkg == context.packageName) return error("Refusing to uninstall AntiGem itself.")
        if (DeviceAccess.notReadyMessage() == null) {
            val keep = if (args.optBoolean("keep_data")) "-k " else ""
            val out = DeviceAccess.shell("pm uninstall $keep$pkg", 60).output.trim()
            return if (out.contains("Success")) text("Uninstalled $pkg.") else error(out.ifBlank { "pm uninstall failed" })
        }
        @Suppress("DEPRECATION")
        startActivityBestEffort(context, Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")))
        AutomationAccessibilityService.instance?.awaitIdle(500, 3_000)
        return text("There's no shell access (ADB, Shizuku or root), so Android's uninstall dialog is open for $pkg. Read the UI tree and tap OK/Uninstall to confirm.")
    }

    // ---------------- screenshot ----------------

    private suspend fun screenshot(context: Context, svc: AutomationAccessibilityService?, maxWidth: Int, quality: Int, t: Target = MAIN, shell: Boolean = false): JSONObject {
        val bitmap: Bitmap = if (t.virtual) {
            VScreen.screenshot() ?: (svc?.let { if (canTakeScreenshots()) it.screenshot(t.displayId).getOrNull() else null })
                ?: return error("No picture of the virtual screen yet. Try again in a moment.")
        } else if (shell) {
            // shell first: screencap works through ADB, Shizuku and root
            val bytes = DeviceAccess.screencapPng()
            val shot = bytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
            if (shot != null) shot
            else if (svc != null && canTakeScreenshots()) svc.screenshot().getOrElse { return error("Screenshot failed: ${it.message}") }
            else return error("Screenshot failed: screencap gave no image (is the screen off or locked?)")
        } else if (svc != null && canTakeScreenshots()) {
            svc.screenshot().getOrElse { return error("Screenshot failed: ${it.message}") }
        } else {
            return error("Screenshots need Android 11+ (Accessibility) or shell access. ${DeviceAccess.notReadyMessage()}")
        }
        val (screenW, screenH) = screenSize(context, t)
        val scaled = if (bitmap.width > maxWidth) Bitmap.createScaledBitmap(bitmap, maxWidth, bitmap.height * maxWidth / bitmap.width, true) else bitmap
        val jpeg = ByteArrayOutputStream().also { scaled.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
        val factor = screenW.toFloat() / scaled.width
        val which = if (t.virtual) "virtual screen" else "screen"
        var note = if (factor in 0.99f..1.01f) "Screenshot of the $which, ${scaled.width}x${scaled.height}; image pixels are screen pixels."
            else "Screenshot ${scaled.width}x${scaled.height} of a ${screenW}x$screenH $which: multiply image coordinates by ${"%.3f".format(factor)} for android_tap/android_swipe."
        if (t.virtual && allBlack(scaled)) note += " It's all black: the app there blocks screenshots (or nothing is open). Use android_get_ui_tree."
        return JSONObject().put("content", JSONArray()
            .put(JSONObject().put("type", "image").put("data", Base64.encodeToString(jpeg, Base64.NO_WRAP)).put("mimeType", "image/jpeg"))
            .put(JSONObject().put("type", "text").put("text", "$note ${foreground(svc, t)}".trim())))
    }

    // ---------------- 1-shot assistant tools ----------------

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun getSchedule(context: Context, args: JSONObject): JSONObject {
        if (!hasPermission(context, Manifest.permission.READ_CALENDAR)) {
            return error("READ_CALENDAR permission is not granted. Ask the user to allow Calendar access for AntiGem in App Settings (or `pm grant ${context.packageName} android.permission.READ_CALENDAR`).")
        }
        val daysAhead = args.optInt("days_ahead", 7).coerceIn(1, 90)
        val includeHidden = args.optBoolean("include_hidden", false)
        val calendarFilter = args.optString("calendar_name").trim().ifBlank { null }
        val query = args.optString("query").trim().ifBlank { null }
        val limit = args.optInt("limit", 50).coerceIn(1, 200)

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val startMs = cal.timeInMillis
        val endMs = startMs + daysAhead * 86_400_000L

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
            ContentUris.appendId(this, startMs)
            ContentUris.appendId(this, endMs)
        }.build()

        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
            CalendarContract.Instances.DESCRIPTION
        )
        val selection = if (includeHidden) null else "${CalendarContract.Instances.VISIBLE} = 1"
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        val events = JSONArray()

        context.contentResolver.query(uri, projection, selection, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            val idxId = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
            val idxTitle = c.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
            val idxBegin = c.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
            val idxEnd = c.getColumnIndexOrThrow(CalendarContract.Instances.END)
            val idxAllDay = c.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
            val idxLoc = c.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION)
            val idxCalName = c.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
            val idxDesc = c.getColumnIndexOrThrow(CalendarContract.Instances.DESCRIPTION)

            while (c.moveToNext() && events.length() < limit) {
                val calName = c.getString(idxCalName).orEmpty()
                val title = c.getString(idxTitle).orEmpty()
                val loc = c.getString(idxLoc).orEmpty()
                val desc = c.getString(idxDesc).orEmpty()
                if (calendarFilter != null && !calName.contains(calendarFilter, ignoreCase = true)) continue
                if (query != null && !listOf(title, loc, desc).any { it.contains(query, ignoreCase = true) }) continue
                val begin = c.getLong(idxBegin)
                val end = c.getLong(idxEnd)
                events.put(JSONObject().apply {
                    put("event_id", c.getLong(idxId))
                    put("calendar_displayName", calName)
                    put("title", title.ifBlank { "(No title)" })
                    put("start", fmt.format(Date(begin)))
                    put("end", fmt.format(Date(end)))
                    put("start_ms", begin)
                    put("end_ms", end)
                    put("all_day", c.getInt(idxAllDay) != 0)
                    if (loc.isNotBlank()) put("location", loc)
                    if (desc.isNotBlank()) put("description", desc.take(300))
                })
            }
        }
        return text(JSONObject().apply {
            put("days_ahead", daysAhead)
            put("visible_only", !includeHidden)
            put("count", events.length())
            put("events", events)
        }.toString(2))
    }

    private suspend fun resolveYouTubeVideoId(query: String): String? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val url = java.net.URL("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
                val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 3000
                    readTimeout = 3000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0.0.0 Mobile Safari/537.36")
                }
                val html = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                Regex(""""videoId":"([a-zA-Z0-9_-]{11})"""").find(html)?.groupValues?.getOrNull(1)
            }.getOrNull()
        }

    private suspend fun awaitPlaybackActive(context: Context, timeoutMs: Long = 1800L): Boolean {
        val am = context.getSystemService(AudioManager::class.java)
        val end = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < end) {
            if (am.isMusicActive) return true
            delay(300)
        }
        return am.isMusicActive
    }

    private suspend fun playMedia(context: Context, args: JSONObject): JSONObject {
        val query = args.optString("query").trim()
        val rawAction = args.optString("action").trim().lowercase()
        val action = rawAction.ifBlank { if (query.isNotEmpty()) "search_play" else "toggle" }

        if (action == "search_play" || (query.isNotEmpty() && rawAction.isBlank())) {
            if (query.isEmpty()) return error("search_play requires a non-empty query.")
            val pm = context.packageManager
            val preferred = listOfNotNull(
                args.optString("package").trim().ifBlank { args.optString("package_name").trim() }.ifBlank { null },
                "app.morphe.android.apps.youtube.music",
                "com.google.android.apps.youtube.music",
                "com.spotify.music"
            ).distinct()
            val installedTarget = preferred.firstOrNull { pkg ->
                runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
            }
            if (installedTarget != null) {
                if (installedTarget.contains("youtube.music")) {
                    val videoId = resolveYouTubeVideoId(query)
                    if (videoId != null) {
                        val watchIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://music.youtube.com/watch?v=$videoId"))
                            .setPackage(installedTarget)
                        if (pm.resolveActivity(watchIntent, 0) != null) {
                            startActivityBestEffort(context, watchIntent)
                            val active = awaitPlaybackActive(context)
                            return if (active) {
                                text("Playing \"$query\" ($videoId) in $installedTarget (verified audio active).")
                            } else {
                                text("Opened \"$query\" ($videoId) in $installedTarget, but audio playback did not auto-start. Use android_get_ui_tree to tap Play if needed.")
                            }
                        }
                    }
                }
                val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                    putExtra(SearchManager.QUERY, query)
                    putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                    setPackage(installedTarget)
                }
                if (pm.resolveActivity(playIntent, 0) != null) {
                    startActivityBestEffort(context, playIntent)
                    val active = awaitPlaybackActive(context)
                    return if (active) {
                        text("Playing \"$query\" in $installedTarget (verified audio active).")
                    } else {
                        text("Opened $installedTarget for \"$query\", but audio playback did not auto-start. Use android_get_ui_tree to search and tap Play.")
                    }
                }
                val fallbackUri = when {
                    installedTarget.contains("youtube.music") ->
                        "https://music.youtube.com/search?q=${Uri.encode(query)}"
                    installedTarget == "com.spotify.music" ->
                        "spotify:search:${Uri.encode(query)}"
                    else -> null
                }
                if (fallbackUri != null) {
                    val uriIntent = Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUri)).setPackage(installedTarget)
                    if (pm.resolveActivity(uriIntent, 0) != null) {
                        startActivityBestEffort(context, uriIntent)
                        return text("Opened search for \"$query\" in $installedTarget (tap a track to play).")
                    }
                }
            }
            val generic = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                putExtra(SearchManager.QUERY, query)
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            }
            return try {
                startActivityBestEffort(context, generic)
                val active = awaitPlaybackActive(context)
                if (active) text("Playing \"$query\" (verified audio active).")
                else text("Dispatched media search for \"$query\", but audio playback did not auto-start.")
            } catch (_: android.content.ActivityNotFoundException) {
                error("No media app found to handle \"$query\".")
            }
        }

        val keyCode = when (action) {
            "toggle", "play_pause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY
            "pause" -> KeyEvent.KEYCODE_MEDIA_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            "stop" -> KeyEvent.KEYCODE_MEDIA_STOP
            else -> return error("Unknown media action \"$action\".")
        }
        val am = context.getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        return text("Dispatched media key: $action.")
    }

    private fun callContact(context: Context, args: JSONObject): JSONObject {
        val query = args.getString("query").trim()
        val explicitNumber = args.optString("number").trim().ifBlank { null }
        if (query.isBlank() && explicitNumber == null) return error("query must not be empty.")
        val confirm = args.optBoolean("confirm", false)
        val looksLikeNumber = Regex("^[+0-9()\\s-]{3,}$").matches(query)

        val matches = mutableListOf<Triple<String, String, String>>()
        if (hasPermission(context, Manifest.permission.READ_CONTACTS)) {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.TYPE,
                ContactsContract.CommonDataKinds.Phone.LABEL
            )
            val selection = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"
            val like = "%$query%"
            context.contentResolver.query(uri, projection, selection, arrayOf(like, like), "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC")?.use { c ->
                val idxName = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val idxNum = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val idxType = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.TYPE)
                val idxLabel = c.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.LABEL)
                val seen = HashSet<String>()
                while (c.moveToNext() && matches.size < 15) {
                    val name = c.getString(idxName).orEmpty().trim()
                    val num = c.getString(idxNum).orEmpty().trim()
                    if (num.isEmpty()) continue
                    val normalized = num.replace(Regex("[\\s()-]"), "")
                    if (!seen.add("$name|$normalized")) continue
                    val typeLabel = ContactsContract.CommonDataKinds.Phone.getTypeLabel(
                        context.resources, c.getInt(idxType), c.getString(idxLabel)
                    ).toString()
                    matches += Triple(name, num, typeLabel)
                }
            }
        } else if (!looksLikeNumber && explicitNumber == null) {
            return error("READ_CONTACTS permission is not granted. Ask the user to allow Contacts access for AntiGem (or pass a phone number directly).")
        }

        if (!confirm) {
            if (matches.isEmpty() && !looksLikeNumber && explicitNumber == null) {
                return text("No contacts found matching \"$query\".")
            }
            return text(JSONObject().apply {
                put("status", "confirmation_required")
                put("message", "Confirm recipient with the user, then call android_call_contact again with confirm=true (and number if multiple matches).")
                put("query", query)
                if (explicitNumber != null) put("number", explicitNumber)
                put("matches", JSONArray().apply {
                    matches.forEach { (n, num, t) ->
                        put(JSONObject().put("name", n).put("number", num).put("type", t))
                    }
                })
            }.toString(2))
        }

        val dialNumber = explicitNumber ?: when {
            looksLikeNumber -> query
            matches.size == 1 -> matches[0].second
            matches.isEmpty() -> return error("No contact or phone number found for \"$query\".")
            else -> {
                val distinctNums = matches.map { it.second.replace(Regex("[\\s()-]"), "") }.distinct()
                if (distinctNums.size == 1) matches[0].second
                else return text(JSONObject().apply {
                    put("status", "ambiguous_matches")
                    put("message", "Multiple numbers matched \"$query\". Ask the user which number to call and pass it in `number` with confirm=true.")
                    put("matches", JSONArray().apply {
                        matches.forEach { (n, num, t) ->
                            put(JSONObject().put("name", n).put("number", num).put("type", t))
                        }
                    })
                }.toString(2))
            }
        }

        if (!hasPermission(context, Manifest.permission.CALL_PHONE)) {
            return error("CALL_PHONE permission is not granted. Ask the user to allow Phone access for AntiGem (or `pm grant ${context.packageName} android.permission.CALL_PHONE`).")
        }
        startActivityBestEffort(context, Intent(Intent.ACTION_CALL, Uri.fromParts("tel", dialNumber, null)))
        val label = matches.firstOrNull { it.second == dialNumber }?.first ?: dialNumber
        return text("Calling $label ($dialNumber).")
    }

    private fun callControl(context: Context, args: JSONObject): JSONObject {
        val am = context.getSystemService(AudioManager::class.java)
        if (!args.has("speakerphone") && !args.has("mute")) {
            return error("Provide speakerphone (boolean) and/or mute (boolean).")
        }
        if (args.has("speakerphone")) {
            val on = args.getBoolean("speakerphone")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (on) {
                    val speaker = am.availableCommunicationDevices.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    if (speaker != null) am.setCommunicationDevice(speaker)
                } else {
                    am.clearCommunicationDevice()
                }
            }
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = on
        }
        if (args.has("mute")) {
            am.isMicrophoneMute = args.getBoolean("mute")
        }
        val speakerState = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            am.communicationDevice?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || @Suppress("DEPRECATION") am.isSpeakerphoneOn
        } else {
            @Suppress("DEPRECATION") am.isSpeakerphoneOn
        }
        return text(JSONObject().apply {
            put("speakerphone", speakerState)
            put("microphone_muted", am.isMicrophoneMute)
        }.toString(2))
    }

    private fun setAlarm(context: Context, args: JSONObject): JSONObject {
        val hour = args.getInt("hour").coerceIn(0, 23)
        val minute = args.getInt("minute").coerceIn(0, 59)
        val message = args.optString("message").trim()
        val skipUi = args.optBoolean("skip_ui", true)
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            if (message.isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, message)
            if (args.has("vibrate")) putExtra(AlarmClock.EXTRA_VIBRATE, args.getBoolean("vibrate"))
            val rawDays = args.optString("days").trim()
            if (rawDays.isNotEmpty()) {
                val dayMap = mapOf(
                    "sun" to Calendar.SUNDAY, "sunday" to Calendar.SUNDAY, "1" to Calendar.SUNDAY,
                    "mon" to Calendar.MONDAY, "monday" to Calendar.MONDAY, "2" to Calendar.MONDAY,
                    "tue" to Calendar.TUESDAY, "tuesday" to Calendar.TUESDAY, "3" to Calendar.TUESDAY,
                    "wed" to Calendar.WEDNESDAY, "wednesday" to Calendar.WEDNESDAY, "4" to Calendar.WEDNESDAY,
                    "thu" to Calendar.THURSDAY, "thursday" to Calendar.THURSDAY, "5" to Calendar.THURSDAY,
                    "fri" to Calendar.FRIDAY, "friday" to Calendar.FRIDAY, "6" to Calendar.FRIDAY,
                    "sat" to Calendar.SATURDAY, "saturday" to Calendar.SATURDAY, "7" to Calendar.SATURDAY
                )
                val parsed = ArrayList(rawDays.split(',').mapNotNull { dayMap[it.trim().lowercase()] }.distinct())
                if (parsed.isNotEmpty()) putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, parsed)
            }
        }
        return try {
            startActivityBestEffort(context, intent)
            text("Alarm set for %02d:%02d%s.".format(hour, minute, if (message.isNotEmpty()) " ($message)" else ""))
        } catch (_: android.content.ActivityNotFoundException) {
            error("No Clock app available to handle ACTION_SET_ALARM.")
        }
    }

    private fun setTimer(context: Context, args: JSONObject): JSONObject {
        val seconds = args.getInt("seconds")
        if (seconds < 1) return error("seconds must be >= 1.")
        val message = args.optString("message").trim()
        val skipUi = args.optBoolean("skip_ui", true)
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_SKIP_UI, skipUi)
            if (message.isNotEmpty()) putExtra(AlarmClock.EXTRA_MESSAGE, message)
        }
        return try {
            startActivityBestEffort(context, intent)
            text("Timer started for ${seconds}s${if (message.isNotEmpty()) " ($message)" else ""}.")
        } catch (_: android.content.ActivityNotFoundException) {
            error("No Clock app available to handle ACTION_SET_TIMER.")
        }
    }

    private fun openCamera(context: Context, args: JSONObject): JSONObject {
        val mode = args.optString("mode", "photo").trim().lowercase()
        val action = if (mode == "video") MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        return try {
            startActivityBestEffort(context, Intent(action))
            text("Opened camera ($mode).")
        } catch (_: android.content.ActivityNotFoundException) {
            error("No camera app found.")
        }
    }

    private fun torch(context: Context, args: JSONObject): JSONObject {
        val state = args.optString("state", "toggle").trim().lowercase()
        if (state !in setOf("on", "off", "toggle")) return error("state must be on, off or toggle.")
        val cm = context.getSystemService(CameraManager::class.java) ?: return error("This phone has no camera service.")
        val cameraId = torchCameraId(cm) ?: return error("No camera on this phone has a flash, so there is no torch.")
        trackTorch(cm, cameraId)
        val wanted = when (state) {
            "on" -> true
            "off" -> false
            else -> awaitTorch(null, 1000)?.let { !it }
                ?: return error("The torch state couldn't be read (another app may be using the camera). Pass state on or off.")
        }
        try {
            cm.setTorchMode(cameraId, wanted)
        } catch (e: Exception) {
            return error("Couldn't turn the torch ${if (wanted) "on" else "off"}: ${e.message ?: e.javaClass.simpleName}")
        }
        // the phone reports the new state through the callback; give it a moment so the answer is real
        val actual = awaitTorch(wanted, 1500) ?: wanted
        return text(if (actual) "Torch is on." else "Torch is off.")
    }

    /** The camera id whose flash is the torch: the back camera with a flash, else any camera with one. */
    private fun torchCameraId(cm: CameraManager): String? {
        val withFlash = cm.cameraIdList.filter { id ->
            runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }.getOrDefault(false)
        }
        return withFlash.firstOrNull { id ->
            runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }.getOrDefault(false)
        } ?: withFlash.firstOrNull()
    }

    /** Registers one TorchCallback per camera id, on its own thread, so a tool can wait for the state without blocking the main thread. */
    private fun trackTorch(cm: CameraManager, cameraId: String) {
        torchLock.lock()
        try {
            if (torchCamera == cameraId && torchCallback != null) return
            torchCamera = cameraId
            torchKnown = false
        } finally {
            torchLock.unlock()
        }
        val thread = HandlerThread("antigem-torch").apply { start() }
        val target = cameraId
        val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                if (cameraId != target) return
                torchLock.lock()
                try {
                    torchEnabled = enabled
                    torchKnown = true
                    torchChanged.signalAll()
                } finally {
                    torchLock.unlock()
                }
            }

            override fun onTorchModeUnavailable(cameraId: String) {
                if (cameraId != target) return
                torchLock.lock()
                try {
                    torchKnown = false
                    torchChanged.signalAll()
                } finally {
                    torchLock.unlock()
                }
            }
        }
        cm.registerTorchCallback(callback, Handler(thread.looper))
        torchLock.lock()
        try {
            torchCallback = callback
        } finally {
            torchLock.unlock()
        }
    }

    /** The torch state, or waits up to [timeoutMs] for it to be known (and, when [wanted] is set, to match it). Null when unknown. */
    private fun awaitTorch(wanted: Boolean?, timeoutMs: Long): Boolean? {
        torchLock.lock()
        try {
            var left = timeoutMs
            while (!torchKnown || (wanted != null && torchEnabled != wanted)) {
                if (left <= 0) break
                val started = System.nanoTime()
                torchChanged.await(left, TimeUnit.MILLISECONDS)
                left -= ((System.nanoTime() - started) / 1_000_000).coerceAtLeast(1)
            }
            return if (torchKnown) torchEnabled else null
        } finally {
            torchLock.unlock()
        }
    }

    private fun getNotifications(context: Context, args: JSONObject): JSONObject {
        AutomationNotificationListenerService.notReadyMessage(context)?.let { return error(it) }
        val svc = AutomationNotificationListenerService.instance
            ?: return error("Notification listener not bound.")
        val list = svc.listNotifications(
            packageFilter = args.optString("package").trim().ifBlank { null },
            query = args.optString("query").trim().ifBlank { null },
            includeOngoing = args.optBoolean("include_ongoing", false),
            limit = args.optInt("limit", 30).coerceIn(1, 100)
        )
        return text(JSONObject().apply {
            put("count", list.length())
            put("notifications", list)
        }.toString(2))
    }

    private fun replyNotification(context: Context, args: JSONObject): JSONObject {
        AutomationNotificationListenerService.notReadyMessage(context)?.let { return error(it) }
        val svc = AutomationNotificationListenerService.instance
            ?: return error("Notification listener not bound.")
        val key = args.getString("key").trim()
        val message = args.getString("message")
        return svc.replyToNotification(key, message).fold(
            onSuccess = { text(it) },
            onFailure = { error(it.message ?: "Failed to reply") }
        )
    }

    /** Every sampled pixel black (a secure app's frame, or an empty display). */
    private fun allBlack(b: Bitmap): Boolean {
        for (yi in 1..15) for (xi in 1..15) {
            val p = b.getPixel(b.width * xi / 16, b.height * yi / 16)
            if (((p shr 16) and 0xFF) > 12 || ((p shr 8) and 0xFF) > 12 || (p and 0xFF) > 12) return false
        }
        return true
    }
}
