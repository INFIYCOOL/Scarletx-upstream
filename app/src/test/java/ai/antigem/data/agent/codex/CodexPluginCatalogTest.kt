package ai.antigem.data.agent.codex

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class CodexPluginCatalogTest {
    private fun plugin(path: String, remoteId: String) = parsePluginList(Json.parseToJsonElement("""
        {"marketplaces":[{"name":"catalog","path":$path,"plugins":[
          {"id":"test-android-apps@catalog","name":"test-android-apps","remotePluginId":$remoteId,
           "interface":{"displayName":"Test Android Apps"},"installed":false,"enabled":true}
        ]}]}
    """)).all.single()

    @Test fun remoteInstallUsesOpaqueBackendIdButUninstallKeepsConfigKey() {
        val p = plugin("null", "\"plugins~Plugin_example\"")
        assertEquals("test-android-apps@catalog", p.id)
        assertEquals("test-android-apps", p.name)
        assertEquals(Json.parseToJsonElement("""
            {"remoteMarketplaceName":"catalog","pluginName":"plugins~Plugin_example"}
        """), p.installParams())
    }

    @Test fun localInstallUsesNameEvenIfTheCatalogAlsoHasARemoteId() {
        val p = plugin("\"/opt/my catalog\"", "\"plugins~Plugin_example\"")
        assertEquals(Json.parseToJsonElement("""
            {"marketplacePath":"/opt/my catalog","pluginName":"test-android-apps"}
        """), p.installParams())
    }

    @Test fun legacyRemoteCatalogCanStillInstallByName() {
        for (id in listOf("null", "\"  \"")) {
            assertEquals(Json.parseToJsonElement("""
                {"remoteMarketplaceName":"catalog","pluginName":"test-android-apps"}
            """), plugin("null", id).installParams())
        }
    }
}
