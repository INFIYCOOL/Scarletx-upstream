package ai.antigem.data.ide

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** One snapshot per dialog. Reject late writes from another window. Keep this out of device/cloud backups. */
internal class QuickCommandStore(noBackupDirectory: File) {
    private val file = File(noBackupDirectory, "quick-commands-v1.json")

    private companion object {
        const val LIMIT = 2 * 1024 * 1024
        val lock = Any()
        val json = Json { encodeDefaults = true }
    }

    private fun read(): QuickLibrary {
        if (!file.exists()) return QuickLibrary()
        require(file.isFile && file.length() <= LIMIT)
        return json.decodeFromString<QuickLibrary>(file.readText()).also { book ->
            require(book.version == 1 && book.variables.all { it.valid })
            require(book.commands.map { it.id }.distinct().size == book.commands.size)
            require(book.variables.map { it.project to it.name }.distinct().size == book.variables.size)
            require(book.commands.all { it.id.isNotBlank() && it.name.isNotBlank() && QuickTemplate.parse(it.body) != null })
        }
    }

    suspend fun load(): QuickLibrary = withContext(Dispatchers.IO) { synchronized(lock) { read() } }

    suspend fun save(before: QuickLibrary, after: QuickLibrary) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            check(read() == before)
            val bytes = json.encodeToString(after).toByteArray()
            require(bytes.size <= LIMIT)
            val temp = File.createTempFile(".quick-", ".tmp", file.parentFile)
            try {
                temp.outputStream().use { out -> out.write(bytes); out.fd.sync() }
                check(temp.renameTo(file))
            } finally {
                temp.delete()
            }
        }
    }
}
