package ai.antigem.data.androiddev

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

/** IDs are the common boundary with android-setup.sh package API 2. Never interpolate a Gradle expression. */
internal enum class ToolGroup(val key: String, pattern: String) {
    PLATFORM("platforms", """android-(?:[0-9]+(?:\.[0-9]+)?(?:-(?:ext|beta|rc)[0-9]+)?|[A-Za-z][A-Za-z0-9]*(?:-[0-9]+)?)"""),
    BUILD_TOOLS("build-tools", """[0-9]+\.[0-9]+\.[0-9]+(?:-rc[0-9]+)?"""),
    NDK("ndk", """[0-9]+\.[0-9]+\.[0-9]+"""),
    CMAKE("cmake", """[0-9]+\.[0-9]+\.[0-9]+(?:\.[0-9]+)?"""),
    JDK("jdk", "[1-9][0-9]?"),
    COMMAND_LINE("cmdline-tools", """21\.0"""),
    PLATFORM_TOOLS("platform-tools", "");

    private val format = Regex(pattern)

    fun id(version: String): String? {
        if (version.length > 64 || !format.matches(version)) return null
        return if (version.isEmpty()) key else "$key;$version"
    }

    companion object {
        const val BOOTSTRAP = "cmdline-tools;21.0"
        fun parse(id: String): ToolGroup? {
            val key = id.substringBefore(';')
            val version = id.substringAfter(';', "")
            return entries.firstOrNull { it.key == key && it.id(version) == id }
        }
    }
}

internal data class ToolPackage(
    val id: String,
    val revision: String = "",
    val bytes: Long? = null,
    val license: String? = null,
    val channel: Int = 0,
    val obsolete: Boolean = false,
    val preview: Boolean = false
) {
    val group = requireNotNull(ToolGroup.parse(id))
    val version = id.substringAfter(';', "")

    init {
        require(channel in 0..3 && (bytes == null || bytes >= 0))
    }

    // Keep in sync with android_install_ndk. The installer also checks the actual AndroidVersion.txt.
    private val armLlvm = when (version.substringBefore('.')) {
        "27" -> 18
        "28" -> 19
        "29" -> 21
        else -> null
    }

    fun supported(arm64: Boolean): Boolean {
        if (!arm64) return true
        return when (group) {
            ToolGroup.NDK -> armLlvm != null
            ToolGroup.CMAKE -> Regex("""(?:3\.[23][0-9]|4\.[0-9]+)\.[0-9]+""").matches(version)
            else -> true
        }
    }

    fun hostRequirements(arm64: Boolean): List<String> = when {
        group == ToolGroup.JDK -> listOf("openjdk-$version-jdk-headless")
        !arm64 -> emptyList()
        group == ToolGroup.NDK && armLlvm != null ->
            listOf("clang-$armLlvm", "lld-$armLlvm", "llvm-$armLlvm", "make", "python3")
        group == ToolGroup.BUILD_TOOLS -> listOf("zipalign")
        group == ToolGroup.CMAKE -> listOf("ninja-build", "Kitware CMake $version (linux-aarch64)")
        else -> emptyList()
    }
}

/** Only metadata is fetched. The actual installer obtains the archives through sdkmanager. */
internal data class AndroidCatalog(
    val packages: Map<String, ToolPackage> = emptyMap(),
    val licenses: Map<String, String> = emptyMap(),
    val timestamp: Long = 0L
) {
    companion object {
        const val URL = "https://dl.google.com/android/repository/repository2-4.xml"
        const val MAX_BYTES = 3 * 1024 * 1024
        private val prerelease = Regex("""-(?:rc|beta|alpha|canary)|^platforms;android-[A-Za-z]""", RegexOption.IGNORE_CASE)

        private fun Element.children(tag: String) = sequence {
            var node = firstChild
            while (node != null) {
                val child = node
                if (child is Element && child.localName == tag) yield(child)
                node = child.nextSibling
            }
        }

        private fun Element.child(tag: String) = children(tag).firstOrNull()
        private fun Element.value(tag: String) = child(tag)?.textContent?.trim().orEmpty()

        fun parse(xml: String, timestamp: Long): AndroidCatalog {
            require(xml.length <= MAX_BYTES && "<!DOCTYPE" !in xml && "<!ENTITY" !in xml)
            val parser = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                isExpandEntityReferences = false
            }.newDocumentBuilder()
            parser.setEntityResolver { _, _ -> throw IllegalArgumentException("External XML reference") }
            val root = parser.parse(InputSource(StringReader(xml))).documentElement
            require(root.localName == "sdk-repository")
            val licenses = root.children("license").associate { it.getAttribute("id") to it.textContent.trim() }
            val packages = linkedMapOf<String, ToolPackage>()
            for (p in root.children("remotePackage")) {
                val id = p.getAttribute("path")
                val group = ToolGroup.parse(id) ?: continue
                if (group == ToolGroup.JDK) continue // OpenJDK is supplied by Ubuntu.
                val ref = p.child("channelRef")?.getAttribute("ref") ?: "channel-0"
                if (!ref.matches(Regex("channel-[0-3]"))) continue
                val channel = ref.last().digitToInt()
                val archive = p.child("archives")?.children("archive")?.firstOrNull {
                    it.value("host-os") in listOf("", "linux") && it.child("complete") != null
                } ?: continue
                val bytes = archive.child("complete")?.value("size")?.toLongOrNull()?.takeIf { it in 1..100_000_000_000L }
                val license = p.child("uses-license")?.getAttribute("ref")
                val revision = p.child("revision")
                val number = listOf("major", "minor", "micro").mapNotNull { revision?.value(it)?.toIntOrNull() }
                val preview = channel > 0 || prerelease.containsMatchIn(id) || license?.contains("preview") == true ||
                    revision?.child("preview") != null
                val candidate = ToolPackage(id, number.joinToString("."), bytes, license, channel,
                    p.getAttribute("obsolete") == "true" || p.child("obsolete") != null, preview)
                val old = packages[id]
                // e.g. platform-tools has a single install path shared by stable and preview.
                if (old == null || compareValuesBy(candidate, old, { it.obsolete }, { it.preview }, { it.channel }) < 0 ||
                    (old.obsolete == candidate.obsolete && old.preview == preview && old.channel == channel &&
                        compareVersions(candidate.revision, old.revision) > 0)) packages[id] = candidate
            }
            require(packages.isNotEmpty())
            return AndroidCatalog(packages, licenses, timestamp)
        }

        private val digits = Regex("[0-9]+")
        fun compareVersions(left: String, right: String): Int {
            val a = digits.findAll(left).map { it.value.toLongOrNull() ?: 0L }.toList()
            val b = digits.findAll(right).map { it.value.toLongOrNull() ?: 0L }.toList()
            for (i in 0 until maxOf(a.size, b.size)) {
                val d = a.getOrElse(i) { 0L }.compareTo(b.getOrElse(i) { 0L })
                if (d != 0) return d
            }
            return left.compareTo(right)
        }
    }
}

/** Ties a reviewed operation to the exact runtime and setup directory shown in the dialog. */
internal data class ToolTarget(val runtime: String, val sdk: String, val arm64: Boolean)

internal data class PackagePlan(
    val target: ToolTarget,
    val packages: List<ToolPackage>,
    val migrate: Boolean,
    val repair: Boolean
) {
    val androidPackages = packages.filter { it.group != ToolGroup.JDK }
    val channel = packages.maxOfOrNull { it.channel } ?: 0
    val knownBytes = packages.sumOf { it.bytes ?: 0L }
    val dependencies = packages.flatMap { it.hostRequirements(target.arm64) }.distinct()

    init {
        require(packages.isNotEmpty() || migrate)
        require(packages.size <= 512 && packages.distinctBy { it.id }.size == packages.size)
        require(packages.all { it.supported(target.arm64) })
    }

    fun arguments(current: ToolTarget, api: Int, accepted: Boolean): List<String> {
        require(api == 2 && current == target)
        require(androidPackages.isEmpty() || accepted)
        return buildList {
            add("packages")
            add("--confirm")
            if (androidPackages.isNotEmpty()) add("--accept-licenses")
            if (migrate) add("--migrate")
            if (repair) add("--repair")
            add("--channel=$channel")
            addAll(packages.map { it.id })
        }
    }
}
