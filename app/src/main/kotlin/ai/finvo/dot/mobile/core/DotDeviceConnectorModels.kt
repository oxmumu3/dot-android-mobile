package ai.finvo.dot.mobile.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.net.URLEncoder

@Serializable
data class DotShortcutRecipe(
    val id: String,
    val name: String,
    val title: String,
    val summary: String,
    val category: String
)

@Serializable
data class DotComboActionStep(
    val type: String,
    val title: String? = null,
    val startIso: String? = null,
    val endIso: String? = null,
    val fireIso: String? = null,
    val durationSeconds: Double? = null,
    val location: String? = null,
    val destination: String? = null,
    val query: String? = null,
    val shortcutName: String? = null,
    val shortcutInput: String? = null,
    val notes: String? = null
)

object DotAndroidShortcutCatalog {
    val prebuiltRecipes: List<DotShortcutRecipe> = listOf(
        DotShortcutRecipe("wechat_send", "Dot 微信发消息", "微信快捷发送", "接收收件人与正文参数，拉起微信快捷窗或发送准备。", "沟通协同"),
        DotShortcutRecipe("home_mode", "Dot 回家模式", "下班回家联动", "切回晚间模式并播报电脑工作台今日待拍板焦点。", "居家节律"),
        DotShortcutRecipe("commute_start", "Dot 出门通勤", "出门通勤一键启程", "打开高德/百度/系统地图路线并切换通勤歌单。", "出行路线"),
        DotShortcutRecipe("focus_sprint", "Dot 专注静音", "沉浸专注冲刺", "开启 25 分钟系统番茄倒计时并减少干扰。", "高效办公"),
        DotShortcutRecipe("sleep_winddown", "Dot 每日晚安", "夜间收尾与早起闹钟", "校准明日早起系统闹钟并收尾今日进展。", "睡眠健康"),
        DotShortcutRecipe("screen_to_mac", "Dot 截屏交给电脑", "截屏识别直传 Mac", "通过系统分享把截图或文字直接交给电脑跟进。", "跨屏协作")
    )

    fun resolveActionUri(name: String, input: String?): String? {
        val cleanInput = input?.trim().orEmpty()
        return when {
            name.contains("通勤") -> DotAndroidHandoffUrlBuilder.amapUrl(cleanInput.ifEmpty { "公司" }, null, null)
            name.contains("音乐") || name.contains("歌") -> DotAndroidHandoffUrlBuilder.neteaseMusicUrl(cleanInput.ifEmpty { "日常专注" })
            else -> null
        }
    }
}

object DotComboActionPlan {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    val supportedStepTypes = setOf(
        "calendar_create", "alarm_create", "timer_create",
        "reminder_create", "map_handoff", "music_handoff", "shortcut_run"
    )

    fun parse(stepsJson: String?): List<DotComboActionStep> {
        val raw = stepsJson?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        return runCatching {
            json.decodeFromString<List<DotComboActionStep>>(raw)
                .filter { supportedStepTypes.contains(it.type) }
                .take(8)
        }.getOrDefault(emptyList())
    }
}

@Serializable
data class DotDeviceModuleDescriptor(
    val id: String,
    val title: String,
    val enabled: Boolean,
    val available: Boolean = true,
    val tools: List<String> = emptyList(),
    val privacyMode: String? = null,
    val statusText: String? = null
)

@Serializable
data class DotDeviceToolRequest(
    val requestId: String,
    val operationId: String? = null,
    val tool: String,
    val args: JsonObject = JsonObject(emptyMap()),
    val timeoutMs: Int? = null
)

@Serializable
data class DotDeviceToolResultPayload(
    val requestId: String,
    val ok: Boolean,
    val result: JsonObject? = null,
    val widget: DotUIWidget? = null,
    val error: String? = null,
    val code: String? = null
)

object DotAndroidHandoffUrlBuilder {
    private fun enc(raw: String): String = URLEncoder.encode(raw, "UTF-8").replace("+", "%20")

    fun amapUrl(name: String, latitude: Double?, longitude: Double?, mode: String = "driving"): String {
        val tMode = when (mode.lowercase()) {
            "walking" -> "2"
            "transit" -> "1"
            else -> "0"
        }
        val coords = if (latitude != null && longitude != null) "&dlat=$latitude&dlon=$longitude" else ""
        return "androidamap://route?sourceApplication=DSH%20Dot$coords&dname=${enc(name)}&dev=0&t=$tMode"
    }

    fun baiduMapsUrl(name: String, latitude: Double?, longitude: Double?, mode: String = "driving"): String {
        val dest = if (latitude != null && longitude != null) {
            "latlng:$latitude,$longitude|name:$name"
        } else {
            "name:$name"
        }
        val bMode = when (mode.lowercase()) {
            "walking" -> "walking"
            "transit" -> "transit"
            else -> "driving"
        }
        return "baidumap://map/direction?destination=${enc(dest)}&coord_type=gcj02&mode=$bMode&src=andr.finvo.dshdot"
    }

    fun geoUrl(name: String, latitude: Double?, longitude: Double?): String {
        return if (latitude != null && longitude != null) {
            "geo:$latitude,$longitude?q=$latitude,$longitude(${enc(name)})"
        } else {
            "geo:0,0?q=${enc(name)}"
        }
    }

    fun googleMapsUrl(name: String, latitude: Double?, longitude: Double?): String {
        val q = if (latitude != null && longitude != null) "$latitude,$longitude" else name
        return "https://maps.google.com/?daddr=${enc(q)}"
    }

    fun neteaseMusicUrl(query: String): String = "orpheus://search?keyword=${enc(query)}"

    fun qqMusicUrl(query: String): String = "https://y.qq.com/n/ryqq/search?w=${enc(query)}"

    fun phoneCallUrl(phone: String): String = "tel:${phone.filter { it.isDigit() || it == '+' }}"

    fun smsUrl(phone: String): String = "smsto:${phone.filter { it.isDigit() || it == '+' }}"

    fun mailtoUrl(email: String): String = "mailto:${email.trim()}"
}
