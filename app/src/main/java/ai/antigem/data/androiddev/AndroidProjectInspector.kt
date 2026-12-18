package ai.antigem.data.androiddev

import java.util.Properties

internal data class ToolRequirement(val module: String, val id: String, val inferred: Boolean = false) {
    /** API 37 introduced a .0 suffix for the base platform. A minor request must match exactly. */
    fun resolve(known: Collection<String>): String {
        if (id in known || !id.startsWith("platforms;android-")) return id
        val version = id.substringAfter("android-")
        val alternate = when {
            version.endsWith(".0") -> id.removeSuffix(".0")
            version.all { it.isDigit() } -> "$id.0"
            else -> return id
        }
        return if (alternate in known) alternate else id
    }
}

internal data class AndroidProject(
    val root: String,
    val modules: Map<String, String>,
    val requirements: List<ToolRequirement>,
    val settings: Map<String, String>,
    val unresolved: Set<String>
) {
    fun requested(known: Collection<String>) = requirements.groupBy { it.resolve(known) }

    /** A path in one module cannot waive another module's side-by-side requirement. */
    fun usesCustomNdk(module: String) = "local.properties · ndk.dir" in settings ||
        "$module · ndkPath" in settings || "$module · ndkPath" in unresolved

    fun needsSdkPackage(id: String, claims: List<ToolRequirement>): Boolean = when (ToolGroup.parse(id)) {
        ToolGroup.NDK -> claims.any { !usesCustomNdk(it.module) }
        ToolGroup.CMAKE -> "local.properties · cmake.dir" !in settings
        else -> true
    }
}

/**
 * Best-effort static inspection. Never evaluates a Gradle script, runs the wrapper, reads signing files,
 * or follows a module path outside the selected project. Expressions we cannot establish stay unresolved.
 */
internal object AndroidProjectInspector {
    private val moduleName = Regex(""":[A-Za-z0-9_.-]+(?::[A-Za-z0-9_.-]+)*""")
    private val quoted = Regex("""["']([^"'$\r\n]+)["']""")
    private val comments = Regex("""("(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*')|//[^\n]*|/\*[\s\S]*?\*/""")
    private val included = Regex("""(?m)(?:^|[;{}])\s*include(?:\s*\(([^)]*)\)|[ \t]+([^\r\n;]+))""")
    private val relocation = Regex("""project\s*\(\s*["'](:[\w.:-]+)["']\s*\)\s*\.projectDir\s*=\s*(?:rootProject\.)?file\s*\(\s*["']([^"']+)["']\s*\)""")
    private val toml = Regex("""(?m)^\s*([\w.-]+)\s*=\s*["']([\w.-]+)["']""")
    private val catalogReference = Regex("""libs\.versions\.([\w.]+?)\.get\(\)""")
    private val numeric = Regex("""[0-9]+(?:\.[0-9]+)*""")
    private val appliedVersionFile = Regex("""(?m)^[ \t]*apply[ \t]+from:[ \t]*["']([^"'$\r\n]+)["'][ \t]*;?[ \t]*$""")
    private val sdkBlock = Regex("""(?:^|[\s;{])(?:android\.)?compileSdk\s*\{""")
    private val release = Regex("""\s*version\s*=\s*release\s*\(\s*([0-9]+|libs\.versions\.[\w.]+\.get\(\))\s*\)\s*(?:\{([^{}]{0,1024})\}\s*)?;?\s*\}""")
    private val level = Regex("""(minorApiLevel|sdkExtension)\s*=\s*(.+)""")
    private val gradleVersion = Regex("""/gradle-([0-9][0-9a-z.-]*)-(?:all|bin)\.zip(?:[?#].*)?$""")
    private val directAgp = Regex("""(?:com\.android\.tools\.build:gradle:|(?:com\.android\.(?:application|library)["']\s*\)?\s*version\s*["']))([0-9]+\.[0-9.]+(?:-[\w.]+)?)""")
    private val abi = Regex("""["'](arm64-v8a|armeabi-v7a|x86_64|x86|riscv64)["']""")

    private fun stripComments(text: String) = comments.replace(text) { it.groupValues[1].ifEmpty { " " } }
    private fun alias(name: String) = name.replace(Regex("[_.-]"), "")
    private fun safePath(path: String) = path.length <= 240 &&
        path.split('/').all { it != "." && it != ".." && it.matches(Regex("""[A-Za-z0-9_. -]+""")) }
    private fun properties(text: String?) = Properties().apply {
        if (text != null) runCatching { text.reader().use { load(it) } }
    }

    private fun field(text: String, name: String): String? =
        Regex("""(?:^|[\s;{])(?:android\.)?$name(?:[ \t]*=[ \t]*|[ \t]+|\s*\(\s*)([^\r\n;}]+)""", RegexOption.MULTILINE)
            .find(text)?.groupValues?.get(1)?.trim()

    private fun value(expression: String?, versions: Map<String, String>): String? {
        val raw = expression?.trim() ?: return null
        val literal = raw.removeSuffix(")").trim()
        return quoted.matchEntire(literal)?.groupValues?.get(1)
            ?: numeric.matchEntire(literal)?.value
            ?: catalogReference.matchEntire(raw)?.groupValues?.get(1)?.let { versions[alias(it)] }
    }

    /** Termux:X11 shares a literal ext value between modules through version.gradle.
     * Only inspect a single direct, project-local version file. Never evaluate Groovy or follow imports. */
    private suspend fun appliedNdk(
        code: String, name: String, base: String, module: String, read: suspend (String) -> String?
    ): String? {
        if (!name.matches(Regex("""[A-Za-z_]\w{0,99}"""))) return null
        val path = appliedVersionFile.findAll(code).singleOrNull()?.groupValues?.get(1) ?: return null
        if (path.length > 240 || path.substringAfterLast('/') !in setOf("version.gradle", "versions.gradle")) return null
        val parts = module.split('/').filter { it.isNotEmpty() }.toMutableList()
        for (part in path.split('/')) when (part) {
            "." -> continue
            ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.lastIndex)
            else -> if (safePath(part)) parts.add(part) else return null
        }
        val versionFile = read("$base/${parts.joinToString("/")}") ?: return null
        val declaration = Regex("""(?m)^[ \t]*ext\.$name[ \t]*=[ \t]*([^\r\n;]+)""")
        val raw = declaration.findAll(stripComments(versionFile)).singleOrNull()?.groupValues?.get(1) ?: return null
        return quoted.matchEntire(raw.trim())?.groupValues?.get(1)
    }

    /** A dynamic minor API or extension cannot be satisfied by silently selecting the base platform. */
    private fun platform(code: String, compile: String?, block: MatchResult?, versions: Map<String, String>): String? {
        var minor = field(code, "compileSdkMinor")
        var extension = field(code, "compileSdkExtension")
        val api = if (block == null) {
            value(compile, versions)?.removePrefix("android-") ?: return null
        } else {
            if (minor != null || extension != null || (compile != null && !compile.startsWith('{'))) return null
            val spec = release.matchAt(code, block.range.last + 1) ?: return null
            for (line in spec.groupValues[2].split(';', '\n', '\r')) {
                if (line.isBlank()) continue
                val part = level.matchEntire(line.trim()) ?: return null
                when (part.groupValues[1]) {
                    "minorApiLevel" -> if (minor == null) minor = part.groupValues[2] else return null
                    "sdkExtension" -> if (extension == null) extension = part.groupValues[2] else return null
                }
            }
            value(spec.groupValues[1], versions)?.toIntOrNull()?.toString() ?: return null
        }
        val base = if (minor == null) api else {
            if (api.toIntOrNull() == null) return null
            val n = value(minor, versions)?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
            "$api.$n"
        }
        if (extension == null) return "android-$base"
        val ext = value(extension, versions)?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        return "android-$base-ext$ext"
    }

    suspend fun inspect(folder: String, read: suspend (String) -> String?): AndroidProject? {
        if (folder.isBlank()) return null
        val root = folder.trimEnd('/')
        suspend fun script(dir: String, type: String) = (read("$dir/$type.gradle.kts") ?: read("$dir/$type.gradle"))?.let(::stripComments)
        var base = root
        var settings = script(base, "settings")
        var main = script(base, "build")
        if (settings == null && main == null) {
            base = "$root/android"
            settings = script(base, "settings")
            main = script(base, "build")
            if (settings == null && main == null) return null
        }
        val requirements = linkedSetOf<ToolRequirement>()
        val pending = linkedSetOf<String>()
        val detail = linkedMapOf<String, String>()
        val modules = linkedMapOf(":" to "")
        for (match in included.findAll(settings.orEmpty())) {
            val names = match.groupValues.drop(1).joinToString("")
            for (m in quoted.findAll(names)) {
                val name = m.groupValues[1]
                val dir = name.removePrefix(":").replace(':', '/')
                if (modules.size >= 100 || !moduleName.matches(name) || !safePath(dir)) {
                    pending += "settings.gradle · include"
                    continue
                }
                modules[name] = dir
            }
            if (quoted.replace(names, "").any { !it.isWhitespace() && it != ',' }) pending += "settings.gradle · include"
        }
        val moved = mutableSetOf<String>()
        for (m in relocation.findAll(settings.orEmpty())) {
            val (module, dir) = m.destructured
            if (module !in modules) continue
            if (safePath(dir)) {
                modules[module] = dir
                moved += module
            } else {
                modules.remove(module)
                pending += "$module · projectDir"
            }
        }
        // A non-literal projectDir must not accidentally pick up a sibling with the default name.
        val redirects = Regex("""project\s*\(\s*["'](:[\w.:-]+)["']\s*\)\s*\.projectDir\s*=""")
        for (m in redirects.findAll(settings.orEmpty())) {
            val module = m.groupValues[1]
            if (module !in moved && modules.remove(module) != null) pending += "$module · projectDir"
        }
        val catalog = read("$base/gradle/libs.versions.toml").orEmpty()
        val versionTable = catalog.substringAfter("[versions]", "").substringBefore("\n[")
        val versions = toml.findAll(versionTable).associate { alias(it.groupValues[1]) to it.groupValues[2] }
        val plugin = catalog.lineSequence().firstOrNull {
            !it.trimStart().startsWith('#') && Regex("""id\s*=\s*["']com\.android\.(application|library)["']""").containsMatchIn(it)
        }.orEmpty()
        val agpRef = Regex("""version\.ref\s*=\s*["']([\w.-]+)["']""").find(plugin)?.groupValues?.get(1)
        val declaredAgp = directAgp.find(settings.orEmpty() + "\n" + main.orEmpty())?.groupValues?.get(1)
            ?: agpRef?.let { versions[alias(it)] }
        if (declaredAgp != null) detail["AGP"] = declaredAgp
        val wrapper = properties(read("$base/gradle/wrapper/gradle-wrapper.properties"))
        gradleVersion.find(wrapper.getProperty("distributionUrl", ""))?.let { detail["Gradle"] = it.groupValues[1] }
        for ((file, keys) in mapOf(
            "local.properties" to listOf("sdk.dir", "ndk.dir", "cmake.dir"),
            "gradle.properties" to listOf("android.builder.sdkDownload", "org.gradle.java.home",
                "org.gradle.java.installations.auto-download", "android.aapt2FromMavenOverride")
        )) {
            val props = properties(read("$base/$file"))
            for (key in keys) props.getProperty(key)?.takeIf { it.isNotBlank() }?.let {
                detail["$file · $key"] = it.take(512)
            }
        }

        for ((module, relative) in modules) {
            val code = if (relative.isEmpty()) main else script("$base/$relative", "build")
            if (code == null) {
                if (relative.isNotEmpty()) pending += "$module · build.gradle"
                continue
            }
            fun add(key: String, group: ToolGroup, version: String?, inferred: Boolean = false) {
                val id = version?.let(group::id)
                if (id == null) pending += "$module · $key" else requirements += ToolRequirement(module, id, inferred)
            }
            val compile = field(code, "compileSdk(?:Version)?")
            val block = sdkBlock.find(code)
            val hasCompileSdk = compile != null || block != null
            val agp = directAgp.find(code)?.groupValues?.get(1) ?: declaredAgp
            if (agp != null) detail.putIfAbsent("AGP", agp)
            if (hasCompileSdk) {
                add("compileSdk", ToolGroup.PLATFORM, platform(code, compile, block, versions))
            } else if (Regex("""\bcompileSdk\b|\bcom\.android\.(application|library)\b""").containsMatchIn(code) &&
                Regex("""\bandroid\s*\{""").containsMatchIn(code)) pending += "$module · compileSdk"
            val buildTools = field(code, "buildToolsVersion")
            if (buildTools != null) add("buildToolsVersion", ToolGroup.BUILD_TOOLS, value(buildTools, versions))
            else if (hasCompileSdk && agp == "9.5.1") {
                // A documented default, kept separate from explicit module requirements.
                add("AGP 9.5.1", ToolGroup.BUILD_TOOLS, "36.0.0", inferred = true)
            } else if (hasCompileSdk) pending += "$module · buildToolsVersion (AGP)"
            val ndk = field(code, "ndkVersion")
            val path = field(code, "ndkPath")
            if (path != null) {
                val literal = value(path, versions)
                if (literal == null) pending += "$module · ndkPath" else detail["$module · ndkPath"] = literal.take(512)
            }
            if (ndk != null) add("ndkVersion", ToolGroup.NDK,
                value(ndk, versions) ?: appliedNdk(code, ndk, base, relative, read))
            else if (path == null && "externalNativeBuild" in code) pending += "$module · ndkVersion"
            val cmakeBlocks = Regex("""\bcmake\s*\{([^{}]*)}""").findAll(code).map { it.groupValues[1] }.toList()
            if (cmakeBlocks.isNotEmpty()) {
                val expression = cmakeBlocks.firstNotNullOfOrNull { field(it, "version") }
                add("cmake.version", ToolGroup.CMAKE, value(expression, versions))
            }
            val jvm = Regex("""(?:jvmToolchain|JavaLanguageVersion\.of)\s*\(\s*([^)\n]+)\)""")
            for (m in jvm.findAll(code)) add("Java toolchain", ToolGroup.JDK, value(m.groupValues[1], versions))
            for (property in listOf("sourceCompatibility", "targetCompatibility")) {
                val level = field(code, property)?.removePrefix("JavaVersion.VERSION_")?.removePrefix("1_")?.toIntOrNull()
                if (level != null) detail["$module · $property"] = level.toString()
            }
            val filters = code.lineSequence().filter { "abiFilters" in it }.toList()
            val abis = filters.flatMap { line -> abi.findAll(line).map { it.groupValues[1] } }.distinct()
            if (abis.isNotEmpty()) detail["$module · abiFilters"] = abis.joinToString()
            if (filters.any { "if " in it || "if(" in it || "$" in it }) pending += "$module · abiFilters"
        }
        return AndroidProject(base, modules, requirements.toList(), detail, pending)
    }
}
