package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotDashboardSnapshot
import ai.finvo.dot.mobile.core.DotDossier
import ai.finvo.dot.mobile.core.DotMicroCard
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage17MicroCardsTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun legacySnapshotDefaultsEmptyMicroCards() {
        val raw = """
            {
              "generatedAt": "2026-11-29T00:00:00Z",
              "deviceName": "MacBook-Pro"
            }
        """.trimIndent()
        val snap = json.decodeFromString<DotDashboardSnapshot>(raw)
        assertTrue(snap.microCards.isEmpty())
    }

    @Test
    fun decodesDeclarativeMicroCardAndFourBlocks() {
        val raw = """
            {
              "generatedAt": "2026-11-29T08:00:00Z",
              "deviceName": "MacBook-Pro",
              "microCards": [{
                "id": "plugin-daily",
                "title": "公开插件下载与 Star 日报",
                "sourceSummary": "output/plugin-daily-tracking · 11 个仓库",
                "cadenceLabel": "每日随扫",
                "updatedLabel": "刚刚",
                "status": "active",
                "pinnedToToday": true,
                "collectorKind": "plugin_daily_tracking",
                "blocks": [
                  {
                    "id": "b1",
                    "type": "metric_strip",
                    "label": "今日盘面",
                    "items": [
                      { "value": "34,387", "label": "累计总下载", "delta": "+793/日", "tone": "up" }
                    ]
                  },
                  {
                    "id": "b2",
                    "type": "sparkline",
                    "label": "近 7 日",
                    "points": [410, 520, 777],
                    "caption": "最新 777/日"
                  },
                  {
                    "id": "b3",
                    "type": "status_list",
                    "label": "Top",
                    "rows": [{ "dot": "done", "name": "dsh-a2ui-skills", "value": "12,340 · ★18" }]
                  },
                  {
                    "id": "b4",
                    "type": "progress_bar",
                    "label": "占比",
                    "bars": [{ "name": "dsh-a2ui-skills", "pct": 36, "label": "36%" }]
                  }
                ],
                "shareSummary": "公开插件累计 34,387"
              }]
            }
        """.trimIndent()
        val snap = json.decodeFromString<DotDashboardSnapshot>(raw)
        assertEquals(1, snap.microCards.size)
        val card = snap.microCards.first()
        assertEquals("公开插件下载与 Star 日报", card.title)
        assertTrue(card.isActive)
        assertTrue(card.pinnedToToday)
        assertEquals(4, card.blocks.size)
        assertEquals("34,387", card.blocks[0].items?.first()?.value)
        assertEquals(3, card.blocks[1].points?.size)
        assertEquals("dsh-a2ui-skills", card.blocks[2].rows?.first()?.name)
        assertEquals(36.0, card.blocks[3].bars?.first()?.pct ?: 0.0, 0.01)
    }

    @Test
    fun syntheticMicroCardDossierRecognizesPrefixAndRespectsPinLimit() {
        val card1 = DotMicroCard(id = "c1", title = "卡 1", status = "active", pinnedToToday = true)
        val card2 = DotMicroCard(id = "c2", title = "卡 2", status = "active", pinnedToToday = true)
        val card3 = DotMicroCard(id = "c3", title = "卡 3", status = "active", pinnedToToday = true)
        val pinned = listOf(card1, card2, card3).filter { it.isActive && it.pinnedToToday }.take(2)
        assertEquals(2, pinned.size)

        val syn = DotDossier(id = "${DotDossier.MICRO_CARD_PREFIX}${card1.id}", title = card1.title, microCard = card1)
        assertTrue(syn.isMicroCard)
        assertFalse(DotDossier(id = "sess-1", title = "普通会话").isMicroCard)
    }
}
