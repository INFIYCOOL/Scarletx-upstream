package ai.antigem.data.ide

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One snapshot per dialog. Reject late writes from another window. Keep this out of device/cloud backups. */
internal class QuickCommandStore(noBackupDirectory: File) {
    private val file = File(noBackupDirectory, "quick-commands-v1.json")

    private companion object {
        val lock = Any()
    }

    private fun read(): QuickLibrary {
        if (!file.exists()) return QuickLibrary()
        require(file.isFile && file.length() <= QuickArchive.LIMIT)
        return QuickArchive.localBook(file.readBytes())
    }

    suspend fun load(): QuickLibrary = withContext(Dispatchers.IO) { synchronized(lock) { read() } }

    suspend fun recordUse(item: QuickCommand) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val current = read()
            val next = current.used(item)
            if (next != current) write(next)
        }
    }

    suspend fun save(before: QuickLibrary, after: QuickLibrary, replace: Boolean = false) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val current = read()
            check(current.copy(recent = before.recent) == before)
            val merged = if (replace || before.recent != after.recent) after else
                after.copy(recent = current.recent.filter { id -> after.commands.any { it.id == id } })
            write(merged)
            merged
        }
    }

    private fun write(book: QuickLibrary) {
        val bytes = QuickArchive.localBytes(book)
        val temp = File.createTempFile(".quick-", ".tmp", file.parentFile)
        try {
            temp.outputStream().use { out -> out.write(bytes); out.fd.sync() }
            check(temp.renameTo(file))
        } finally {
            temp.delete()
        }
    }
}
