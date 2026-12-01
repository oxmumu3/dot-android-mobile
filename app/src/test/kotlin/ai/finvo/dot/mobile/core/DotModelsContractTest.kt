package ai.finvo.dot.mobile.core

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DotModelsContractTest {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    @Test
    fun decodesStage9BootstrapSnapshotWithAndroidAndProactiveFields() {
        val sampleJson = """
        {
          "ok": true,
          "connection": {
            "deviceName": "MacBook Pro",
            "port": 58478,
            "lanUrl": "http://10.0.2.2:58478",
            "lanUrls": ["http://10.0.2.2:58478"]
          },
          "snapshot": {
            "generatedAt": "2026-11-24T07:00:00Z",
            "deviceName": "MacBook Pro",
            "dshDetected": true,
            "greetingTitle": "早上好，",
            "rhythm": {
              "morningTime": "08:30",
              "interruptLevel": "only_decision",
              "calendarAuthorized": true
            },
            "counts": { "wait": 2, "run": 1, "done": 3 },
            "dossiers": [
              {
                "id": "d-1",
                "title": "确认发版窗口与安卓联调",
                "workspaceTitle": "DSH Dot",
                "status": "run",
                "summary": "正在收口安卓端到端测试",
                "checklist": [
                  { "id": "c-1", "text": "跨平台 Bridge 单测", "checked": true },
                  { "id": "c-2", "text": "Release APK 签名校验", "checked": false, "status": "in_progress" }
                ]
              }
            ],
            "messages": [
              {
                "id": "m-pro-1",
                "role": "assistant",
                "text": "收到客户确认函，已帮你草拟英文回复。",
                "proactive": true,
                "proactiveTitle": "客户回复草稿就绪",
                "unread": true,
                "quickReplies": ["直接发", "先改语气"],
                "widgets": [
                  {
                    "id": "w-1",
                    "kind": "action_confirm",
                    "title": "发送确认邮件",
                    "actionId": "act-1",
                    "status": "pending",
                    "primaryLabel": "确认发送"
                  }
                ]
              }
            ],
            "routines": [
              {
                "id": "r-1",
                "title": "每日晨间扫邮",
                "scheduleLabel": "每天 08:30",
                "active": true
              }
            ],
            "pendingInputs": [
              {
                "id": "pi-1",
                "sessionId": "d-1",
                "kind": "approval",
                "sessionTitle": "构建 Release APK",
                "workspaceTitle": "dot-android",
                "summary": "允许执行 ./gradlew assembleRelease"
              }
            ],
            "authorizedWorkspaces": [
              { "id": "ws-1", "label": "dot-android-mobile" }
            ],
            "memoryUsageBytes": 512,
            "unreadProactiveCount": 1
          }
        }
        """.trimIndent()

        val decoded = json.decodeFromString<DotBootstrapResponse>(sampleJson)
        assertTrue(decoded.ok)
        val snap = decoded.snapshot!!
        assertEquals(2, snap.counts.wait)
        assertEquals(1, snap.dossiers.size)
        assertEquals(1, snap.messages.size)
        assertEquals(true, snap.messages.first().unread)
        assertEquals(1, snap.routines.size)
        assertEquals(1, snap.pendingInputs.size)
        assertEquals("approval", snap.pendingInputs.first().kind)
        assertEquals(512, snap.memoryUsageBytes)
    }

    @Test
    fun decodesAdvisorActivityAndProactiveSurface() {
        val payload = """
        {
          "generatedAt": "2026-11-24T12:00:00Z",
          "advisorActivity": {
            "id": "routine:rtn-1",
            "kind": "routine",
            "label": "正在巡检：每日在办进展…",
            "startedAt": "2026-11-24T12:00:00Z"
          },
          "messages": [
            {
              "id": "m-whisper",
              "role": "assistant",
              "text": "09:30 会前提醒",
              "tier": "proactive",
              "proactive": true,
              "proactiveSurface": "whisper",
              "unread": true
            },
            {
              "id": "m-card",
              "role": "assistant",
              "text": "晨间汇总",
              "tier": "proactive",
              "proactive": true,
              "proactiveSurface": "card",
              "unread": true
            }
          ]
        }
        """.trimIndent()
        val snap = json.decodeFromString<DotDashboardSnapshot>(payload)
        assertEquals("正在巡检：每日在办进展…", snap.advisorActivity?.label)
        assertEquals("whisper", snap.messages[0].proactiveSurface)
        assertEquals("card", snap.messages[1].proactiveSurface)
        assertTrue(snap.messages[0].isProactiveCard)
    }

    @Test
    fun groupsAllSessionsByWorkspaceWithTopThreeAndFallbackSunk() {
        fun makeSession(id: String, ws: String, status: String, updatedAt: String) = DotDossier(
            id = id,
            title = "会话 $id",
            workspaceTitle = ws,
            status = status,
            isLiveRunning = (status == "run"),
            updatedAt = updatedAt
        )
        val sessions = listOf(
            makeSession("dot-butler-main", "Agent", "run", "2026-11-24T12:00:00Z"),
            makeSession("home-1", "本机主目录", "wait", "2026-11-24T11:50:00Z"),
            makeSession("fb-1", "个人事务", "quiet", "2026-11-24T11:45:00Z"),
            makeSession("ws1-old", "WS1", "quiet", "2026-11-24T01:00:00Z"),
            makeSession("ws1-wait-1", "WS1", "wait", "2026-11-24T10:30:00Z"),
            makeSession("ws1-wait-2", "WS1", "wait", "2026-11-24T10:40:00Z"),
            makeSession("ws1-run-1", "WS1", "run", "2026-11-24T10:20:00Z"),
            makeSession("ws1-run-2", "WS1", "run", "2026-11-24T10:10:00Z"),
            makeSession("ws2-1", "WS2", "quiet", "2026-11-24T09:00:00Z"),
            makeSession("ws3-1", "WS3", "quiet", "2026-11-24T08:00:00Z"),
            makeSession("ws4-1", "WS4", "quiet", "2026-11-24T07:00:00Z"),
            makeSession("ws5-wait", "WS5", "wait", "2026-11-24T05:00:00Z")
        )
        val groups = DotWorkspaceSessionGroup.group(sessions, butlerSessionId = "dot-butler-main", previewLimit = 3)
        assertEquals(listOf("WS1", "WS2", "WS3", "WS4", "WS5", "本机主目录", "个人事务"), groups.map { it.workspaceTitle })
        assertTrue(groups[0].defaultExpanded)
        assertEquals(4, groups[0].initialVisibleCount)
        assertEquals(listOf("ws1-wait-2", "ws1-wait-1", "ws1-run-1", "ws1-run-2", "ws1-old"), groups[0].sessions.map { it.id })
        assertTrue(groups[1].defaultExpanded)
        assertTrue(groups[2].defaultExpanded)
        assertFalse(groups[3].defaultExpanded)
        assertTrue(groups[4].defaultExpanded)
        assertTrue(groups[5].isFallbackWorkspace)
        assertFalse(groups[5].defaultExpanded)
        assertTrue(groups[6].isFallbackWorkspace)
        assertFalse(groups[6].defaultExpanded)
    }

    @Test
    fun unreadElevatorSteppingAndViewportThresholdsMatchContract() {
        val allIds = listOf("u-1", "pro-1", "a-1", "pro-2", "u-2", "pro-3", "a-2")
        assertNull(DotUnreadElevator.nextTargetId(emptyList(), allIds, null))
        assertEquals("pro-3", DotUnreadElevator.nextTargetId(listOf("pro-1", "pro-2", "pro-3"), allIds, null))
        assertEquals("pro-2", DotUnreadElevator.nextTargetId(listOf("pro-1", "pro-2"), allIds, "pro-3"))
        assertEquals("pro-1", DotUnreadElevator.nextTargetId(listOf("pro-1", "pro-2"), allIds, "pro-2"))
        assertEquals("pro-2", DotUnreadElevator.nextTargetId(listOf("pro-1", "pro-2"), allIds, "pro-1"))

        assertFalse(DotUnreadElevator.isCardVisibleInViewport(-300.0, -20.0, 600.0, 44.0))
        assertFalse(DotUnreadElevator.isCardVisibleInViewport(565.0, 765.0, 600.0, 44.0))
        assertTrue(DotUnreadElevator.isCardVisibleInViewport(160.0, 360.0, 600.0, 44.0))
        assertTrue(DotUnreadElevator.isCardVisibleInViewport(60.0, 710.0, 320.0, 44.0))
    }

    @Test
    fun orderedForDisplayDemotesStaleWaitBeyondSevenDaysBelowActiveRun() {
        val fixedNowMs = java.time.Instant.parse("2026-11-30T15:00:00Z").toEpochMilli()
        fun isoOffset(offsetMs: Long): String = java.time.Instant.ofEpochMilli(fixedNowMs + offsetMs).toString()
        val dayMs = 86_400_000L

        val items = listOf(
            DotDossier(id = "quiet", title = "Quiet", status = "quiet", updatedAt = isoOffset(0)),
            DotDossier(id = "done", title = "Done", status = "done", updatedAt = isoOffset(0)),
            DotDossier(id = "stale-wait", title = "Stale Wait", status = "wait", updatedAt = isoOffset(-(DotDossier.STALE_WAIT_MS + 1000L))),
            DotDossier(id = "stale-stuck", title = "Stale Stuck", status = "stuck", updatedAt = isoOffset(-10L * dayMs)),
            DotDossier(id = "run", title = "Slack Run", status = "run", updatedAt = isoOffset(-60_000L)),
            DotDossier(id = "boundary-wait", title = "Boundary 7d Wait", status = "wait", updatedAt = isoOffset(-DotDossier.STALE_WAIT_MS)),
            DotDossier(id = "fresh-wait", title = "Fresh Wait", status = "wait", updatedAt = isoOffset(-2L * dayMs)),
            DotDossier(id = "undated-wait", title = "Undated Wait", status = "wait", updatedAt = null),
            DotDossier(id = "prebake", title = "Prebake", status = "quiet", origin = "proactive_prebake", updatedAt = isoOffset(-12L * dayMs)),
            DotDossier(id = "outreach", title = "Outreach", status = "wait", origin = "proactive_outreach", updatedAt = isoOffset(-12L * dayMs))
        )

        val ordered = DotDossier.orderedForDisplay(items, nowMs = fixedNowMs)
        assertEquals(
            listOf("outreach", "prebake", "fresh-wait", "boundary-wait", "undated-wait", "run", "stale-wait", "stale-stuck", "done", "quiet"),
            ordered.map { it.id }
        )
    }
}
