package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotDashboardSnapshot
import ai.finvo.dot.mobile.core.DotProactiveSettings
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage152ResilienceTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun decodesBackgroundFailureBannerAndResilienceSettings() {
        val raw = """
            {
              "generatedAt": "2026-11-28T00:00:00Z",
              "deviceName": "MacBook-Pro",
              "backgroundHealthBanner": {
                "id": "bg-fail-google_chief-3",
                "stage": "google_chief",
                "stageLabel": "邮件与日程巡检",
                "consecutiveFailures": 3,
                "reasonCode": "auth_expired",
                "summary": "邮件与日程巡检已连续 3 次未成功",
                "hint": "授权可能已过期，请前往「连接」重新授权后自动恢复。"
              },
              "proactiveSettings": {
                "cadence": "10m",
                "autoPrebake": true,
                "dailyPrebakeCap": 2,
                "dailyPushCap": 10,
                "preventIdleSleep": false,
                "pushWhenActive": true,
                "strictRelayPushPrivacy": true
              }
            }
        """.trimIndent()
        val snap = json.decodeFromString<DotDashboardSnapshot>(raw)
        assertNotNull(snap.backgroundHealthBanner)
        assertEquals("google_chief", snap.backgroundHealthBanner?.stage)
        assertEquals(3, snap.backgroundHealthBanner?.consecutiveFailures)
        assertFalse(snap.proactiveSettings.preventIdleSleep)
        assertTrue(snap.proactiveSettings.pushWhenActive)
        assertTrue(snap.proactiveSettings.strictRelayPushPrivacy)
    }

    @Test
    fun legacyProactiveSettingsKeepSafeDefaults() {
        val legacy = """{"cadence":"10m","autoPrebake":true,"dailyPrebakeCap":2,"dailyPushCap":3}"""
        val decoded = json.decodeFromString<DotProactiveSettings>(legacy)
        assertTrue(decoded.preventIdleSleep)
        assertFalse(decoded.pushWhenActive)
        assertFalse(decoded.strictRelayPushPrivacy)
    }
}
