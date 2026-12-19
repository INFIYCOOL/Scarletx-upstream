package ai.antigem.data.ide

import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** One snapshot per dialog. Reject late writes from another window. Keep this out of device/cloud backups. */
internal class QuickCommandStore(noBackupDirectory: File) {
    private val file = File(noBackupDirectory, "quick-commands-v1.json")
    private val shellFile = File(noBackupDirectory, "quick-bash-v1")

    companion object {
        private val lock = Any()
        private val sizePreference = MutableStateFlow<Boolean?>(null)
        val largeTargets = sizePreference.asStateFlow()
    }

    private fun read(): QuickLibrary {
        if (!file.exists()) return QuickLibrary()
        require(file.isFile && file.length() <= QuickArchive.LIMIT)
        return QuickArchive.localBook(file.readBytes())
    }

    suspend fun load(): QuickLibrary = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val book = read()
            // First load after an upgrade also refreshes the alias snapshot for new Bash tabs.
            if (sizePreference.value == null && file.isFile) {
                val table = QuickAliases.table(book)
                if (!shellFile.isFile || shellFile.length() > QuickArchive.LIMIT || shellFile.readText() != table)
                    replaceFile(shellFile, table.toByteArray())
            }
            sizePreference.value = book.largeTargets
            book
        }
    }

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
            val merged = if (replace) QuickAliases.previews(after) else if (before.recent != after.recent) after else
                after.copy(recent = current.recent.filter { id -> after.commands.any { it.id == id } })
            val bytes = QuickArchive.localBytes(merged)
            val oldTable = QuickAliases.table(current)
            val table = QuickAliases.table(merged)
            val changed = table != oldTable || !shellFile.isFile
            if (changed) replaceFile(shellFile, table.toByteArray())
            try {
                replaceFile(file, bytes)
            } catch (e: Exception) {
                if (changed) replaceFile(shellFile, oldTable.toByteArray())
                throw e
            }
            merged.also { sizePreference.value = it.largeTargets }
        }
    }

    private fun write(book: QuickLibrary) {
        replaceFile(file, QuickArchive.localBytes(book))
        sizePreference.value = book.largeTargets
    }

    private fun replaceFile(destination: File, bytes: ByteArray) {
        val temp = File.createTempFile(".quick-", ".tmp", file.parentFile)
        try {
            temp.outputStream().use { out -> out.write(bytes); out.fd.sync() }
            check(temp.renameTo(destination))
        } finally {
            temp.delete()
        }
    }
}
