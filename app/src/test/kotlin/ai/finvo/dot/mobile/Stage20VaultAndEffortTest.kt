package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotLocalComputeSandbox
import ai.finvo.dot.mobile.core.DotStandaloneEndpointConfig
import ai.finvo.dot.mobile.core.DotStandaloneToolNameCodec
import ai.finvo.dot.mobile.core.DotStandaloneToolPolicy
import ai.finvo.dot.mobile.core.DotVaultSecretEntry
import ai.finvo.dot.mobile.core.DotVaultSecurityGuard
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class Stage20VaultAndEffortTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun standaloneConfigDefaultsToMaxEffortAndBackwardCompatibleDecode() {
        val fresh = DotStandaloneEndpointConfig(enabled = true, apiKey = "sk-1234567890abcdef")
        assertEquals("fast", fresh.reasoningMode)
        assertEquals("max", fresh.reasoningEffort)
        assertEquals("max", fresh.effectiveReasoningEffort)
        assertEquals(DotStandaloneEndpointConfig.DEFAULT_FAST_MODEL, fresh.effectiveModel)

        val parsed = DotStandaloneEndpointConfig.parseConfigText("sk-testtoken1234567890")!!
        assertEquals("fast", parsed.reasoningMode)
        assertEquals("max", parsed.reasoningEffort)

        val legacyJson = """{"enabled":true,"useWhenMacOffline":true,"baseUrl":"","apiKey":"sk-abc1234567890123","model":"","reasoningMode":"fast"}"""
        val decoded = json.decodeFromString<DotStandaloneEndpointConfig>(legacyJson)
        assertEquals("max", decoded.reasoningEffort)
        assertEquals("max", decoded.effectiveReasoningEffort)
        assertFalse(decoded.preferStandaloneMode)

        val manualCfg = DotStandaloneEndpointConfig(enabled = true, preferStandaloneMode = true, apiKey = "sk-1234567890abcdef")
        val manualDecoded = json.decodeFromString<DotStandaloneEndpointConfig>(json.encodeToString(DotStandaloneEndpointConfig.serializer(), manualCfg))
        assertTrue(manualDecoded.preferStandaloneMode)

        assertNull(DotStandaloneEndpointConfig(reasoningEffort = "auto").effectiveReasoningEffort)
        assertEquals("none", DotStandaloneEndpointConfig(reasoningEffort = "none").effectiveReasoningEffort)
    }

    @Test
    fun localComputeSandboxEvaluatesArithmeticAndJsonAggregations() {
        val res = DotLocalComputeSandbox.evaluate("1250 * 0.16 + 40")
        assertTrue(res.ok)
        assertEquals("240", res.resultText)

        val agg = DotLocalComputeSandbox.evaluate(
            "sum(amount)",
            """{"items":[{"amount":10},{"amount":25},{"amount":55}]}"""
        )
        assertTrue(agg.ok)
        assertEquals("90", agg.resultText)

        val bad = DotLocalComputeSandbox.evaluate("10 / 0")
        assertFalse(bad.ok)
    }

    @Test
    fun vaultDomainAllowlistAndSentinelGatingEnforced() {
        assertEquals("slack", DotVaultSecurityGuard.detectPresetFromClipboard("xoxb-1234567890-abcdef")?.presetId)
        assertEquals("flomo_webhook", DotVaultSecurityGuard.detectPresetFromClipboard("https://flomoapp.com/iwh/MzAx/abc")?.presetId)

        val slack = DotVaultSecretEntry(
            id = "slack",
            displayName = "Slack",
            presetId = "slack",
            kind = "rest",
            allowedHosts = listOf("slack.com"),
            baseUrl = "https://slack.com/api",
            secretValue = "xoxb-super-secret-value-9988"
        )
        val okUri = DotVaultSecurityGuard.resolveAndValidateUrl(slack, "/conversations.list", mapOf("limit" to "20"))
        assertEquals("slack.com", okUri.host)

        assertThrows(SecurityException::class.java) {
            DotVaultSecurityGuard.resolveAndValidateUrl(slack, "https://evil-slack.com/api/auth.test")
        }
        assertThrows(SecurityException::class.java) {
            DotVaultSecurityGuard.resolveAndValidateUrl(slack, "https://slack.com.evil.com/api/auth.test")
        }
        assertThrows(IllegalStateException::class.java) {
            DotVaultSecurityGuard.resolveAndValidateUrl(slack, "https://slack.com@evil.com/api")
        }
        assertTrue(DotVaultSecurityGuard.isDisallowedCallerHeader("Authorization", slack))
        assertTrue(DotVaultSecurityGuard.isDisallowedCallerHeader("Cookie", slack))
        assertFalse(DotVaultSecurityGuard.isDisallowedCallerHeader("X-Request-Id", slack))

        assertFalse(DotVaultSecurityGuard.requiresSentinelConfirmForHttp(slack, "POST", URI("https://slack.com/api/conversations.history"), null))
        assertTrue(DotVaultSecurityGuard.requiresSentinelConfirmForHttp(slack, "POST", URI("https://slack.com/api/chat.postMessage"), """{"text":"hi"}"""))

        assertFalse(DotVaultSecurityGuard.requiresSentinelConfirmForMcp("list_tools", null))
        assertFalse(DotVaultSecurityGuard.requiresSentinelConfirmForMcp("call_tool", "search_memos"))
        assertTrue(DotVaultSecurityGuard.requiresSentinelConfirmForMcp("call_tool", "create_memo"))
        assertTrue(DotVaultSecurityGuard.requiresSentinelConfirmForMcp("call_tool", "unknown_op"))

        val fenced = DotVaultSecurityGuard.fenceUntrustedResponse("echo xoxb-super-secret-value-9988", "slack", listOf("xoxb-super-secret-value-9988"))
        assertFalse(fenced.contains("xoxb-super-secret-value-9988"))
        assertTrue(fenced.contains("[REDACTED_SECRET]"))
        assertTrue(slack.summary().maskedPreview.contains("••••"))
    }

    @Test
    fun standaloneWireToolNamesMatchStrictOpenAIPatternAndRoundTrip() {
        val allCanonical = DotStandaloneToolPolicy.readOnlyDeviceTools +
            DotStandaloneToolPolicy.directLightWriteTools +
            DotStandaloneToolPolicy.sentinelConfirmTools +
            DotStandaloneToolPolicy.standaloneNativeTools
        val seenWire = mutableSetOf<String>()
        for (canonical in allCanonical) {
            val wire = DotStandaloneToolNameCodec.toWireName(canonical)
            assertTrue("Wire tool name '$wire' must match ^[a-zA-Z0-9_-]+$", DotStandaloneToolNameCodec.isValidWireName(wire))
            assertFalse("Wire tool name '$wire' must not contain dots", wire.contains('.'))
            assertTrue("Duplicate wire tool name '$wire'", seenWire.add(wire))
            assertEquals(canonical, DotStandaloneToolNameCodec.toCanonicalName(wire))
            assertEquals(DotStandaloneToolPolicy.tier(canonical), DotStandaloneToolPolicy.tier(wire))
            assertEquals(DotStandaloneToolPolicy.displayTitle(canonical), DotStandaloneToolPolicy.displayTitle(wire))
        }
        assertEquals("calendar__query", DotStandaloneToolNameCodec.toWireName("calendar.query"))
        assertEquals("calendar.query", DotStandaloneToolNameCodec.toCanonicalName("calendar__query"))
    }

    @Test
    fun standaloneMessagesPersistAcrossBridgeSnapshotsAndWidgetUpdates() {
        val tmp = java.io.File.createTempFile("dot-solo-msg-test-", ".json")
        try {
            val store = ai.finvo.dot.mobile.core.DotStandaloneLocalStore(tmp)
            val soloUser = ai.finvo.dot.mobile.core.DotChatMessage(
                id = "solo-msg-u-1",
                role = "user",
                text = "帮我写一条 flomo",
                createdAt = "2026-12-01T05:10:00.000Z"
            )
            val confirmWidget = ai.finvo.dot.mobile.core.DotUIWidget(
                id = "wdg-local-vhttp-1",
                kind = "action_confirm",
                title = "授权调用 Slack",
                actionId = "local-vhttp-1",
                actionType = "local_vault_http",
                status = "pending"
            )
            val soloAst = ai.finvo.dot.mobile.core.DotChatMessage(
                id = "solo-msg-a-1",
                role = "assistant",
                text = "已为你备好 Slack 准奏卡。",
                tier = "tier_a",
                createdAt = "2026-12-01T05:10:04.200Z",
                widgets = listOf(confirmWidget)
            )
            store.appendMessage(soloUser)
            store.appendMessage(soloAst)
            store.updateWidgetStatus("local-vhttp-1", "executed", "已发送 Slack")

            val reloaded = ai.finvo.dot.mobile.core.DotStandaloneLocalStore(tmp)
            val persisted = reloaded.loadState().messages
            assertEquals(2, persisted.size)
            assertEquals("executed", persisted.last().widgets?.first()?.status)
            assertEquals("已发送 Slack", persisted.last().widgets?.first()?.receiptText)

            val bridgeEarlier = ai.finvo.dot.mobile.core.DotChatMessage(
                id = "msg-bridge-1",
                role = "assistant",
                text = "早安简报",
                createdAt = "2026-12-01T04:00:00.000Z"
            )
            val bridgeLater = ai.finvo.dot.mobile.core.DotChatMessage(
                id = "pro-bridge-2",
                role = "assistant",
                text = "14点会议链接仍缺失",
                createdAt = "2026-12-01T05:13:00.000Z"
            )
            val merged = ai.finvo.dot.mobile.core.DotStandaloneLocalStore.mergeMessages(
                listOf(bridgeEarlier, bridgeLater),
                persisted
            )
            assertEquals(listOf("msg-bridge-1", "solo-msg-u-1", "solo-msg-a-1", "pro-bridge-2"), merged.map { it.id })
        } finally {
            tmp.delete()
        }
    }
}
