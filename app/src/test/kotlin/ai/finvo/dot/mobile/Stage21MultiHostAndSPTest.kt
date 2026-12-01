package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotMultiHostStorePayload
import ai.finvo.dot.mobile.core.DotSavedConnection
import ai.finvo.dot.mobile.core.DotSuperProductivityStatus
import ai.finvo.dot.mobile.core.DotVaultPresetCatalog
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage21MultiHostAndSPTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun multiHostStorePayloadUpsertPrimaryFailoverAndRemove() {
        val mbp = DotSavedConnection(
            deviceName = "MacBook Pro",
            token = "0123456789abcdef0123456789abcdef",
            lanUrl = "http://192.168.1.10:58471",
            remoteUrl = "https://mbp.example.com"
        )
        val mini = DotSavedConnection(
            deviceName = "Mac Mini",
            token = "fedcba9876543210fedcba9876543210",
            lanUrl = "http://192.168.1.20:58471",
            remoteUrl = "https://mini.example.com"
        )

        var store = DotMultiHostStorePayload()
        store = store.upsert(mbp, makeActive = true)
        assertEquals(1, store.connections.size)
        assertEquals("MacBook Pro", store.activeConnection?.deviceName)

        store = store.upsert(mini, makeActive = true)
        assertEquals(2, store.connections.size)
        assertEquals("Mac Mini", store.activeConnection?.deviceName)

        val backups = store.failoverCandidates(excludingHostId = mbp.stableHostId)
        assertEquals(listOf("Mac Mini"), backups.map { it.deviceName })

        store = store.setPrimary(mini.stableHostId)
        assertEquals("Mac Mini", store.connections.first().deviceName)

        store = store.remove(mini.stableHostId)
        assertEquals(1, store.connections.size)
        assertEquals("MacBook Pro", store.activeConnection?.deviceName)
    }

    @Test
    fun superProductivityMcpPresetAndStatusDecode() {
        val preset = DotVaultPresetCatalog.preset("super_productivity_mcp")
        assertNotNull(preset)
        assertEquals("mcp", preset?.kind)
        assertEquals("super_productivity", preset?.defaultAlias)

        val raw = """
            {
              "ok": true,
              "reachable": true,
              "rendererReady": true,
              "authRequired": false,
              "todayCount": 3,
              "config": {
                "configured": true,
                "enabled": true,
                "baseUrl": "http://127.0.0.1:3876",
                "hasToken": true,
                "tokenPreview": "sp_••••xyz"
              }
            }
        """.trimIndent()
        val decoded = json.decodeFromString<DotSuperProductivityStatus>(raw)
        assertTrue(decoded.reachable)
        assertEquals(3, decoded.todayCount)
        assertEquals(true, decoded.config?.hasToken)
    }
}
