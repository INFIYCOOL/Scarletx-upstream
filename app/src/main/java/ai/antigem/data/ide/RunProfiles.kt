package ai.antigem.data.ide

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

@Serializable
data class RunConfiguration(
    val name: String,
    val type: String = "terminal",
    val command: String? = null,
    val file: String? = null,
    val cwd: String? = null,
    val env: Map<String, String>? = null,
    val args: List<String>? = null,
    val isDefault: Boolean = false
)

@Serializable
data class LaunchConfigFile(
    val version: String = "1.0",
    val configurations: List<RunConfiguration> = emptyList()
)

internal sealed interface ProfileRead {
    data object Missing : ProfileRead
    data object Unavailable : ProfileRead
    data class Text(val content: String) : ProfileRead
}

internal enum class ProfileError { UNAVAILABLE, INVALID }

/** Identifies both the file we saw and the runtime that served it. Never log the JSON or environment values. */
internal class RunProfiles(
    val target: String,
    val path: String,
    val legacy: String?,
    val source: String? = null,
    val text: String? = null,
    val commands: List<RunConfiguration> = emptyList(),
    val error: ProfileError? = null
)

internal class RunProfileStore(
    private val currentTarget: () -> String,
    private val read: suspend (String) -> ProfileRead,
    private val write: suspend (String, String, String?) -> Boolean
) {
    private val lock = Mutex()
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    suspend fun load(path: String, legacy: String? = null): RunProfiles {
        val target = currentTarget()
        var source = path
        var result = read(path)
        if (result == ProfileRead.Missing && legacy != null && target == currentTarget()) {
            source = legacy
            result = read(legacy)
        }
        if (target != currentTarget() || result == ProfileRead.Unavailable)
            return RunProfiles(target, path, legacy, error = ProfileError.UNAVAILABLE)
        if (result !is ProfileRead.Text) return RunProfiles(target, path, legacy)
        val file = runCatching {
            val root = json.parseToJsonElement(result.content).jsonObject
            require(root["configurations"] is JsonArray)
            json.decodeFromString<LaunchConfigFile>(result.content)
        }.getOrNull()
        return RunProfiles(target, path, legacy, source, result.content, file?.configurations.orEmpty(),
            if (file == null) ProfileError.INVALID else null)
    }

    /** Preserve extension fields on the document and on existing commands edited by the UI. */
    private fun encode(snapshot: RunProfiles, commands: List<RunConfiguration>): String {
        val old = snapshot.text?.let { json.parseToJsonElement(it).jsonObject }
            ?: return json.encodeToString(LaunchConfigFile(configurations = commands))
        val oldItems = old.getValue("configurations") as JsonArray
        val entries = commands.map { cmd ->
            val previous = snapshot.commands.indexOfFirst { it.name == cmd.name }
            val extra = if (previous < 0) emptyMap() else oldItems[previous].jsonObject -
                setOf("name", "type", "command", "file", "cwd", "env", "args", "isDefault")
            JsonObject(extra + json.encodeToJsonElement(RunConfiguration.serializer(), cmd).jsonObject)
        }
        return json.encodeToString(JsonObject(old + ("configurations" to JsonArray(entries))))
    }

    // Reject stale edits, including a project that changed runtime or gained a run.json since the editor opened.
    private suspend fun saveText(snapshot: RunProfiles, text: String): Boolean {
        if (snapshot.error != null || snapshot.target != currentTarget()) return false
        val current = load(snapshot.path, snapshot.legacy)
        if (current.error != null || current.target != snapshot.target ||
            current.text != snapshot.text || current.source != snapshot.source) return false
        val previous = snapshot.text.takeIf { snapshot.source == snapshot.path }
        return write(snapshot.path, text, previous)
    }

    suspend fun save(snapshot: RunProfiles?, commands: List<RunConfiguration>): Boolean = lock.withLock {
        if (snapshot == null || snapshot.error != null) return@withLock false
        saveText(snapshot, encode(snapshot, commands))
    }

    /** A broken file can still be opened verbatim for repair. Never overwrite it with a sample. */
    suspend fun open(snapshot: RunProfiles, sample: RunConfiguration): Pair<String, String>? = lock.withLock {
        if (snapshot.target != currentTarget() || snapshot.error == ProfileError.UNAVAILABLE) return@withLock null
        if (snapshot.source == snapshot.path || snapshot.error == ProfileError.INVALID) {
            return@withLock (snapshot.source ?: return@withLock null) to (snapshot.text ?: return@withLock null)
        }
        val text = snapshot.text ?: encode(snapshot, listOf(sample))
        if (saveText(snapshot, text)) snapshot.path to text else null
    }
}
