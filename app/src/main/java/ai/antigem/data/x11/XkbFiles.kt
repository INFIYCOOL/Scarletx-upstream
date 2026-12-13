package ai.antigem.data.x11

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.io.InputStream

/** The X server runs outside Ubuntu. Its XKB tree must work without any paths into the chroot. */
internal object XkbFiles {
    const val MISSING = 3

    private val required = listOf("rules/evdev", "keycodes/evdev", "types/complete", "compat/complete", "symbols/us")

    // Ubuntu 26.04 makes X11/xkb a symlink. Enter it before archiving "." so only the root link
    // is followed. tar -h would follow arbitrary links inside the tree as root as well.
    val exportCommand = """
        for xkb in /usr/share/X11/xkb /usr/share/xkeyboard-config-2; do
            [ -d "${'$'}xkb" ] || continue
            for part in ${required.joinToString(" ")}; do
                [ -s "${'$'}xkb/${'$'}part" ] || { echo "XKB: ${'$'}xkb/${'$'}part" >&2; continue 2; }
            done
            exec tar -C "${'$'}xkb" -cf - .
        done
        exit $MISSING
    """.trimIndent()

    fun missingFile(root: File): String? = required.firstOrNull {
        val file = File(root, it)
        !file.isFile || file.length() == 0L
    }

    /** Extract into an empty staging directory. Materialize file aliases such as rules/xorg → base
     * only after reading the regular files. No symlink in the stream can redirect writes. */
    fun extract(input: InputStream, staging: File) {
        val root = staging.canonicalFile
        val aliases = mutableListOf<Pair<File, File>>()
        fun inside(parent: File, name: String): File {
            val file = parent.resolve(name).canonicalFile
            require(!File(name).isAbsolute && file.startsWith(root)) { "Invalid XKB path: $name" }
            return file
        }

        TarArchiveInputStream(input).use { tar ->
            while (true) {
                val entry = tar.nextEntry ?: break
                val dest = inside(root, entry.name)
                when {
                    entry.isSymbolicLink -> aliases += dest to inside(dest.parentFile!!, entry.linkName)
                    entry.isLink -> aliases += dest to inside(root, entry.linkName)
                    entry.isDirectory -> check(dest.isDirectory || dest.mkdirs()) { "Cannot create ${entry.name}" }
                    entry.isFile -> {
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { tar.copyTo(it) }
                    }
                }
            }
        }
        for ((dest, source) in aliases) {
            if (source.isFile) source.copyTo(dest)
        }
    }
}
