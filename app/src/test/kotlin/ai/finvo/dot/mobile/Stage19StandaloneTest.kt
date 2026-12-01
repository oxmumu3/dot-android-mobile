package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotStandaloneEndpointConfig
import ai.finvo.dot.mobile.core.DotStandaloneLocalStore
import ai.finvo.dot.mobile.core.DotStandalonePublicWebGuard
import ai.finvo.dot.mobile.core.DotStandaloneStreamAccumulator
import ai.finvo.dot.mobile.core.DotStandaloneToolPolicy
import ai.finvo.dot.mobile.core.DotStandaloneToolTier
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Base64
import java.util.UUID

class Stage19StandaloneTest {
    @Test
    fun endpointValidationAndPasteParsing() {
        assertEquals("https://api.example.com", DotStandaloneEndpointConfig.validateBaseUrl("https://api.example.com/"))
        assertNull(DotStandaloneEndpointConfig.validateBaseUrl("http://api.example.com/v1"))
        assertEquals("http://192.168.1.50:11434/v1", DotStandaloneEndpointConfig.validateBaseUrl("http://192.168.1.50:11434/v1"))

        val cfg = DotStandaloneEndpointConfig(enabled = true, baseUrl = "https://api.example.com", apiKey = "sk-test", model = "chat-v1")
        assertTrue(cfg.isReady)
        assertEquals("https://api.example.com/v1/chat/completions", cfg.chatCompletionsUrl)

        val rawJson = """{"baseUrl":"https://api.example.com/v1","apiKey":"sk-abc","model":"chat-main","label":"主力接口"}"""
        val fromJson = DotStandaloneEndpointConfig.parseConfigText(rawJson)
        assertEquals("chat-main", fromJson?.model)
        assertEquals("主力接口", fromJson?.displayLabel)

        val uri = "dot-endpoint://" + Base64.getEncoder().encodeToString(rawJson.toByteArray(Charsets.UTF_8))
        assertEquals("sk-abc", DotStandaloneEndpointConfig.parseConfigText(uri)?.apiKey)

        val lines = "https://api.example.com/v1\nsk-lines\nchat-fast"
        assertEquals("chat-fast", DotStandaloneEndpointConfig.parseConfigText(lines)?.model)

        val bareKey = DotStandaloneEndpointConfig.parseConfigText("sk-1234567890abcdef123456")
        assertNotNull(bareKey)
        assertTrue(bareKey!!.isReady)
        assertTrue(bareKey.supportsStandardToolSuite)
        assertNotNull(bareKey.toolSearchUrl)
        assertNotNull(bareKey.toolFetchUrl)
        assertNotNull(bareKey.filesUploadUrl)
        assertNotNull(bareKey.toolAsrUrl)
        assertNotNull(bareKey.toolTtsUrl)
        assertEquals(DotStandaloneToolTier.STANDALONE_NATIVE, DotStandaloneToolPolicy.tier("web_search"))
    }

    @Test
    fun toolPolicySplitsDirectLightWritesAndSentinelConfirms() {
        assertEquals(DotStandaloneToolTier.READ_ONLY, DotStandaloneToolPolicy.tier("calendar.query"))
        assertEquals(DotStandaloneToolTier.DIRECT_LIGHT_WRITE, DotStandaloneToolPolicy.tier("calendar.create"))
        assertEquals(DotStandaloneToolTier.DIRECT_LIGHT_WRITE, DotStandaloneToolPolicy.tier("alarms.create"))
        assertEquals(DotStandaloneToolTier.DIRECT_LIGHT_WRITE, DotStandaloneToolPolicy.tier("alarms.timer"))
        assertEquals(DotStandaloneToolTier.SENTINEL_CONFIRM, DotStandaloneToolPolicy.tier("calendar.update"))
        assertEquals(DotStandaloneToolTier.SENTINEL_CONFIRM, DotStandaloneToolPolicy.tier("calendar.delete"))
        assertEquals(DotStandaloneToolTier.SENTINEL_CONFIRM, DotStandaloneToolPolicy.tier("shortcuts.run"))
        assertEquals(DotStandaloneToolTier.SENTINEL_CONFIRM, DotStandaloneToolPolicy.tier("combo.execute"))
        assertEquals(DotStandaloneToolTier.STANDALONE_NATIVE, DotStandaloneToolPolicy.tier("manage_local_memory"))
    }

    @Test
    fun sseAccumulatorParsesTextReasoningAndFragmentedToolCalls() {
        val acc = DotStandaloneStreamAccumulator()
        val lines = listOf(
            """data: {"choices":[{"delta":{"reasoning_content":"先查日历"}}]}""",
            """data: {"choices":[{"delta":{"content":"好的，"}}]}""",
            """data: {"choices":[{"delta":{"content":"马上看。"}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"id":"call_9","function":{"name":"calendar.","arguments":"{\"days\":"}}]}}]}""",
            """data: {"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"name":"query","arguments":"5}"}}]}}]}""",
            "data: [DONE]"
        )
        var done = false
        for (line in lines) {
            val evt = acc.ingest(line)
            if (evt?.isDone == true) done = true
        }
        assertTrue(done)
        assertEquals("好的，马上看。", acc.content)
        assertEquals("先查日历", acc.reasoningContent)
        val calls = acc.finalizedToolCalls()
        assertEquals(1, calls.size)
        assertEquals("calendar.query", calls[0].name)
        assertEquals(5, calls[0].decodedArguments()["days"]?.jsonPrimitive?.intOrNull)
    }

    @Test
    fun ssrfGuardBlocksPrivateHostsAndFencesHtml() {
        assertNull(DotStandalonePublicWebGuard.validatePublicUrl("http://127.0.0.1:58471/api/health"))
        assertNull(DotStandalonePublicWebGuard.validatePublicUrl("http://localhost:8080"))
        assertNull(DotStandalonePublicWebGuard.validatePublicUrl("http://169.254.169.254/latest/meta-data"))
        assertNull(DotStandalonePublicWebGuard.validatePublicUrl("http://192.168.1.1"))
        assertNull(DotStandalonePublicWebGuard.validatePublicUrl("http://100.64.0.1"))
        assertNotNull(DotStandalonePublicWebGuard.validatePublicUrl("https://example.com/post"))

        val fenced = DotStandalonePublicWebGuard.stripHtmlAndFence(
            "<html><script>evil()</script><body><h1>标题</h1><p>正文</p></body></html>",
            "https://example.com/post"
        )
        assertTrue(fenced.startsWith("<untrusted_external_data source=\"https://example.com/post\">"))
        assertTrue(fenced.contains("标题 正文"))
        assertFalse(fenced.contains("evil()"))
    }

    @Test
    fun localStoreEnforcesQuotedInAndMergePayload() {
        val tmp = File(System.getProperty("java.io.tmpdir"), "dot-s19-android-${UUID.randomUUID()}.json")
        try {
            val store = DotStandaloneLocalStore(tmp)
            assertTrue(store.addOrUpdateMemory("working_style", "只喝美式", "只喝美式", "今天三点开会").isFailure)
            val memRes = store.addOrUpdateMemory("working_style", "下午三点后不喝咖啡", "下午三点后不喝咖啡", "记住我下午三点后不喝咖啡")
            assertTrue(memRes.isSuccess)
            val mem = memRes.getOrThrow()
            assertTrue(store.buildMemoryEnvelope().contains("下午三点后不喝咖啡"))

            val doc = store.saveDocument("复盘纪要", "# 复盘\n\n完整内容")
            val payload = store.buildPendingMergePayload()
            assertNotNull(payload)
            assertEquals(1, payload!!.memories.size)
            assertEquals(1, payload.documents.size)

            store.markMerged(setOf(mem.id), setOf(doc.id))
            assertNull(store.buildPendingMergePayload())
        } finally {
            tmp.delete()
        }
    }
}
