package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotAndroidShortcutCatalog
import ai.finvo.dot.mobile.core.DotComboActionPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage12BAiPhoneTest {
    @Test
    fun prebuiltShortcutRecipesAreSixAndCompliant() {
        val recipes = DotAndroidShortcutCatalog.prebuiltRecipes
        assertEquals(6, recipes.size)
        val banned = listOf("DeepSeek", "LLM", "大模型", "AI 助手", "端到端加密聊天")
        for (recipe in recipes) {
            assertTrue(recipe.name.isNotBlank())
            val joined = listOf(recipe.id, recipe.name, recipe.title, recipe.summary).joinToString(" ")
            for (word in banned) {
                assertFalse("Banned term '$word' found in ${recipe.id}", joined.contains(word))
            }
        }
    }

    @Test
    fun comboActionPlanParsesSupportedStepsAndDropsUnknown() {
        val rawJson = """
            [
              {"type":"calendar_create","title":"国贸开会","startIso":"2026-11-27T09:00:00+08:00","endIso":"2026-11-27T10:00:00+08:00"},
              {"type":"alarm_create","title":"出发提醒","fireIso":"2026-11-27T08:00:00+08:00"},
              {"type":"timer_create","title":"专注冲刺","durationSeconds":1500},
              {"type":"map_handoff","destination":"国贸大厦"},
              {"type":"shortcut_run","shortcutName":"Dot 出门通勤","shortcutInput":"国贸大厦"},
              {"type":"unsupported_kind","title":"drop"}
            ]
        """.trimIndent()
        val parsed = DotComboActionPlan.parse(rawJson)
        assertEquals(5, parsed.size)
        assertEquals("calendar_create", parsed[0].type)
        assertEquals(1500.0, parsed[2].durationSeconds ?: 0.0, 0.01)
        assertEquals("Dot 出门通勤", parsed[4].shortcutName)
        assertNotNull(DotAndroidShortcutCatalog.resolveActionUri("Dot 出门通勤", "国贸大厦"))
    }
}
