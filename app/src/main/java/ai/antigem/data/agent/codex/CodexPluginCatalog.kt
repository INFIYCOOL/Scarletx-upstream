package ai.antigem.data.agent.codex

import ai.antigem.data.agent.opencode.a
import ai.antigem.data.agent.opencode.bool
import ai.antigem.data.agent.opencode.o
import ai.antigem.data.agent.opencode.str
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One plugin of a marketplace, from Codex' `plugin/list`. */
internal data class CxPlugin(
    val id: String,
    val name: String,
    val title: String,
    val description: String,
    val category: String?,
    val version: String?,
    val installed: Boolean,
    val enabled: Boolean,
    val marketplace: String,
    val marketplacePath: String?,
    val remotePluginId: String?
) {
    // The app-server forwards pluginName as the backend ID for remote installs.
    // Keep id (name@marketplace) intact for toggling, removal and list identity.
    fun installParams() = buildJsonObject {
        if (marketplacePath != null) {
            put("marketplacePath", marketplacePath)
            put("pluginName", name)
        } else {
            put("remoteMarketplaceName", marketplace)
            put("pluginName", remotePluginId ?: name) // older servers only supplied the name
        }
    }
}

internal data class CxMarketplace(val name: String, val title: String, val path: String?, val plugins: List<CxPlugin>)

internal data class CxPluginData(val marketplaces: List<CxMarketplace>, val loadErrors: List<String>) {
    val all: List<CxPlugin> = marketplaces.flatMap { it.plugins }.distinctBy { it.id }
}

internal fun parsePluginList(result: JsonElement): CxPluginData {
    val o = result as? JsonObject ?: return CxPluginData(emptyList(), emptyList())
    val markets = o.a("marketplaces").orEmpty().mapNotNull { m ->
        val mo = m as? JsonObject ?: return@mapNotNull null
        val name = mo.str("name") ?: return@mapNotNull null
        val path = mo.str("path")?.takeIf(String::isNotBlank)
        val plugins = mo.a("plugins").orEmpty().mapNotNull { p ->
            val po = p as? JsonObject ?: return@mapNotNull null
            val ui = po.o("interface")
            val pName = po.str("name") ?: return@mapNotNull null
            CxPlugin(
                id = po.str("id") ?: "$pName@$name",
                name = pName,
                title = ui.str("displayName") ?: pName,
                description = ui.str("shortDescription") ?: ui.str("longDescription") ?: "",
                category = ui.str("category"),
                version = po.str("localVersion") ?: po.str("version"),
                installed = po.bool("installed") == true,
                enabled = po.bool("enabled") != false,
                marketplace = name,
                marketplacePath = path,
                remotePluginId = po.str("remotePluginId")?.takeIf(String::isNotBlank)
            )
        }.distinctBy { it.id }
        CxMarketplace(name, mo.o("interface").str("displayName") ?: name, path, plugins)
    }.distinctBy { it.name } // marketplace and plugin rows are keyed by name / id: a repeat would crash the list
    val errors = o.a("marketplaceLoadErrors").orEmpty().mapNotNull { (it as? JsonObject)?.str("message") }
    return CxPluginData(markets, errors)
}
