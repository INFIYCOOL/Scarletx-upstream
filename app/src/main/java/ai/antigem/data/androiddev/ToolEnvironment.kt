package ai.antigem.data.androiddev

internal data class PathVariable(val state: String, val value: String? = null)
internal data class SearchPath(val path: String, val exists: Boolean, val duplicate: Boolean)
internal data class CommandLocation(val name: String, val path: String, val resolved: String)
internal data class InstalledTool(
    val id: String,
    val revision: String,
    val path: String,
    val binary: String,
    val state: String,
    val reported: String
) {
    val ready: Boolean get() = state == "present"
}

internal enum class EnvironmentSource { SHELL, PROOT, ADEV, BRIDGE }

internal class ToolEnvironment private constructor(
    val meta: Map<String, String>,
    val names: List<String>,
    val variables: Map<String, PathVariable>,
    val paths: List<SearchPath>,
    val commands: List<CommandLocation>,
    val packages: Map<String, InstalledTool>,
    val availableJdks: Set<String>,
    val gradleProperties: Map<String, String>,
    val hostTools: Map<String, String>,
    val savedTools: Set<String>
) {
    val freeBytes = meta["freeKiB"]?.toLongOrNull()?.takeIf { it in 0..Long.MAX_VALUE / 1024 }?.times(1024)
    val sdk = meta["sdk"]
    val hasCommandLine = meta["commandLine"] == "ready"
    val legacyOverride = meta["policy"] == "legacy"
    val hasJava = packages.values.any { it.ready && ToolGroup.parse(it.id) == ToolGroup.JDK && it.id.substringAfter(';').toInt() >= 17 }
    val ready = packages.filterValues { it.ready }.keys

    /** A local resource-link test failed on these platforms. A per-command override can still work. */
    fun warnSystemAapt2(project: AndroidProject?): Boolean {
        if (project == null || meta["systemAapt2"] != "2.19-debian") return false
        val key = "android.aapt2FromMavenOverride"
        val configured = gradleProperties[key] ?: project.settings["gradle.properties · $key"]
        return configured == "/usr/bin/aapt2" && project.requirements.any {
            it.id.startsWith("platforms;android-") &&
                (it.id.substringAfter("android-").takeWhile(Char::isDigit).toIntOrNull() ?: 0) >= 36
        }
    }

    companion object {
        private val named = Regex("[A-Za-z_][A-Za-z0-9_]{0,127}")
        private val allowed = setOf("HOME", "PREFIX", "JAVA_HOME", "ANDROID_HOME", "ANDROID_SDK_ROOT",
            "ANDROID_USER_HOME", "ANDROID_NDK_HOME", "ANDROID_NDK_ROOT", "NDK_HOME", "GRADLE_HOME",
            "GRADLE_USER_HOME", "CMAKE_HOME", "FLUTTER_ROOT", "GOPATH", "GOROOT", "CARGO_HOME", "TMPDIR",
            "XDG_RUNTIME_DIR", "DISPLAY")
        private val display = Regex(""":[0-9]{1,5}(?:\.[0-9]{1,5})?""")
        private val metaKeys = setOf("arch", "cwd", "user", "os", "osId", "osVersion", "aptLlvm", "sdk", "gradle", "freeKiB", "policy",
            "commandLine", "cliRevision", "wrapper", "launcher", "sdkDownload", "javaDownload", "systemAapt2",
            "systemCmake", "profile", "profileDigest", "sdkDirectory", "flutter", "node", "base", "adb", "flutter-release")
        private val propertyKeys = setOf("android.builder.sdkDownload", "org.gradle.java.home",
            "org.gradle.java.installations.auto-download", "android.aapt2FromMavenOverride", "org.gradle.vfs.watch")

        /** Ignore shell banners and unknown records. Incomplete probes are not an empty SDK. */
        fun parse(lines: List<String>): ToolEnvironment? {
            val meta = mutableMapOf<String, String>()
            val names = sortedSetOf<String>()
            val variables = linkedMapOf<String, PathVariable>()
            val pathSet = mutableSetOf<String>()
            val paths = mutableListOf<SearchPath>()
            val commands = mutableListOf<CommandLocation>()
            val packages = linkedMapOf<String, InstalledTool>()
            val jdks = mutableSetOf<String>()
            val props = mutableMapOf<String, String>()
            val tools = mutableMapOf<String, String>()
            val saved = linkedSetOf<String>()
            var completed = false
            for (line in lines) {
                if (!line.startsWith("AGV\t") || line.length > 16_384 || "://" in line) continue
                val parts = line.split('\t')
                if (parts[1] == "END") { completed = true; break }
                val key = parts.getOrNull(2) ?: continue
                val v = parts.getOrNull(3).orEmpty()
                when (parts[1]) {
                    "META" -> if (key in metaKeys) meta[key] = v
                    "NAME" -> if (named.matches(key)) names += key
                    "VAR" -> if (key in allowed) {
                        val path = parts.getOrNull(4)?.takeIf {
                            if (key == "DISPLAY") v == "present" && display.matches(it)
                            else it.startsWith("/") && v in setOf("dir", "absent")
                        }
                        variables[key] = PathVariable(v, path)
                    }
                    "PATH" -> if (v.isNotEmpty()) paths += SearchPath(v, key == "dir", !pathSet.add(v))
                    "TOOL" -> if (named.matches(key.replace('-', '_')) && v.isNotEmpty())
                        commands += CommandLocation(key, v, parts.getOrNull(4).orEmpty())
                    "PKG" -> if (ToolGroup.parse(key) != null && parts.size >= 7)
                        packages[key] = InstalledTool(key, v, parts[4], parts[5], parts[6], parts.getOrNull(7).orEmpty())
                    "APT" -> ToolGroup.JDK.id(key)?.let { jdks += it }
                    "PROP" -> if (key in propertyKeys) props[key] = v
                    "SAVED" -> if (key in setOf("sdk", "flutter", "node") || ToolGroup.parse(key) != null) saved += key
                    "HOST" -> if (key.startsWith("/")) tools[key] = v
                }
            }
            if (!completed || meta["arch"].isNullOrBlank()) return null
            return ToolEnvironment(meta, names.toList(), variables, paths, commands, packages, jdks, props, tools, saved)
        }
    }
}

internal data class PackageRow(
    val id: String,
    val offer: ToolPackage?,
    val installed: InstalledTool?,
    val requested: List<ToolRequirement>,
    val missingLlvm: Int? = null
) {
    val group = requireNotNull(ToolGroup.parse(id))
    fun supported(arm64: Boolean) = offer?.supported(arm64) != false && (!arm64 || missingLlvm == null)
    fun selectable(arm64: Boolean, repair: Boolean) = offer != null && supported(arm64) &&
        (installed == null || !installed.ready || repair)
}

/** Merge by ID, never by component. A new catalog cannot conceal an installed or requested revision. */
internal class ToolInventory(
    val target: ToolTarget,
    val environment: ToolEnvironment,
    val catalog: AndroidCatalog,
    val project: AndroidProject?
) {
    val offers = catalog.packages + environment.availableJdks.associateWith { ToolPackage(it) }
    private val known = offers.keys + environment.packages.keys
    val requested = project?.requested(known).orEmpty()
    private val llvm = environment.meta["aptLlvm"]?.split(',')
    val rows = (known + requested.keys).map { id ->
        val offer = offers[id]
        val missing = offer?.armLlvm?.takeIf { target.arm64 && offer.group == ToolGroup.NDK &&
            llvm != null && it.toString() !in llvm }
        PackageRow(id, offer, environment.packages[id], requested[id].orEmpty(), missing)
    }.sortedWith { a, b ->
        val group = a.group.compareTo(b.group)
        if (group != 0) group else AndroidCatalog.compareVersions(b.id, a.id)
    }
    val sdkConflict = project?.settings?.get("local.properties · sdk.dir")?.let { it.trimEnd('/') != target.sdk } == true
    val explicitNdkPath = project?.let { model ->
        "local.properties · ndk.dir" in model.settings || (model.settings.keys + model.unresolved).any { it.endsWith(" · ndkPath") }
    } == true

    fun missingProjectSelection(includePreview: Boolean, includeObsolete: Boolean): Set<String> = rows.filter { row ->
        row.requested.isNotEmpty() && row.installed == null && row.selectable(target.arm64, false) &&
            (includePreview || row.offer?.preview == false) && (includeObsolete || row.offer?.obsolete == false) &&
            (!sdkConflict || row.group == ToolGroup.JDK) && project?.needsSdkPackage(row.id, row.requested) != false
    }.mapTo(linkedSetOf()) { it.id }

    fun plan(ids: Set<String>, migrate: Boolean, repair: Boolean): PackagePlan? {
        if (ids.isEmpty() && !migrate) return null
        val chosen = rows.filter { it.id in ids && it.selectable(target.arm64, repair) }.mapNotNull { it.offer }
        if (chosen.size != ids.size || (migrate && !environment.legacyOverride)) return null
        return PackagePlan(target, chosen, migrate, repair || chosen.any { it.id in environment.packages })
    }

    fun issue(plan: PackagePlan): PlanIssue? {
        if (target != plan.target || environment.sdk != target.sdk) return PlanIssue.TARGET
        if (environment.freeBytes?.let { plan.knownBytes > it } == true) return PlanIssue.SPACE
        if (plan.androidPackages.isEmpty() && !plan.migrate) return null
        if (environment.meta["commandLine"] == "incompatible" ||
            (environment.hasCommandLine && plan.packages.any { it.id == ToolGroup.BOOTSTRAP } &&
                environment.meta["cliRevision"] != ToolGroup.BOOTSTRAP.substringAfter(';'))) return PlanIssue.COMMAND_CONFLICT
        if (!environment.hasCommandLine && plan.packages.none { it.id == ToolGroup.BOOTSTRAP }) return PlanIssue.BOOTSTRAP
        if (!environment.hasJava && plan.packages.none { it.group == ToolGroup.JDK && it.version.toInt() >= 17 }) return PlanIssue.JAVA
        if (environment.legacyOverride && !plan.migrate) return PlanIssue.MIGRATE
        if (environment.meta["policy"] == "custom" && plan.packages.any { it.id == ToolGroup.BOOTSTRAP }) return PlanIssue.CUSTOM
        if (plan.androidPackages.any { catalog.licenses[it.license].isNullOrBlank() }) return PlanIssue.LICENSE
        return null
    }
}

internal enum class PlanIssue { TARGET, SPACE, COMMAND_CONFLICT, BOOTSTRAP, JAVA, MIGRATE, CUSTOM, LICENSE }

/** Match only the simple Android launcher commands used by our templates. Custom shell code remains user code. */
internal object AndroidBuildCheck {
    private val managed = Regex("""^adev\s+['"]?(?:(?:\./)?gradlew['"]?(?:\s|$)|flutter\s+(?:build|run)['"]?(?:\s|$))""")
    fun managed(command: String) = managed.containsMatchIn(command.trimStart())

    fun missing(project: AndroidProject?, env: ToolEnvironment): List<String> {
        val result = linkedSetOf<String>()
        if (!env.hasCommandLine) result += ToolGroup.BOOTSTRAP
        val needs = project?.requested(env.packages.keys).orEmpty()
        for ((id, claims) in needs) {
            if (project?.needsSdkPackage(id, claims) == false) continue
            if (id !in env.ready) result += id
        }
        return result.toList()
    }

    fun downloadDisabled(command: String, env: ToolEnvironment, project: AndroidProject? = null): Boolean {
        val flags = command.split(Regex("""\s+""")).map { it.trim('\'', '"') }
        fun disabled(property: String, meta: String, vararg forms: String): Boolean {
            val settings = flags.filter { value -> forms.any { value.startsWith("$it$property=") } }
            if (settings.isNotEmpty()) return settings.all { it.substringAfter('=') == "false" }
            if (meta == "javaDownload" && env.meta[meta] == "false") return true
            return (env.gradleProperties[property] ?: project?.settings?.get("gradle.properties · $property") ?: env.meta[meta]) == "false"
        }
        return disabled("android.builder.sdkDownload", "sdkDownload", "-P", "-Dorg.gradle.project.") &&
            disabled("org.gradle.java.installations.auto-download", "javaDownload", "-D", "-P")
    }
}
