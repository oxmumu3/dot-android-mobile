package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotAgentToolStep
import ai.finvo.dot.mobile.core.DotColleagueToolSummary
import ai.finvo.dot.mobile.core.DotDashboardSnapshot
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage16ExperienceTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun decodesLegacySnapshotSafelyWithoutStage16Fields() {
        val raw = """
            {
              "generatedAt": "2026-11-28T00:00:00Z",
              "deviceName": "MacBook-Pro"
            }
        """.trimIndent()
        val snap = json.decodeFromString<DotDashboardSnapshot>(raw)
        assertTrue(snap.firstAha.proposals.isEmpty())
        assertTrue(snap.workstreams.isEmpty())
        assertTrue(snap.recentOutputs.isEmpty())
    }

    @Test
    fun decodesProposalsWorkstreamsAndOutputs() {
        val raw = """
            {
              "generatedAt": "2026-11-28T00:00:00Z",
              "deviceName": "MacBook-Pro",
              "firstAha": {
                "headline": "已连接",
                "proposals": [{
                  "id": "prop-1",
                  "title": "替你盯着「Alpha」每日进展",
                  "observation": "刚读到近期记录",
                  "offer": "每天 09:00 巡检",
                  "requirementLabel": "已读工作区",
                  "actionKind": "routine",
                  "workspaceTitle": "Alpha",
                  "accepted": false
                }]
              },
              "workstreams": [{
                "id": "ws-alpha",
                "workspaceTitle": "Alpha",
                "wikiKey": "project/alpha",
                "summary": "产品发布与合规工作线",
                "activeRoutineCount": 1,
                "outputCount": 2
              }],
              "recentOutputs": [{
                "id": "out-doc-1",
                "kind": "document",
                "title": "Alpha 发布核查清单",
                "workspaceTitle": "Alpha",
                "wordCount": 900
              }]
            }
        """.trimIndent()
        val snap = json.decodeFromString<DotDashboardSnapshot>(raw)
        assertEquals(1, snap.firstAha.proposals.size)
        assertEquals("Alpha", snap.firstAha.proposals.first().workspaceTitle)
        assertEquals("project/alpha", snap.workstreams.first().wikiKey)
        assertEquals("文档", snap.recentOutputs.first().kindLabel)
    }

    @Test
    fun colleagueToolSummaryHidesTechnicalDetailsWhenCollapsed() {
        val running = listOf(
            DotAgentToolStep(id = "1", label = "翻阅工作区", status = "done", detail = "progress.md"),
            DotAgentToolStep(id = "2", label = "核查最新进度", status = "run", detail = "curl /api/status")
        )
        val resRun = DotColleagueToolSummary.summarize(running)
        assertTrue(resRun.isRunning)
        assertEquals("正在核查最新进度…", resRun.headline)
        assertFalse(resRun.headline.contains("curl"))

        val done = listOf(
            DotAgentToolStep(id = "1", label = "查进度", status = "done", detail = "a"),
            DotAgentToolStep(id = "2", label = "对账单", status = "done", detail = "b")
        )
        val resDone = DotColleagueToolSummary.summarize(done)
        assertFalse(resDone.isRunning)
        assertEquals("已完成 2 步查证", resDone.headline)
    }

    @Test
    fun decodesActiveChatRunAndOmitsSafely() {
        val raw = """
            {
              "generatedAt": "2026-11-28T11:30:00Z",
              "deviceName": "MacBook-Pro",
              "activeChatRun": {
                "requestId": "req-main-1",
                "startedAt": "2026-11-28T11:29:50Z",
                "label": "正在检索国内邮箱：万豪大使",
                "toolSteps": [
                  { "id": "c1", "label": "检索国内邮箱", "status": "run", "detail": "万豪大使" }
                ],
                "textPreview": "正在查证"
              }
            }
        """.trimIndent()
        val snap = json.decodeFromString<DotDashboardSnapshot>(raw)
        assertEquals("req-main-1", snap.activeChatRun?.requestId)
        assertEquals("正在检索国内邮箱：万豪大使", snap.activeChatRun?.label)
        assertEquals(1, snap.activeChatRun?.toolSteps?.size)
        assertEquals("正在查证", snap.activeChatRun?.textPreview)

        val omitted = json.decodeFromString<DotDashboardSnapshot>("""{"generatedAt":"2026-11-28T11:30:00Z","deviceName":"MacBook-Pro"}""")
        assertEquals(null, omitted.activeChatRun)
    }
}
