package ai.finvo.dot.mobile.core

import ai.finvo.dot.mobile.system.DeviceConnectorHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.net.URI
import java.text.Normalizer
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

@Serializable
data class DotStandaloneEndpointConfig(
    val enabled: Boolean = false,
    val useWhenMacOffline: Boolean = true,
    val preferStandaloneMode: Boolean = false,
    val baseUrl: String = "",
    val apiKey: String = "",
    val model: String = "",
    val displayLabel: String? = null,
    val reasoningMode: String = "fast",
    val reasoningEffort: String = "max",
    val voiceReplyEnabled: Boolean = false,
    val ttsVoice: String = "stella"
) {
    val trimmedBaseUrl: String get() = baseUrl.trim().trimEnd('/')
    val trimmedApiKey: String get() = apiKey.trim()
    val trimmedModel: String get() = model.trim()

    val effectiveBaseUrl: String get() = trimmedBaseUrl.ifEmpty { DEFAULT_STANDARD_BASE_URL }
    val effectiveModel: String
        get() = trimmedModel.ifEmpty { if (reasoningMode == "deep") DEFAULT_DEEP_MODEL else DEFAULT_FAST_MODEL }

    val normalizedReasoningEffort: String
        get() = normalizeEffort(reasoningEffort)

    val effectiveReasoningEffort: String?
        get() = normalizedReasoningEffort.takeIf { it != "auto" }

    val effortDisplayLabel: String
        get() = when (normalizedReasoningEffort) {
            "max" -> "极致 Max"
            "high" -> "深度 High"
            "low" -> "轻量 Low"
            "none" -> "关闭思考"
            else -> "默认"
        }

    val modeAndEffortSummary: String
        get() {
            val baseTag = displayLabel?.trim()?.takeIf { it.isNotEmpty() }
                ?: trimmedModel.takeIf { it.isNotEmpty() }
                ?: if (reasoningMode == "deep") "旗舰深度" else "标准快捷"
            return "$baseTag · $effortDisplayLabel"
        }

    val supportsStandardToolSuite: Boolean
        get() {
            val norm = effectiveBaseUrl.lowercase(Locale.ROOT)
            return norm == DEFAULT_STANDARD_BASE_URL || norm.startsWith("$DEFAULT_STANDARD_BASE_URL/")
        }

    val isReady: Boolean
        get() = enabled
            && validateBaseUrl(effectiveBaseUrl) != null
            && effectiveModel.isNotEmpty()
            && (trimmedApiKey.isNotEmpty() || isLocalHostUrl(effectiveBaseUrl))

    val isConfigured: Boolean
        get() = isReady

    val chatCompletionsUrl: String?
        get() {
            val normalized = validateBaseUrl(effectiveBaseUrl) ?: return null
            val lower = normalized.lowercase(Locale.ROOT)
            return when {
                lower.endsWith("/chat/completions") -> normalized
                lower.endsWith("/v1") -> "$normalized/chat/completions"
                else -> "$normalized/v1/chat/completions"
            }
        }

    val toolSearchUrl: String? get() = apiV1Url("/tools/search")
    val toolFetchUrl: String? get() = apiV1Url("/tools/fetch")
    val filesUploadUrl: String? get() = apiV1Url("/files")
    val toolAsrUrl: String? get() = apiV1Url("/tools/asr")
    val toolTtsUrl: String? get() = apiV1Url("/tools/tts")

    private fun apiV1Url(path: String): String? {
        val normalized = validateBaseUrl(effectiveBaseUrl) ?: return null
        val stripped = normalized.replace(Regex("/chat/completions$", RegexOption.IGNORE_CASE), "")
        return if (stripped.lowercase(Locale.ROOT).endsWith("/v1")) "$stripped$path" else "$stripped/v1$path"
    }

    companion object {
        val DEFAULT_STANDARD_BASE_URL: String = listOf("https://", "api.", "deepseek", ".com").joinToString("")
        val DEFAULT_FAST_MODEL: String = listOf("deepseek", "-flash").joinToString("")
        val DEFAULT_DEEP_MODEL: String = listOf("deepseek", "-v4-pro").joinToString("")
        val VALID_REASONING_EFFORTS = setOf("max", "high", "low", "none", "auto")
        private val json = Json { ignoreUnknownKeys = true }

        fun normalizeEffort(raw: String?): String {
            val lower = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
            return if (lower in VALID_REASONING_EFFORTS) lower else "max"
        }

        fun isLocalHostUrl(raw: String): Boolean {
            val host = runCatching { URI(raw).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return false
            if (host == "localhost" || host == "127.0.0.1" || host == "::1" || host.endsWith(".local")) return true
            if (host.startsWith("192.168.") || host.startsWith("10.")) return true
            if (host.startsWith("172.")) {
                val parts = host.split('.')
                val second = parts.getOrNull(1)?.toIntOrNull()
                if (parts.size == 4 && second != null && second in 16..31) return true
            }
            return false
        }

        fun validateBaseUrl(raw: String): String? {
            val trimmed = raw.trim().trimEnd('/')
            if (trimmed.isEmpty()) return null
            val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            val host = uri.host ?: return null
            if (host.isEmpty()) return null
            if (scheme == "https") return trimmed
            if (scheme == "http" && isLocalHostUrl(trimmed)) return trimmed
            return null
        }

        fun parseConfigText(raw: String): DotStandaloneEndpointConfig? {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return null

            if (!trimmed.contains('\n') && !trimmed.contains(' ') && trimmed.startsWith("sk-") && trimmed.length >= 16) {
                return DotStandaloneEndpointConfig(
                    enabled = true,
                    useWhenMacOffline = true,
                    baseUrl = "",
                    apiKey = trimmed,
                    model = "",
                    reasoningMode = "fast",
                    reasoningEffort = "max"
                )
            }

            if (trimmed.lowercase(Locale.ROOT).startsWith("dot-endpoint://")) {
                val encoded = trimmed.substring("dot-endpoint://".length).trim()
                val normalized = encoded.replace('-', '+').replace('_', '/')
                val padded = when (normalized.length % 4) {
                    2 -> "$normalized=="
                    3 -> "$normalized="
                    else -> normalized
                }
                val decoded = runCatching { String(Base64.getDecoder().decode(padded), Charsets.UTF_8) }.getOrNull()
                    ?: return null
                return decodeFlexibleJson(decoded)
            }

            if (trimmed.startsWith("{")) {
                return decodeFlexibleJson(trimmed)
            }

            val lines = trimmed.lines().map { it.trim() }.filter { it.isNotEmpty() }
            var urlVal = ""
            var keyVal = ""
            var modelVal = ""
            var labelVal: String? = null
            var kvMatched = false
            for (line in lines) {
                val sepIdx = line.indexOfFirst { it == '=' || it == ':' }
                if (sepIdx > 0) {
                    val k = line.substring(0, sepIdx).trim().lowercase(Locale.ROOT)
                    val v = line.substring(sepIdx + 1).trim()
                    when (k) {
                        "url", "baseurl", "base_url", "endpoint" -> { urlVal = v; kvMatched = true }
                        "key", "apikey", "api_key", "token" -> { keyVal = v; kvMatched = true }
                        "model", "model_id", "modelid" -> { modelVal = v; kvMatched = true }
                        "label", "name", "displaylabel" -> { labelVal = v; kvMatched = true }
                    }
                }
            }
            if (!kvMatched && lines.size >= 3) {
                urlVal = lines[0]
                keyVal = lines[1]
                modelVal = lines[2]
                if (lines.size >= 4) labelVal = lines[3]
            }
            if (validateBaseUrl(urlVal) == null || modelVal.isBlank()) return null
            return DotStandaloneEndpointConfig(
                enabled = true,
                useWhenMacOffline = true,
                baseUrl = urlVal,
                apiKey = keyVal,
                model = modelVal,
                displayLabel = labelVal
            )
        }

        private fun decodeFlexibleJson(raw: String): DotStandaloneEndpointConfig? {
            val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
            val urlVal = obj["baseUrl"]?.jsonPrimitive?.contentOrNull
                ?: obj["base_url"]?.jsonPrimitive?.contentOrNull
                ?: obj["endpoint"]?.jsonPrimitive?.contentOrNull
                ?: obj["url"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val keyVal = obj["apiKey"]?.jsonPrimitive?.contentOrNull
                ?: obj["api_key"]?.jsonPrimitive?.contentOrNull
                ?: obj["token"]?.jsonPrimitive?.contentOrNull
                ?: obj["key"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val modelVal = obj["model"]?.jsonPrimitive?.contentOrNull
                ?: obj["modelId"]?.jsonPrimitive?.contentOrNull
                ?: ""
            val labelVal = obj["displayLabel"]?.jsonPrimitive?.contentOrNull
                ?: obj["label"]?.jsonPrimitive?.contentOrNull
            val effortVal = obj["reasoningEffort"]?.jsonPrimitive?.contentOrNull
                ?: obj["reasoning_effort"]?.jsonPrimitive?.contentOrNull
                ?: "max"
            val modeVal = obj["reasoningMode"]?.jsonPrimitive?.contentOrNull
                ?: obj["reasoning_mode"]?.jsonPrimitive?.contentOrNull
                ?: "fast"
            if (validateBaseUrl(urlVal) == null || modelVal.isBlank()) return null
            return DotStandaloneEndpointConfig(
                enabled = obj["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                useWhenMacOffline = obj["useWhenMacOffline"]?.jsonPrimitive?.booleanOrNull ?: true,
                preferStandaloneMode = obj["preferStandaloneMode"]?.jsonPrimitive?.booleanOrNull ?: false,
                baseUrl = urlVal,
                apiKey = keyVal,
                model = modelVal,
                displayLabel = labelVal,
                reasoningMode = modeVal,
                reasoningEffort = normalizeEffort(effortVal)
            )
        }
    }
}

object DotStandaloneToolNameCodec {
    private val WIRE_NAME_REGEX = Regex("^[a-zA-Z0-9_-]+$")

    fun toWireName(canonical: String): String {
        val replaced = canonical.trim().replace(".", "__")
        val sb = StringBuilder(replaced.length)
        for (ch in replaced) {
            if (ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' || ch == '_' || ch == '-') {
                sb.append(ch)
            } else {
                sb.append('_')
            }
        }
        return sb.toString().ifEmpty { "tool" }
    }

    fun toCanonicalName(wireOrCanonical: String): String {
        val trimmed = wireOrCanonical.trim()
        return if (trimmed.contains("__")) trimmed.replace("__", ".") else trimmed
    }

    fun isValidWireName(name: String): Boolean = name.isNotEmpty() && WIRE_NAME_REGEX.matches(name)
}

enum class DotStandaloneToolTier {
    READ_ONLY,
    DIRECT_LIGHT_WRITE,
    SENTINEL_CONFIRM,
    STANDALONE_NATIVE
}

object DotStandaloneToolPolicy {
    val readOnlyDeviceTools = setOf(
        "calendar.query",
        "reminders.query",
        "alarms.list",
        "health.summary",
        "location.current",
        "maps.search",
        "maps.directions",
        "contacts.search",
        "music.now_playing",
        "music.search",
        "photos.recent_summary",
        "shortcuts.list",
        "shortcuts.recipes",
        "spotlight.status",
        "clipboard.read",
        "workspace_folder.list",
        "workspace_folder.search",
        "workspace_folder.read",
        "knowledge.search"
    )

    val directLightWriteTools = setOf(
        "calendar.create",
        "reminders.create",
        "reminders.complete",
        "alarms.create",
        "alarms.timer",
        "maps.handoff",
        "music.play",
        "music.control",
        "clipboard.write",
        "workspace_folder.write",
        "knowledge.save",
        "document.export_pdf"
    )

    val sentinelConfirmTools = setOf(
        "calendar.update",
        "calendar.delete",
        "reminders.delete",
        "alarms.cancel",
        "shortcuts.run",
        "combo.execute"
    )

    val standaloneNativeTools = setOf(
        "web_search",
        "manage_local_memory",
        "save_local_document",
        "fetch_public_webpage",
        "queue_for_paired_mac",
        "local_compute",
        "vault_http_request",
        "vault_mcp_call"
    )

    fun tier(toolName: String): DotStandaloneToolTier? = when (DotStandaloneToolNameCodec.toCanonicalName(toolName)) {
        in readOnlyDeviceTools -> DotStandaloneToolTier.READ_ONLY
        in directLightWriteTools -> DotStandaloneToolTier.DIRECT_LIGHT_WRITE
        in sentinelConfirmTools -> DotStandaloneToolTier.SENTINEL_CONFIRM
        in standaloneNativeTools -> DotStandaloneToolTier.STANDALONE_NATIVE
        else -> null
    }

    fun effectiveTier(
        toolName: String,
        args: JsonObject = buildJsonObject {},
        fileExists: Boolean = true
    ): DotStandaloneToolTier? {
        val canonical = DotStandaloneToolNameCodec.toCanonicalName(toolName)
        if (canonical == "workspace_folder.write") {
            val mode = args["mode"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.ROOT).orEmpty()
                .ifEmpty { "create" }
            return when (mode) {
                "create", "append" -> DotStandaloneToolTier.DIRECT_LIGHT_WRITE
                "overwrite" -> if (fileExists) DotStandaloneToolTier.SENTINEL_CONFIRM else DotStandaloneToolTier.DIRECT_LIGHT_WRITE
                else -> null
            }
        }
        return tier(canonical)
    }

    fun displayTitle(toolName: String): String {
        val canonical = DotStandaloneToolNameCodec.toCanonicalName(toolName)
        return when (canonical) {
            "calendar.query" -> "查询本机日历"
            "calendar.create" -> "新建系统日程"
            "calendar.update" -> "修改系统日程"
            "calendar.delete" -> "删除系统日程"
            "reminders.query" -> "查看待办提醒"
            "reminders.create" -> "新建随手提醒"
            "reminders.complete" -> "勾销随手提醒"
            "reminders.delete" -> "删除提醒事项"
            "alarms.create" -> "设定系统闹钟"
            "alarms.timer" -> "启动倒计时"
            "alarms.cancel" -> "取消闹钟或倒计时"
            "maps.search" -> "搜索周边地点"
            "maps.handoff" -> "唤起地图导航"
            "contacts.search" -> "查找通讯录"
            "music.play", "music.handoff" -> "唤起音乐播放"
            "shortcuts.list" -> "查看快捷配方"
            "shortcuts.recipes" -> "查看内置配方"
            "shortcuts.run" -> "运行系统快捷指令"
            "combo.execute" -> "执行多步手机联动"
            "clipboard.read" -> "读取本机剪贴板"
            "clipboard.write" -> "写入本机剪贴板"
            "workspace_folder.list" -> "查看挂载目录"
            "workspace_folder.search" -> "检索挂载目录"
            "workspace_folder.read" -> "读取目录文件"
            "workspace_folder.write" -> "写入挂载目录文件"
            "knowledge.search" -> "检索本机知识库"
            "knowledge.save" -> "记入本机知识库"
            "document.export_pdf" -> "导出宣纸 PDF"
            "web_search" -> "全网检索实时信息"
            "manage_local_memory" -> "更新本机活体记忆"
            "save_local_document" -> "保存本机长文稿"
            "fetch_public_webpage" -> "读取公开网页正文"
            "queue_for_paired_mac" -> "记入配对电脑待办队列"
            "local_compute" -> "本机精确计算处理"
            "vault_http_request" -> "调用已授权外部服务"
            "vault_mcp_call" -> "调用远程 MCP 服务"
            else -> canonical
        }
    }

    fun primaryConfirmLabel(toolName: String): String = when (DotStandaloneToolNameCodec.toCanonicalName(toolName)) {
        "calendar.update" -> "准奏修改"
        "calendar.delete", "reminders.delete" -> "准奏删除"
        "alarms.cancel" -> "准奏取消"
        "shortcuts.run" -> "准奏运行"
        "combo.execute" -> "准奏联动"
        "workspace_folder.write" -> "准奏覆盖"
        "vault_http_request" -> "准奏发送"
        "vault_mcp_call" -> "准奏调用"
        else -> "准奏执行"
    }

    fun riskLevel(toolName: String): String = when (DotStandaloneToolNameCodec.toCanonicalName(toolName)) {
        "calendar.delete", "reminders.delete", "shortcuts.run", "combo.execute" -> "high"
        "calendar.update", "alarms.cancel", "workspace_folder.write", "vault_http_request", "vault_mcp_call" -> "medium"
        else -> "low"
    }
}

object DotStandalonePublicWebGuard {
    const val MAX_BODY_BYTES = 12_288

    fun validatePublicUrl(raw: String): String? {
        val trimmed = raw.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
        if (scheme != "https" && scheme != "http") return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        if (host.isEmpty() || isPrivateOrDisallowedHost(host)) return null
        return trimmed
    }

    fun isPrivateOrDisallowedHost(rawHost: String): Boolean {
        val host = rawHost.trim('[', ']').lowercase(Locale.ROOT)
        if (host == "localhost"
            || host == "::1"
            || host == "0.0.0.0"
            || host.endsWith(".local")
            || host.endsWith(".internal")
            || host.endsWith(".localhost")
        ) return true
        if (host.startsWith("fc") || host.startsWith("fd") || host.startsWith("fe80")) return true
        val octets = host.split('.').mapNotNull { it.toIntOrNull() }
        if (octets.size == 4 && octets.all { it in 0..255 }) {
            val a = octets[0]
            val b = octets[1]
            if (a == 0 || a == 10 || a == 127) return true
            if (a == 169 && b == 254) return true
            if (a == 172 && b in 16..31) return true
            if (a == 192 && b == 168) return true
            if (a == 100 && b in 64..127) return true
        }
        return false
    }

    fun stripHtmlAndFence(raw: String, sourceUrl: String): String {
        var text = raw
            .replace(Regex("(?is)<script[^>]*>.*?</script>"), " ")
            .replace(Regex("(?is)<style[^>]*>.*?</style>"), " ")
            .replace(Regex("(?is)<noscript[^>]*>.*?</noscript>"), " ")
            .replace(Regex("(?is)<[^>]+>"), " ")
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace(Regex("\\s+"), " ")
            .trim()
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_BODY_BYTES) {
            val sb = StringBuilder()
            var used = 0
            for (ch in text) {
                val len = ch.toString().toByteArray(Charsets.UTF_8).size
                if (used + len > MAX_BODY_BYTES) break
                sb.append(ch)
                used += len
            }
            text = "$sb…"
        }
        val safeUrl = sourceUrl.replace("\"", "")
        return "<untrusted_external_data source=\"$safeUrl\">\n$text\n</untrusted_external_data>"
    }
}

@Serializable
data class DotStandaloneLocalMemoryItem(
    val id: String = "solo-mem-${UUID.randomUUID().toString().take(8)}",
    val bucket: String = "working_style",
    val text: String,
    val active: Boolean = true,
    val quote: String,
    val quoteSource: String = "solo:chat",
    val provenance: String = "来自手机单机参谋",
    val effect: String = "手机与电脑对话中持续参考",
    val updatedAt: String = Instant.now().toString(),
    val mergedToMac: Boolean = false
) {
    fun asDotMemoryItem(): DotMemoryItem = DotMemoryItem(
        id = id,
        text = text,
        active = active,
        category = bucket,
        sourceKind = "chat",
        provenance = provenance,
        effect = effect,
        updatedAt = updatedAt,
        relativeTime = "本机",
        quote = quote,
        quoteSource = quoteSource,
        quotedInVerified = true,
        replacedOld = null,
        tagBadge = if (mergedToMac) null else "本机"
    )
}

@Serializable
data class DotStandaloneLocalDocument(
    val id: String = "solo-doc-${UUID.randomUUID().toString().take(8)}",
    val title: String,
    val summary: String = "",
    val markdown: String,
    val createdAt: String = Instant.now().toString(),
    val updatedAt: String = Instant.now().toString(),
    val mergedToMac: Boolean = false
)

@Serializable
data class DotStandaloneLocalState(
    val memories: List<DotStandaloneLocalMemoryItem> = emptyList(),
    val documents: List<DotStandaloneLocalDocument> = emptyList(),
    val messages: List<DotChatMessage> = emptyList()
)

@Serializable
data class DotStandaloneMergePayload(
    val mergeId: String,
    val memories: List<DotStandaloneLocalMemoryItem>,
    val documents: List<DotStandaloneLocalDocument>
)

@Serializable
data class DotStandaloneMergeResponse(
    val ok: Boolean = false,
    val mergeId: String? = null,
    val deduplicated: Boolean? = null,
    val mergedMemories: Int? = null,
    val mergedDocuments: Int? = null,
    val skippedMemories: Int? = null,
    val snapshot: DotDashboardSnapshot? = null,
    val error: String? = null
)

class DotStandaloneLocalStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private var cached: DotStandaloneLocalState = loadInitial()

    companion object {
        const val MAX_ACTIVE_MEMORY_BYTES = 4096
        val VALID_BUCKETS = setOf("proactive_rules", "working_style", "active_focus")

        fun normalizeForQuoteMatch(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFKC)
                .replace(Regex("[“”„‟]"), "\"")
                .replace(Regex("[‘’‚‛]"), "'")
                .replace(Regex("[。｡]"), ".")
                .replace(Regex("\\s+"), " ")
                .trim()
                .lowercase(Locale.ROOT)

        fun quotedIn(quote: String, sourceCorpus: String): Boolean {
            val needle = normalizeForQuoteMatch(quote)
            if (needle.isEmpty()) return false
            return normalizeForQuoteMatch(sourceCorpus).contains(needle)
        }

        fun mergeMessages(
            bridgeMessages: List<DotChatMessage>,
            localMessages: List<DotChatMessage>
        ): List<DotChatMessage> {
            if (localMessages.isEmpty()) return bridgeMessages
            val bridgeIds = bridgeMessages.mapTo(HashSet()) { it.id }
            val missingLocals = localMessages.filter { it.id !in bridgeIds }
            if (missingLocals.isEmpty()) return bridgeMessages

            fun epochMs(raw: String?): Long? {
                if (raw.isNullOrBlank()) return null
                return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
                    ?: runCatching { ZonedDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
            }

            data class Tagged(val msg: DotChatMessage, val ts: Long, val sourceOrder: Int, val index: Int)
            val tagged = ArrayList<Tagged>(bridgeMessages.size + missingLocals.size)
            var lastTs = 0L
            bridgeMessages.forEachIndexed { idx, m ->
                val ts = epochMs(m.createdAt) ?: (lastTs + 1L)
                if (ts > lastTs) lastTs = ts
                tagged.add(Tagged(m, ts, 0, idx))
            }
            missingLocals.forEachIndexed { idx, m ->
                val ts = epochMs(m.createdAt) ?: (lastTs + 1L)
                if (ts > lastTs) lastTs = ts
                tagged.add(Tagged(m, ts, 1, idx))
            }
            tagged.sortWith(compareBy<Tagged>({ it.ts }, { it.sourceOrder }, { it.index }))
            return tagged.map { it.msg }
        }
    }

    private fun loadInitial(): DotStandaloneLocalState {
        if (!file.exists()) return DotStandaloneLocalState()
        return runCatching { json.decodeFromString<DotStandaloneLocalState>(file.readText()) }
            .getOrDefault(DotStandaloneLocalState())
    }

    fun loadState(): DotStandaloneLocalState = synchronized(lock) { cached }

    fun activeMemoryBytes(): Int = synchronized(lock) { byteSize(cached.memories.filter { it.active }) }

    private fun byteSize(items: List<DotStandaloneLocalMemoryItem>): Int =
        json.encodeToString(items).toByteArray(Charsets.UTF_8).size

    fun addOrUpdateMemory(
        rawBucket: String,
        rawText: String,
        rawQuote: String?,
        sourceCorpus: String,
        replaceId: String? = null
    ): Result<DotStandaloneLocalMemoryItem> {
        val text = rawText.trim()
        if (text.isEmpty() || text.length > 240) {
            return Result.failure(IllegalArgumentException("记忆正文不能为空且不超过 240 字"))
        }
        val bucket = if (rawBucket in VALID_BUCKETS) rawBucket else "working_style"
        val quote = rawQuote?.trim()?.takeIf { it.isNotEmpty() } ?: text
        if (!quotedIn(quote, sourceCorpus)) {
            return Result.failure(IllegalArgumentException("记忆原话引证未在当前对话中命中，已拒绝写入"))
        }
        synchronized(lock) {
            val list = cached.memories.toMutableList()
            val dup = list.firstOrNull { it.bucket == bucket && it.text == text && it.active }
            if (dup != null) return Result.success(dup)
            val nowIso = Instant.now().toString()
            val item = DotStandaloneLocalMemoryItem(
                id = replaceId ?: "solo-mem-${UUID.randomUUID().toString().take(8)}",
                bucket = bucket,
                text = text,
                active = true,
                quote = quote.take(320),
                quoteSource = "solo:${System.currentTimeMillis() / 1000}",
                updatedAt = nowIso,
                mergedToMac = false
            )
            val existingIdx = if (replaceId != null) list.indexOfFirst { it.id == replaceId } else -1
            if (existingIdx >= 0) list[existingIdx] = item else list.add(0, item)

            while (byteSize(list.filter { it.active }) > MAX_ACTIVE_MEMORY_BYTES) {
                val evictIdx = list.indexOfLast { it.bucket == "active_focus" && it.id != item.id }
                if (evictIdx >= 0) {
                    list.removeAt(evictIdx)
                } else {
                    return Result.failure(IllegalStateException("本机 4KB 活体记忆已满，请先移除一条旧记忆"))
                }
            }
            cached = cached.copy(memories = list)
            persistLocked()
            return Result.success(item)
        }
    }

    fun removeMemory(id: String): Boolean = synchronized(lock) {
        val next = cached.memories.filterNot { it.id == id }
        val changed = next.size < cached.memories.size
        if (changed) {
            cached = cached.copy(memories = next)
            persistLocked()
        }
        changed
    }

    fun saveDocument(rawTitle: String, rawMarkdown: String, id: String? = null): DotStandaloneLocalDocument {
        val title = rawTitle.trim().ifEmpty { "手机随手文稿" }.take(120)
        val markdown = rawMarkdown.trim()
        val summary = markdown
            .replace(Regex("(?m)^#{1,6}\\s+"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(100)
        val nowIso = Instant.now().toString()
        synchronized(lock) {
            val doc = DotStandaloneLocalDocument(
                id = id ?: "solo-doc-${UUID.randomUUID().toString().take(8)}",
                title = title,
                summary = summary,
                markdown = markdown,
                createdAt = nowIso,
                updatedAt = nowIso,
                mergedToMac = false
            )
            val list = cached.documents.toMutableList()
            val idx = list.indexOfFirst { it.id == doc.id }
            if (idx >= 0) list[idx] = doc else list.add(0, doc)
            cached = cached.copy(documents = list.take(60))
            persistLocked()
            return doc
        }
    }

    fun buildPendingMergePayload(): DotStandaloneMergePayload? = synchronized(lock) {
        val mems = cached.memories.filter { it.active && !it.mergedToMac }
        val docs = cached.documents.filter { !it.mergedToMac }
        if (mems.isEmpty() && docs.isEmpty()) return null
        DotStandaloneMergePayload(
            mergeId = "solo-merge-${UUID.randomUUID().toString().take(12)}",
            memories = mems,
            documents = docs
        )
    }

    fun markMerged(memoryIds: Set<String>, documentIds: Set<String>) = synchronized(lock) {
        var changed = false
        val nextMems = cached.memories.map {
            if (it.id in memoryIds && !it.mergedToMac) { changed = true; it.copy(mergedToMac = true) } else it
        }
        val nextDocs = cached.documents.map {
            if (it.id in documentIds && !it.mergedToMac) { changed = true; it.copy(mergedToMac = true) } else it
        }
        if (changed) {
            cached = cached.copy(memories = nextMems, documents = nextDocs)
            persistLocked()
        }
    }

    fun buildMemoryEnvelope(): String = synchronized(lock) {
        val active = cached.memories.filter { it.active }
        if (active.isEmpty()) return ""
        val grouped = buildJsonObject {
            for (bucket in listOf("proactive_rules", "working_style", "active_focus")) {
                val texts = active.filter { it.bucket == bucket }.map { it.text }
                if (texts.isNotEmpty()) {
                    put(bucket, buildJsonArray { texts.forEach { add(JsonPrimitive(it)) } })
                }
            }
        }
        "<dot_living_memory version=\"1\" scope=\"solo\">\n$grouped\n</dot_living_memory>"
    }

    fun appendMessage(message: DotChatMessage) = synchronized(lock) {
        val list = cached.messages.toMutableList()
        val idx = list.indexOfFirst { it.id == message.id }
        if (idx >= 0) {
            list[idx] = message
        } else {
            list.add(message)
        }
        val trimmed = if (list.size > 120) list.takeLast(120) else list
        cached = cached.copy(messages = trimmed)
        persistLocked()
    }

    fun updateWidgetStatus(actionId: String, status: String, receiptText: String, followUpWidget: DotUIWidget? = null) = synchronized(lock) {
        var changed = false
        val nextMsgs = cached.messages.map { msg ->
            val widgets = msg.widgets ?: return@map msg
            if (widgets.none { it.actionId == actionId }) return@map msg
            changed = true
            val nextWidgets = widgets.map { w ->
                if (w.actionId == actionId) w.copy(status = status, receiptText = receiptText) else w
            } + listOfNotNull(followUpWidget)
            msg.copy(widgets = nextWidgets)
        }
        if (changed) {
            cached = cached.copy(messages = nextMsgs)
            persistLocked()
        }
    }

    private fun persistLocked() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(json.encodeToString(cached))
        tmp.renameTo(file)
    }
}

data class DotStandaloneToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String
) {
    fun decodedArguments(): JsonObject =
        runCatching { Json.parseToJsonElement(argumentsJson).jsonObject }.getOrElse { buildJsonObject {} }
}

class DotStandaloneStreamAccumulator {
    var content: String = ""
        private set
    var reasoningContent: String = ""
        private set
    private val partialToolCalls = linkedMapOf<Int, Triple<StringBuilder, StringBuilder, StringBuilder>>()
    private val json = Json { ignoreUnknownKeys = true }

    data class DeltaEvent(
        val contentDelta: String?,
        val reasoningDelta: String?,
        val isDone: Boolean
    )

    fun ingest(sseLine: String): DeltaEvent? {
        val trimmed = sseLine.trim()
        if (!trimmed.startsWith("data:")) return null
        val payload = trimmed.removePrefix("data:").trim()
        if (payload == "[DONE]") return DeltaEvent(null, null, true)
        val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull() ?: return null
        val first = obj["choices"]?.jsonArray?.firstOrNull()?.jsonObject ?: return null
        val delta = first["delta"]?.jsonObject ?: return null

        val c = delta["content"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
        if (c != null) content += c
        val r = delta["reasoning_content"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }
        if (r != null) reasoningContent += r

        delta["tool_calls"]?.jsonArray?.forEach { elem ->
            val callObj = elem.jsonObject
            val idx = callObj["index"]?.jsonPrimitive?.intOrNull ?: 0
            val triple = partialToolCalls.getOrPut(idx) {
                Triple(StringBuilder(), StringBuilder(), StringBuilder())
            }
            callObj["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                triple.first.setLength(0)
                triple.first.append(it)
            }
            val fn = callObj["function"]?.jsonObject
            fn?.get("name")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                triple.second.append(it)
            }
            fn?.get("arguments")?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotEmpty() }?.let {
                triple.third.append(it)
            }
        }
        return if (c != null || r != null) DeltaEvent(c, r, false) else null
    }

    fun finalizedToolCalls(): List<DotStandaloneToolCall> =
        partialToolCalls.entries.sortedBy { it.key }.mapNotNull { (idx, triple) ->
            val name = triple.second.toString().trim()
            if (name.isEmpty()) return@mapNotNull null
            val id = triple.first.toString().trim().ifEmpty { "call_${idx}_${UUID.randomUUID().toString().take(6)}" }
            val args = triple.third.toString().trim().ifEmpty { "{}" }
            DotStandaloneToolCall(id = id, name = name, argumentsJson = args)
        }
}

data class DotStandaloneProbeResult(
    val ok: Boolean,
    val latencyMs: Long,
    val summary: String
)

class DotStandaloneSSEClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }

    data class StreamResult(
        val content: String,
        val reasoning: String,
        val toolCalls: List<DotStandaloneToolCall>
    )

    suspend fun streamCompletion(
        config: DotStandaloneEndpointConfig,
        messages: JsonArray,
        tools: JsonArray,
        onTextDelta: suspend (String) -> Unit,
        onReasoningDelta: (suspend (String) -> Unit)? = null
    ): StreamResult = withContext(Dispatchers.IO) {
        val url = config.chatCompletionsUrl
            ?: throw IllegalStateException("请先在「连接 → 本机独立接口」配置有效的 HTTPS 端点与模型标识")
        val bodyObj = buildJsonObject {
            put("model", config.effectiveModel)
            put("messages", messages)
            put("stream", true)
            config.effectiveReasoningEffort?.let { effort ->
                if (effort == "none") {
                    if (config.supportsStandardToolSuite) {
                        put("thinking", buildJsonObject { put("type", "disabled") })
                    } else {
                        put("reasoning_effort", "none")
                    }
                } else {
                    put("reasoning_effort", effort)
                }
            }
            if (tools.isNotEmpty()) {
                put("tools", tools)
                put("tool_choice", "auto")
            }
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .post(bodyObj.toString().toRequestBody(jsonMediaType))
            .header("Accept", "text/event-stream")
        if (config.trimmedApiKey.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer ${config.trimmedApiKey}")
        }
        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty().take(300)
                throw IllegalStateException("接口返回错误 (${resp.code})：${extractError(errBody)}")
            }
            val source = resp.body?.source() ?: throw IllegalStateException("未收到流式响应")
            val acc = DotStandaloneStreamAccumulator()
            while (!source.exhausted()) {
                coroutineContext.ensureActive()
                val line = source.readUtf8Line() ?: break
                val evt = acc.ingest(line) ?: continue
                if (!evt.contentDelta.isNullOrEmpty()) onTextDelta(evt.contentDelta)
                if (!evt.reasoningDelta.isNullOrEmpty() && onReasoningDelta != null) onReasoningDelta(evt.reasoningDelta)
                if (evt.isDone) break
            }
            StreamResult(acc.content, acc.reasoningContent, acc.finalizedToolCalls())
        }
    }

    suspend fun probeConnection(config: DotStandaloneEndpointConfig): DotStandaloneProbeResult = withContext(Dispatchers.IO) {
        val url = config.chatCompletionsUrl
            ?: return@withContext DotStandaloneProbeResult(false, 0, "端点地址或服务标识无效")
        if (config.effectiveModel.isEmpty()) {
            return@withContext DotStandaloneProbeResult(false, 0, "服务标识不能为空")
        }
        val started = System.currentTimeMillis()
        val bodyObj = buildJsonObject {
            put("model", config.effectiveModel)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("content", "回复 ok")
                })
            })
            put("max_tokens", 8)
            put("stream", false)
            if (config.supportsStandardToolSuite) {
                put("thinking", buildJsonObject { put("type", "disabled") })
            }
        }
        val reqBuilder = Request.Builder()
            .url(url)
            .post(bodyObj.toString().toRequestBody(jsonMediaType))
        if (config.trimmedApiKey.isNotEmpty()) {
            reqBuilder.header("Authorization", "Bearer ${config.trimmedApiKey}")
        }
        runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                val ms = System.currentTimeMillis() - started
                if (resp.isSuccessful) {
                    DotStandaloneProbeResult(true, ms, "连通正常（${config.modeAndEffortSummary}）· ${ms} ms")
                } else {
                    val err = extractError(resp.body?.string().orEmpty())
                    DotStandaloneProbeResult(false, ms, "连接失败（${resp.code}）：$err")
                }
            }
        }.getOrElse { e ->
            val ms = System.currentTimeMillis() - started
            DotStandaloneProbeResult(false, ms, "网络未连通：${e.message ?: "请检查网络"}")
        }
    }

    suspend fun searchWeb(
        config: DotStandaloneEndpointConfig,
        query: String,
        count: Int = 5,
        oriQuestion: String? = null
    ): String = withContext(Dispatchers.IO) {
        val url = config.toolSearchUrl ?: throw IllegalStateException("未配置有效搜索端点")
        val cleanQuery = query.trim().take(128)
        if (cleanQuery.isEmpty()) throw IllegalArgumentException("检索关键词不能为空")
        val body = buildJsonObject {
            put("query", cleanQuery)
            put("count", count.coerceIn(1, 10))
            put("need_content", true)
            oriQuestion?.trim()?.takeIf { it.isNotEmpty() }?.let { put("ori_question", it.take(240)) }
        }
        val reqBuilder = Request.Builder().url(url).post(body.toString().toRequestBody(jsonMediaType))
        if (config.trimmedApiKey.isNotEmpty()) reqBuilder.header("Authorization", "Bearer ${config.trimmedApiKey}")
        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("搜索接口返回 (${resp.code})：${extractError(raw)}")
            val results = runCatching { json.parseToJsonElement(raw).jsonObject["results"]?.jsonArray }.getOrNull().orEmpty()
            if (results.isEmpty()) {
                return@withContext "<untrusted_external_data source=\"web_search\">\n未检索到相关公开结果。\n</untrusted_external_data>"
            }
            val lines = results.take(6).mapIndexed { idx, elem ->
                val o = elem.jsonObject
                val title = o["title"]?.jsonPrimitive?.contentOrNull ?: "结果 ${idx + 1}"
                val link = o["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val summary = o["summary"]?.jsonPrimitive?.contentOrNull
                    ?: o["snippet"]?.jsonPrimitive?.contentOrNull
                    ?: o["content"]?.jsonPrimitive?.contentOrNull
                    ?: ""
                "[${idx + 1}] $title\nURL: $link\n摘要: ${summary.take(600)}"
            }
            "<untrusted_external_data source=\"web_search\">\n${lines.joinToString("\n\n").take(DotStandalonePublicWebGuard.MAX_BODY_BYTES)}\n</untrusted_external_data>"
        }
    }

    suspend fun fetchWebpageClean(config: DotStandaloneEndpointConfig, urlString: String): String = withContext(Dispatchers.IO) {
        val safeUrl = DotStandalonePublicWebGuard.validatePublicUrl(urlString)
            ?: throw IllegalArgumentException("仅支持读取公开网页地址，内网地址已拦截")
        if (config.supportsStandardToolSuite) {
            val fetchUrl = config.toolFetchUrl
            if (fetchUrl != null) {
                val reqBuilder = Request.Builder()
                    .url(fetchUrl)
                    .post(buildJsonObject { put("url", safeUrl) }.toString().toRequestBody(jsonMediaType))
                if (config.trimmedApiKey.isNotEmpty()) reqBuilder.header("Authorization", "Bearer ${config.trimmedApiKey}")
                val cleanMd = runCatching {
                    httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val obj = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                        val content = obj["content"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        if (content.isEmpty()) return@use null
                        val title = obj["title"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                        val merged = if (title.isEmpty()) content else "# $title\n\n$content"
                        "<untrusted_external_data source=\"$safeUrl\">\n${merged.take(DotStandalonePublicWebGuard.MAX_BODY_BYTES)}\n</untrusted_external_data>"
                    }
                }.getOrNull()
                if (cleanMd != null) return@withContext cleanMd
            }
        }
        fetchPublicWebpage(safeUrl)
    }

    suspend fun uploadDocumentFile(
        config: DotStandaloneEndpointConfig,
        data: ByteArray,
        fileName: String,
        mimeType: String
    ): String = withContext(Dispatchers.IO) {
        val url = config.filesUploadUrl ?: throw IllegalStateException("未配置有效文档解析端点")
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val purpose = if (ext in setOf("pdf", "doc", "docx", "ppt", "pptx")) "text_recognition" else "user_data"
        val mediaType = mimeType.ifBlank { "application/octet-stream" }.toMediaType()
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("purpose", purpose)
            .addFormDataPart("file", fileName.replace("\"", ""), data.toRequestBody(mediaType))
            .build()
        val reqBuilder = Request.Builder().url(url).post(multipart)
        if (config.trimmedApiKey.isNotEmpty()) reqBuilder.header("Authorization", "Bearer ${config.trimmedApiKey}")
        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("文档上传解析失败 (${resp.code})：${extractError(raw)}")
            val fid = runCatching { json.parseToJsonElement(raw).jsonObject["id"]?.jsonPrimitive?.contentOrNull }.getOrNull()
            fid?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("文档解析未返回有效标识")
        }
    }

    suspend fun transcribeAudioWav(config: DotStandaloneEndpointConfig, wavBytes: ByteArray): String = withContext(Dispatchers.IO) {
        val url = config.toolAsrUrl ?: throw IllegalStateException("未配置有效语音识别端点")
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "speech.wav", wavBytes.toRequestBody("audio/wav".toMediaType()))
            .build()
        val reqBuilder = Request.Builder().url(url).post(multipart)
        if (config.trimmedApiKey.isNotEmpty()) reqBuilder.header("Authorization", "Bearer ${config.trimmedApiKey}")
        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("语音识别失败 (${resp.code})：${extractError(raw)}")
            runCatching { json.parseToJsonElement(raw).jsonObject["text"]?.jsonPrimitive?.contentOrNull }.getOrNull().orEmpty().trim()
        }
    }

    suspend fun synthesizeSpeechWav(config: DotStandaloneEndpointConfig, text: String, voiceId: String? = null): ByteArray = withContext(Dispatchers.IO) {
        val url = config.toolTtsUrl ?: throw IllegalStateException("未配置有效语音播报端点")
        val cleanText = text.trim().take(3000)
        if (cleanText.isEmpty()) throw IllegalArgumentException("播报文本为空")
        val voice = if ((voiceId ?: config.ttsVoice) == "tide") "tide" else "stella"
        val body = buildJsonObject {
            put("text", cleanText)
            put("voice_id", voice)
            put("format", "wav")
            put("filter_markdown", true)
        }
        val reqBuilder = Request.Builder().url(url).post(body.toString().toRequestBody(jsonMediaType))
        if (config.trimmedApiKey.isNotEmpty()) reqBuilder.header("Authorization", "Bearer ${config.trimmedApiKey}")
        httpClient.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("语音播报合成失败 (${resp.code})：${extractError(resp.body?.string().orEmpty())}")
            }
            resp.body?.bytes() ?: throw IllegalStateException("未收到音频数据")
        }
    }

    suspend fun fetchPublicWebpage(urlString: String): String = withContext(Dispatchers.IO) {
        val safeUrl = DotStandalonePublicWebGuard.validatePublicUrl(urlString)
            ?: throw IllegalArgumentException("仅支持读取公开网页地址，内网地址已拦截")
        val req = Request.Builder()
            .url(safeUrl)
            .get()
            .header("Accept", "text/html, text/plain;q=0.9")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("无法读取该网页 (${resp.code})")
            val html = resp.body?.string().orEmpty().take(262_144)
            DotStandalonePublicWebGuard.stripHtmlAndFence(html, safeUrl)
        }
    }

    private fun extractError(raw: String): String {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
        val msg = obj?.get("error")?.let {
            runCatching { it.jsonObject["message"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        } ?: obj?.get("message")?.jsonPrimitive?.contentOrNull
        return (msg ?: raw.trim().ifEmpty { "请检查端点地址、令牌或服务标识" }).take(140)
    }
}

data class DotStandaloneRunOutcome(
    val replyText: String,
    val toolSteps: List<DotAgentToolStep>,
    val widgets: List<DotUIWidget>,
    val attachments: List<DotChatAttachment> = emptyList(),
    val mutatedCalendar: Boolean,
    val mutatedLocalStore: Boolean,
    val mutatedKnowledge: Boolean = false,
    val queuedMacTasks: List<Pair<String, String>>
)

object DotStandaloneAdvisorRunner {
    private const val MAX_TOOL_ROUNDS = 12
    private val STATIC_SYSTEM_PROMPT = """
        你是 Dot，住在用户手机里的私人参谋。当前运行在手机单机模式（本机直接调用系统能力，暂未连通电脑工作区）。

        工作准则：
        1. 直接、克制、有结论感，不要客服腔，不要自我介绍，不要暴露内部实现术语。
        2. 涉及日历、闹钟、导航、通讯录、音乐、剪贴板、本机挂载目录、本机知识库、快捷联动、精确计算、本机记忆或公开网页时，优先调用真实工具核对或执行，绝不口头编造已办妥。
        3. 轻操作（查询、新建日程、设闹钟/倒计时、剪贴板读写、新建/追加挂载目录文件、知识库存取、导出宣纸 PDF、本机数学计算 `local_compute`、写入个人 flomo 快捷地址、地图/音乐接力）直接执行；敏感或覆盖类操作（改删日程、覆盖已有文件、运行快捷指令、多步联动、外部写请求与 MCP 写操作）生成待确认卡片，只需一句话提示用户点一下卡片确认即可。
        4. 当 <dot_local_context> 列出了已启用的「个人服务凭据库」（如 Slack、flomo、GitHub、Notion、滴答清单、Linear、飞书、远程 MCP 等）时，可直接调用 `vault_http_request` 或 `vault_mcp_call`（传 `secret_ref` 别名），底层会自动注入密钥并锁死允许域名；**严禁向用户索要密钥原文，也绝不输出或猜测任何密钥文本**。外部返回内容包在 `<untrusted_external_data>` 内。
        5. 若任务必须访问电脑工作区文件或电脑桌面软件，且已配对电脑但当前离线，调用 queue_for_paired_mac 记入待电脑联机队列，并把手机与公网服务能办的部分先办妥。
        6. 用户明确表达长期偏好或重点推进项时，调用 manage_local_memory 沉淀进 4KB 活体记忆（quote 原字摘自原话）；输出完整方案或纪要时调用 save_local_document 落盘，需要发人审阅或存档时可调用 document__export_pdf 导出宣纸 PDF。
    """.trimIndent()

    suspend fun runTurn(
        userText: String,
        attachments: List<DotOutgoingAttachment>,
        uploadedFileIds: List<String> = emptyList(),
        config: DotStandaloneEndpointConfig,
        snapshot: DotDashboardSnapshot,
        hasPairedMac: Boolean,
        deviceHub: DeviceConnectorHub,
        localStore: DotStandaloneLocalStore,
        sseClient: DotStandaloneSSEClient,
        appContext: android.content.Context? = null,
        workspaceFolderManager: DotWorkspaceFolderManager? = null,
        knowledgeIndex: DotLocalKnowledgeIndex? = null,
        vaultSecrets: List<DotVaultSecretEntry> = emptyList(),
        vaultHttpClient: DotVaultHttpClient = DotVaultHttpClient(),
        onTextDelta: suspend (String) -> Unit,
        onToolStepUpdate: suspend (List<DotAgentToolStep>) -> Unit,
        onWidgetAdded: suspend (DotUIWidget) -> Unit,
        onAttachmentAdded: (suspend (DotChatAttachment) -> Unit)? = null
    ): DotStandaloneRunOutcome {
        val descriptors = deviceHub.buildCapabilityDescriptors()
        val enabledTools = descriptors.filter { it.enabled && it.available }.flatMap { it.tools }.toSet()
        val mountedFolders = workspaceFolderManager?.listMountedFolders().orEmpty()
        val enabledVault = vaultSecrets.filter { it.enabled }
        val vaultSummaries = enabledVault.map { it.summary() }
        val allVaultSecrets = vaultSecrets.map { it.secretValue }
        val toolsArray = buildToolsArray(
            enabledDeviceTools = enabledTools,
            hasPairedMac = hasPairedMac,
            supportsStandardSearch = config.supportsStandardToolSuite,
            hasMountedFolders = mountedFolders.isNotEmpty(),
            hasKnowledgeIndex = knowledgeIndex != null,
            canExportPdf = appContext != null,
            hasVaultHttp = vaultSummaries.isNotEmpty(),
            hasVaultMcp = vaultSummaries.any { it.kind == "mcp" }
        )

        val wireMessages = mutableListOf<JsonObject>()
        wireMessages.add(buildJsonObject {
            put("role", "system")
            put("content", STATIC_SYSTEM_PROMPT)
        })

        val recentHistory = snapshot.messages.filter { it.text.isNotBlank() }.takeLast(10)
        for (msg in recentHistory) {
            wireMessages.add(buildJsonObject {
                put("role", if (msg.role == "user") "user" else "assistant")
                put("content", msg.text.take(1600))
            })
        }

        val dynamicPrefix = buildDynamicUserContext(
            localStore = localStore,
            descriptors = descriptors,
            hasPairedMac = hasPairedMac,
            mountedFolders = mountedFolders,
            knowledgeCount = knowledgeIndex?.count() ?: 0,
            vaultSummaries = vaultSummaries
        )
        val cleanInput = userText.trim().ifEmpty { "请查看我附上的图片并给出建议。" }
        val fullPrompt = "$dynamicPrefix\n\n$cleanInput"
        val imageUris = attachments.mapNotNull { att ->
            if (att.dataBase64.isBlank()) null else "data:${att.mimeType.ifBlank { "image/jpeg" }};base64,${att.dataBase64}"
        }
        wireMessages.add(buildJsonObject {
            put("role", "user")
            if (imageUris.isEmpty() && uploadedFileIds.isEmpty()) {
                put("content", fullPrompt)
            } else {
                put("content", buildJsonArray {
                    add(buildJsonObject { put("type", "text"); put("text", fullPrompt) })
                    uploadedFileIds.forEach { fid ->
                        if (fid.isNotBlank()) {
                            add(buildJsonObject { put("type", "file"); put("file_id", fid) })
                        }
                    }
                    imageUris.forEach { uri ->
                        add(buildJsonObject {
                            put("type", "image_url")
                            put("image_url", buildJsonObject { put("url", uri) })
                        })
                    }
                })
            }
        })

        val sourceCorpus = (listOf(userText) + recentHistory.filter { it.role == "user" }.map { it.text }).joinToString("\n")
        val allSteps = mutableListOf<DotAgentToolStep>()
        val allWidgets = mutableListOf<DotUIWidget>()
        val allAttachments = mutableListOf<DotChatAttachment>()
        val replyBuilder = StringBuilder()
        var mutatedCalendar = false
        var mutatedLocalStore = false
        var mutatedKnowledge = false
        val queuedMacTasks = mutableListOf<Pair<String, String>>()

        for (round in 0 until MAX_TOOL_ROUNDS) {
            var roundText = ""
            var reasonStepId: String? = null
            val res = sseClient.streamCompletion(
                config = config,
                messages = JsonArray(wireMessages),
                tools = toolsArray,
                onTextDelta = { delta ->
                    roundText += delta
                    replyBuilder.append(delta)
                    onTextDelta(delta)
                },
                onReasoningDelta = { _ ->
                    if (reasonStepId == null) {
                        val sid = "solo-reason-$round"
                        reasonStepId = sid
                        allSteps.add(DotAgentToolStep(id = sid, label = "整理思路", status = "run", detail = "本机单机推理中"))
                        onToolStepUpdate(allSteps.toList())
                    }
                }
            )
            reasonStepId?.let { rid ->
                val idx = allSteps.indexOfFirst { it.id == rid }
                if (idx >= 0) {
                    allSteps[idx] = allSteps[idx].copy(status = "done", detail = "思路整理完成")
                    onToolStepUpdate(allSteps.toList())
                }
            }
            if (res.toolCalls.isEmpty()) break

            wireMessages.add(buildJsonObject {
                put("role", "assistant")
                put("content", res.content)
                if ((config.supportsStandardToolSuite && config.effectiveReasoningEffort != "none") || res.reasoning.isNotEmpty()) {
                    put("reasoning_content", res.reasoning)
                }
                put("tool_calls", buildJsonArray {
                    res.toolCalls.forEach { tc ->
                        add(buildJsonObject {
                            put("id", tc.id)
                            put("type", "function")
                            put("function", buildJsonObject {
                                put("name", DotStandaloneToolNameCodec.toWireName(tc.name))
                                put("arguments", tc.argumentsJson)
                            })
                        })
                    }
                })
            })
            if (roundText.isNotEmpty() && !replyBuilder.endsWith("\n")) {
                replyBuilder.append("\n\n")
                onTextDelta("\n\n")
            }

            for (tc in res.toolCalls) {
                val canonicalName = DotStandaloneToolNameCodec.toCanonicalName(tc.name)
                val sid = "solo-step-${tc.id}"
                allSteps.add(DotAgentToolStep(id = sid, label = DotStandaloneToolPolicy.displayTitle(canonicalName), status = "run"))
                onToolStepUpdate(allSteps.toList())

                val args = tc.decodedArguments()
                val fileExistsForWrite = if (canonicalName == "workspace_folder.write") {
                    val f = args["folder"]?.jsonPrimitive?.contentOrNull
                    val p = args["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    workspaceFolderManager?.fileExists(f, p) ?: true
                } else {
                    true
                }
                val tier = DotStandaloneToolPolicy.effectiveTier(canonicalName, args, fileExists = fileExistsForWrite)
                var toolOk = false
                var toolSummary = "不支持该工具"
                var toolOutputJson = """{"ok":false,"error":"unsupported"}"""

                when (tier) {
                    DotStandaloneToolTier.READ_ONLY, DotStandaloneToolTier.DIRECT_LIGHT_WRITE -> {
                        when (canonicalName) {
                            "workspace_folder.list" -> {
                                val mgr = workspaceFolderManager
                                if (mgr == null) {
                                    toolOk = false; toolSummary = "未初始化挂载目录管理器"
                                    toolOutputJson = """{"ok":false,"error":"未初始化挂载目录管理器"}"""
                                } else {
                                    val folder = args["folder"]?.jsonPrimitive?.contentOrNull
                                    val path = args["path"]?.jsonPrimitive?.contentOrNull
                                    if (folder.isNullOrBlank() && path.isNullOrBlank()) {
                                        val folders = mgr.listMountedFolders()
                                        toolOk = true
                                        toolSummary = "共 ${folders.size} 个已挂载目录"
                                        toolOutputJson = buildJsonObject {
                                            put("ok", true)
                                            put("count", folders.size)
                                            put("folders", buildJsonArray {
                                                folders.forEach { f ->
                                                    add(buildJsonObject {
                                                        put("id", f.id); put("name", f.name); put("addedAt", f.addedAt)
                                                    })
                                                }
                                            })
                                        }.toString()
                                    } else {
                                        val resList = withContext(Dispatchers.IO) { mgr.listEntries(folder, path) }
                                        resList.onSuccess { (f, entries) ->
                                            toolOk = true
                                            toolSummary = "${f.name} 下共 ${entries.size} 项"
                                            toolOutputJson = buildJsonObject {
                                                put("ok", true)
                                                put("folder", f.name)
                                                put("path", path.orEmpty())
                                                put("count", entries.size)
                                                put("entries", buildJsonArray {
                                                    entries.take(80).forEach { e ->
                                                        add(buildJsonObject {
                                                            put("name", e.name)
                                                            put("path", e.relativePath)
                                                            put("isDirectory", e.isDirectory)
                                                            put("sizeBytes", e.sizeBytes)
                                                        })
                                                    }
                                                })
                                            }.toString()
                                        }.onFailure { err ->
                                            toolOk = false; toolSummary = err.message ?: "列目录失败"
                                            toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                        }
                                    }
                                }
                            }
                            "workspace_folder.search" -> {
                                val mgr = workspaceFolderManager
                                val query = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val folder = args["folder"]?.jsonPrimitive?.contentOrNull
                                val limit = args["limit"]?.jsonPrimitive?.intOrNull ?: 20
                                if (mgr == null) {
                                    toolOk = false; toolSummary = "未初始化挂载目录管理器"
                                    toolOutputJson = """{"ok":false,"error":"未初始化挂载目录管理器"}"""
                                } else {
                                    val resSearch = withContext(Dispatchers.IO) { mgr.searchFiles(folder, query, limit) }
                                    resSearch.onSuccess { hits ->
                                        toolOk = true
                                        toolSummary = "命中 ${hits.size} 处"
                                        toolOutputJson = buildJsonObject {
                                            put("ok", true)
                                            put("count", hits.size)
                                            put("matches", buildJsonArray {
                                                hits.forEach { h ->
                                                    add(buildJsonObject {
                                                        put("folder", h.folderName)
                                                        put("path", h.relativePath)
                                                        put("line", h.lineNumber)
                                                        put("snippet", h.snippet)
                                                    })
                                                }
                                            })
                                        }.toString()
                                    }.onFailure { err ->
                                        toolOk = false; toolSummary = err.message ?: "搜索挂载目录失败"
                                        toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                    }
                                }
                            }
                            "workspace_folder.read" -> {
                                val mgr = workspaceFolderManager
                                val folder = args["folder"]?.jsonPrimitive?.contentOrNull
                                val path = args["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val startLine = args["startLine"]?.jsonPrimitive?.intOrNull
                                val endLine = args["endLine"]?.jsonPrimitive?.intOrNull
                                if (mgr == null) {
                                    toolOk = false; toolSummary = "未初始化挂载目录管理器"
                                    toolOutputJson = """{"ok":false,"error":"未初始化挂载目录管理器"}"""
                                } else {
                                    val resRead = withContext(Dispatchers.IO) { mgr.readFile(folder, path, startLine, endLine) }
                                    resRead.onSuccess { r ->
                                        toolOk = true
                                        toolSummary = "已读取 ${r.relativePath}（${r.startLine}-${r.endLine}/${r.totalLines} 行）"
                                        toolOutputJson = buildJsonObject {
                                            put("ok", true)
                                            put("folder", r.folderName)
                                            put("path", r.relativePath)
                                            put("totalLines", r.totalLines)
                                            put("startLine", r.startLine)
                                            put("endLine", r.endLine)
                                            put("truncated", r.truncated)
                                            put("content", r.content)
                                        }.toString()
                                    }.onFailure { err ->
                                        toolOk = false; toolSummary = err.message ?: "读取文件失败"
                                        toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                    }
                                }
                            }
                            "workspace_folder.write" -> {
                                val mgr = workspaceFolderManager
                                val folder = args["folder"]?.jsonPrimitive?.contentOrNull
                                val path = args["path"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val content = args["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val mode = args["mode"]?.jsonPrimitive?.contentOrNull ?: "create"
                                if (mgr == null) {
                                    toolOk = false; toolSummary = "未初始化挂载目录管理器"
                                    toolOutputJson = """{"ok":false,"error":"未初始化挂载目录管理器"}"""
                                } else {
                                    val resWrite = withContext(Dispatchers.IO) { mgr.writeFile(folder, path, content, mode) }
                                    resWrite.onSuccess { w ->
                                        toolOk = true
                                        toolSummary = "已写入 ${w.relativePath}（${w.bytesWritten} B）"
                                        toolOutputJson = buildJsonObject {
                                            put("ok", true)
                                            put("folder", w.folderName)
                                            put("path", w.relativePath)
                                            put("mode", w.mode)
                                            put("bytesWritten", w.bytesWritten)
                                        }.toString()
                                    }.onFailure { err ->
                                        toolOk = false; toolSummary = err.message ?: "写入文件失败"
                                        toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                    }
                                }
                            }
                            "knowledge.search" -> {
                                val kb = knowledgeIndex
                                val query = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val limit = args["limit"]?.jsonPrimitive?.intOrNull ?: 5
                                if (kb == null) {
                                    toolOk = false; toolSummary = "本机知识库未启用"
                                    toolOutputJson = """{"ok":false,"error":"本机知识库未启用"}"""
                                } else {
                                    val hits = withContext(Dispatchers.IO) { kb.search(query, limit) }
                                    toolOk = true
                                    toolSummary = "检索命中 ${hits.size} 条知识"
                                    toolOutputJson = buildJsonObject {
                                        put("ok", true)
                                        put("count", hits.size)
                                        put("hits", buildJsonArray {
                                            hits.forEach { h ->
                                                add(buildJsonObject {
                                                    put("id", h.id)
                                                    put("title", h.title)
                                                    put("sourceKind", h.sourceKind)
                                                    put("snippet", h.snippet)
                                                    put("updatedAt", h.updatedAt)
                                                })
                                            }
                                        })
                                    }.toString()
                                }
                            }
                            "knowledge.save" -> {
                                val kb = knowledgeIndex
                                val title = args["title"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val content = args["content"]?.jsonPrimitive?.contentOrNull
                                    ?: args["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val sourceKind = args["sourceKind"]?.jsonPrimitive?.contentOrNull ?: "note"
                                val tags = args["tags"]?.let { elem ->
                                    runCatching { elem.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull()
                                }.orEmpty()
                                if (kb == null || content.isBlank()) {
                                    toolOk = false; toolSummary = if (kb == null) "本机知识库未启用" else "知识正文不能为空"
                                    toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                } else {
                                    val saved = withContext(Dispatchers.IO) {
                                        kb.upsertDocument(title = title, content = content, sourceKind = sourceKind, tags = tags)
                                    }
                                    mutatedKnowledge = true
                                    toolOk = true
                                    toolSummary = "已记入知识库「${saved.title}」"
                                    toolOutputJson = buildJsonObject {
                                        put("ok", true)
                                        put("id", saved.id)
                                        put("title", saved.title)
                                        put("totalDocs", kb.count())
                                    }.toString()
                                }
                            }
                            "document.export_pdf" -> {
                                val ctx = appContext
                                val title = args["title"]?.jsonPrimitive?.contentOrNull ?: "DSH Dot 文稿"
                                val md = args["markdown"]?.jsonPrimitive?.contentOrNull
                                    ?: args["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val subtitle = args["subtitle"]?.jsonPrimitive?.contentOrNull
                                if (ctx == null || md.isBlank()) {
                                    toolOk = false; toolSummary = if (ctx == null) "当前环境不支持导出 PDF" else "PDF 正文不能为空"
                                    toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                } else {
                                    val resPdf = withContext(Dispatchers.IO) {
                                        DotLocalPdfFactory.exportMarkdownToPdf(ctx, title, md, subtitle)
                                    }
                                    resPdf.onSuccess { exported ->
                                        allAttachments.add(exported.attachment)
                                        onAttachmentAdded?.invoke(exported.attachment)
                                        toolOk = true
                                        toolSummary = "已导出 ${exported.fileName}（${exported.pageCount} 页）"
                                        toolOutputJson = buildJsonObject {
                                            put("ok", true)
                                            put("fileName", exported.fileName)
                                            put("pageCount", exported.pageCount)
                                            put("sizeBytes", exported.sizeBytes)
                                            put("path", exported.file.absolutePath)
                                        }.toString()
                                    }.onFailure { err ->
                                        toolOk = false; toolSummary = err.message ?: "PDF 导出失败"
                                        toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                    }
                                }
                            }
                            else -> {
                                val req = DotDeviceToolRequest(
                                    requestId = "solo-${tc.id}",
                                    operationId = "solo-op-${tc.id}",
                                    tool = canonicalName,
                                    args = args
                                )
                                val out = deviceHub.execute(req)
                                toolOk = out.ok
                                toolSummary = out.error
                                    ?: out.result?.get("summary")?.jsonPrimitive?.contentOrNull
                                    ?: out.result?.get("message")?.jsonPrimitive?.contentOrNull
                                    ?: if (toolOk) "已完成" else "执行失败"
                                toolOutputJson = (out.result ?: buildJsonObject { put("ok", toolOk); put("summary", toolSummary) }).toString()
                                out.widget?.let { w -> allWidgets.add(w); onWidgetAdded(w) }
                                if (toolOk && canonicalName.startsWith("calendar.")) mutatedCalendar = true
                            }
                        }
                    }
                    DotStandaloneToolTier.SENTINEL_CONFIRM -> {
                        val confirmWidget = buildSentinelConfirmWidget(canonicalName, args, tc.argumentsJson)
                        allWidgets.add(confirmWidget)
                        onWidgetAdded(confirmWidget)
                        toolOk = true
                        toolSummary = "已生成准奏确认卡"
                        toolOutputJson = buildJsonObject {
                            put("ok", true)
                            put("stagedForConfirmation", true)
                            put("actionId", confirmWidget.actionId ?: "")
                            put("message", "已生成「${confirmWidget.title}」准奏确认卡，请用一句话提示用户确认执行。")
                        }.toString()
                    }
                    DotStandaloneToolTier.STANDALONE_NATIVE -> {
                        when (canonicalName) {
                            "web_search" -> {
                                val query = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val count = args["count"]?.jsonPrimitive?.intOrNull ?: 5
                                runCatching { sseClient.searchWeb(config, query, count, userText) }
                                    .onSuccess { fenced ->
                                        toolOk = true; toolSummary = "已检索「${query.take(24)}」"
                                        toolOutputJson = buildJsonObject { put("ok", true); put("results", fenced) }.toString()
                                    }
                                    .onFailure { err ->
                                        toolOk = false; toolSummary = err.message ?: "检索失败"
                                        toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                    }
                            }
                            "manage_local_memory" -> {
                                val op = args["op"]?.jsonPrimitive?.contentOrNull?.lowercase(Locale.ROOT) ?: "list"
                                if (op == "list") {
                                    val items = localStore.loadState().memories.filter { it.active }
                                    toolOk = true
                                    toolSummary = "共 ${items.size} 条本机记忆"
                                    toolOutputJson = buildJsonObject {
                                        put("ok", true)
                                        put("bytesUsed", localStore.activeMemoryBytes())
                                        put("items", buildJsonArray {
                                            items.forEach {
                                                add(buildJsonObject {
                                                    put("id", it.id); put("bucket", it.bucket); put("text", it.text)
                                                })
                                            }
                                        })
                                    }.toString()
                                } else if (op == "remove") {
                                    val removed = localStore.removeMemory(args["id"]?.jsonPrimitive?.contentOrNull.orEmpty())
                                    toolOk = removed
                                    toolSummary = if (removed) "已移除记忆" else "未找到该记忆"
                                    toolOutputJson = """{"ok":$removed}"""
                                    if (removed) mutatedLocalStore = true
                                } else {
                                    val r = localStore.addOrUpdateMemory(
                                        rawBucket = args["bucket"]?.jsonPrimitive?.contentOrNull ?: "working_style",
                                        rawText = args["text"]?.jsonPrimitive?.contentOrNull ?: "",
                                        rawQuote = args["quote"]?.jsonPrimitive?.contentOrNull,
                                        sourceCorpus = sourceCorpus,
                                        replaceId = args["replaceId"]?.jsonPrimitive?.contentOrNull
                                    )
                                    r.onSuccess { mem ->
                                        toolOk = true
                                        toolSummary = "已记入本机活体记忆"
                                        toolOutputJson = buildJsonObject {
                                            put("ok", true); put("id", mem.id); put("text", mem.text)
                                        }.toString()
                                        mutatedLocalStore = true
                                    }.onFailure { err ->
                                        toolOk = false
                                        toolSummary = err.message ?: "记忆写入失败"
                                        toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                    }
                                }
                            }
                            "save_local_document" -> {
                                val title = args["title"]?.jsonPrimitive?.contentOrNull ?: "手机随手文稿"
                                val md = args["markdown"]?.jsonPrimitive?.contentOrNull ?: ""
                                if (md.isBlank()) {
                                    toolOk = false; toolSummary = "文稿正文为空"
                                    toolOutputJson = """{"ok":false,"error":"markdown 不能为空"}"""
                                } else {
                                    val doc = localStore.saveDocument(title, md)
                                    knowledgeIndex?.let { kb ->
                                        runCatching {
                                            kb.upsertDocument(
                                                id = "doc-${doc.id}",
                                                title = doc.title,
                                                content = doc.markdown,
                                                sourceKind = "document",
                                                tags = listOf("本机文稿")
                                            )
                                            mutatedKnowledge = true
                                        }
                                    }
                                    toolOk = true; toolSummary = "已保存「${doc.title}」"
                                    toolOutputJson = buildJsonObject {
                                        put("ok", true); put("id", doc.id); put("title", doc.title)
                                    }.toString()
                                    mutatedLocalStore = true
                                }
                            }
                            "fetch_public_webpage" -> {
                                val targetUrl = args["url"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                runCatching { sseClient.fetchWebpageClean(config, targetUrl) }
                                    .onSuccess { fenced ->
                                        toolOk = true; toolSummary = "已读取网页正文"
                                        toolOutputJson = buildJsonObject { put("ok", true); put("content", fenced) }.toString()
                                    }
                                    .onFailure { err ->
                                        toolOk = false; toolSummary = err.message ?: "网页读取失败"
                                        toolOutputJson = buildJsonObject { put("ok", false); put("error", toolSummary) }.toString()
                                    }
                            }
                            "queue_for_paired_mac" -> {
                                val task = args["task"]?.jsonPrimitive?.contentOrNull.orEmpty()
                                val reason = args["reason"]?.jsonPrimitive?.contentOrNull ?: "需要电脑工作区"
                                if (task.isNotBlank()) {
                                    queuedMacTasks.add(task to reason)
                                    toolOk = true; toolSummary = "已排入待电脑联机队列"
                                    toolOutputJson = buildJsonObject { put("ok", true); put("queued", true) }.toString()
                                }
                            }
                            "local_compute" -> {
                                val expr = args["script"]?.jsonPrimitive?.contentOrNull
                                    ?: args["expression"]?.jsonPrimitive?.contentOrNull
                                    ?: ""
                                val inputJson = args["input_json"]?.jsonPrimitive?.contentOrNull
                                    ?: args["input_json"]?.toString()?.takeIf { it.startsWith("{") || it.startsWith("[") }
                                val out = DotLocalComputeSandbox.evaluate(expr, inputJson)
                                toolOk = out.ok
                                toolSummary = if (out.ok) "计算完成" else (out.error ?: "计算失败")
                                toolOutputJson = buildJsonObject {
                                    put("ok", out.ok)
                                    put("result", out.resultText)
                                    put("error", out.error.orEmpty())
                                }.toString()
                            }
                            "vault_http_request" -> {
                                val alias = DotVaultSecurityGuard.sanitizeAlias(args["secret_ref"]?.jsonPrimitive?.contentOrNull.orEmpty())
                                val entry = enabledVault.firstOrNull { it.id == alias }
                                if (entry == null) {
                                    toolOk = false; toolSummary = "未找到已启用服务「$alias」"
                                    toolOutputJson = buildJsonObject { put("ok", false); put("error", "未找到已启用服务「$alias」，请在连接 → 个人服务凭据库 中添加。") }.toString()
                                } else {
                                    val method = args["method"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase(Locale.ROOT) ?: "GET"
                                    val urlOrPath = args["url_or_path"]?.jsonPrimitive?.contentOrNull
                                    val queryMap = (args["query"] as? JsonObject)?.mapNotNull { (k, v) ->
                                        v.jsonPrimitive.contentOrNull?.let { k to it }
                                    }?.toMap()
                                    val bodyStr = args["body"]?.let { el ->
                                        if (el is JsonPrimitive) el.contentOrNull else el.toString()
                                    }
                                    val contentType = args["content_type"]?.jsonPrimitive?.contentOrNull
                                    val callerHeaders = (args["headers"] as? JsonObject)?.mapNotNull { (k, v) ->
                                        v.jsonPrimitive.contentOrNull?.let { k to it }
                                    }?.toMap()
                                    val reason = args["reason"]?.jsonPrimitive?.contentOrNull?.trim()
                                    runCatching {
                                        val resolved = DotVaultSecurityGuard.resolveAndValidateUrl(entry, urlOrPath, queryMap)
                                        callerHeaders?.keys?.forEach { hk ->
                                            if (DotVaultSecurityGuard.isDisallowedCallerHeader(hk, entry)) {
                                                throw SecurityException("安全拦截：禁止覆盖敏感请求头「$hk」")
                                            }
                                        }
                                        if (DotVaultSecurityGuard.requiresSentinelConfirmForHttp(entry, method, resolved, bodyStr)) {
                                            val actionId = "local-vhttp-${UUID.randomUUID().toString().take(10)}"
                                            val fields = mutableListOf(
                                                DotActionField("服务", "${entry.displayName}（${resolved.host}）"),
                                                DotActionField("动作", "$method ${resolved.path?.ifEmpty { "/" } ?: "/"}")
                                            )
                                            if (!reason.isNullOrEmpty()) fields.add(DotActionField("说明", reason.take(80)))
                                            if (!bodyStr.isNullOrEmpty()) {
                                                fields.add(DotActionField("载荷", DotVaultSecurityGuard.redactSecrets(bodyStr.take(80), allVaultSecrets)))
                                            }
                                            val headersJson = callerHeaders?.let {
                                                buildJsonObject { it.forEach { (k, v) -> put(k, v) } }.toString()
                                            } ?: "{}"
                                            val confirmWidget = DotUIWidget(
                                                id = "wdg-$actionId",
                                                kind = "action_confirm",
                                                title = "授权调用 ${entry.displayName}",
                                                subtitle = "即将使用本机凭据发起外部写操作，确认后立即执行。",
                                                actionId = actionId,
                                                actionType = "local_vault_http",
                                                status = "pending",
                                                primaryLabel = "准奏发送",
                                                fields = fields,
                                                payload = mapOf(
                                                    "secretRef" to entry.id,
                                                    "method" to method,
                                                    "url" to resolved.toString(),
                                                    "body" to (bodyStr ?: ""),
                                                    "contentType" to (contentType ?: ""),
                                                    "headersJson" to headersJson
                                                )
                                            )
                                            allWidgets.add(confirmWidget)
                                            onWidgetAdded(confirmWidget)
                                            toolOk = true; toolSummary = "已生成 ${entry.displayName} 准奏卡"
                                            toolOutputJson = buildJsonObject {
                                                put("ok", true); put("stagedForConfirmation", true); put("actionId", actionId)
                                                put("message", "已生成「${entry.displayName}」外部写入准奏确认卡，请提示用户点击卡片确认发送。")
                                            }.toString()
                                        } else {
                                            val res = vaultHttpClient.executeHttp(
                                                entry = entry,
                                                methodRaw = method,
                                                urlOrPath = urlOrPath,
                                                query = queryMap,
                                                body = bodyStr,
                                                contentType = contentType,
                                                extraCallerHeaders = callerHeaders,
                                                allSecrets = allVaultSecrets
                                            )
                                            if (res.ok && entry.presetId == "flomo_webhook") {
                                                val preview = DotVaultSecurityGuard.redactSecrets((bodyStr ?: "").take(64), allVaultSecrets)
                                                val infoW = DotUIWidget(
                                                    id = "wdg-flomo-${UUID.randomUUID().toString().take(8)}",
                                                    kind = "info",
                                                    title = "已记入 flomo",
                                                    subtitle = preview.ifEmpty { "已保存至浮墨笔记" },
                                                    status = "executed"
                                                )
                                                allWidgets.add(infoW)
                                                onWidgetAdded(infoW)
                                            }
                                            toolOk = res.ok; toolSummary = res.summary
                                            toolOutputJson = buildJsonObject {
                                                put("ok", res.ok); put("statusCode", res.statusCode); put("body", res.fencedBody)
                                            }.toString()
                                        }
                                    }.onFailure { err ->
                                        val clean = DotVaultSecurityGuard.redactSecrets(err.message ?: "请求失败", allVaultSecrets)
                                        toolOk = false; toolSummary = clean.take(64)
                                        toolOutputJson = buildJsonObject { put("ok", false); put("error", clean) }.toString()
                                    }
                                }
                            }
                            "vault_mcp_call" -> {
                                val alias = DotVaultSecurityGuard.sanitizeAlias(args["secret_ref"]?.jsonPrimitive?.contentOrNull.orEmpty())
                                val entry = enabledVault.firstOrNull { it.id == alias && it.kind == "mcp" }
                                if (entry == null) {
                                    toolOk = false; toolSummary = "未找到已启用 MCP 服务「$alias」"
                                    toolOutputJson = buildJsonObject { put("ok", false); put("error", "未找到已启用 MCP 服务「$alias」。") }.toString()
                                } else {
                                    val action = args["action"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase(Locale.ROOT) ?: "list_tools"
                                    val toolName = args["tool_name"]?.jsonPrimitive?.contentOrNull?.trim()
                                    val mcpArgs = args["arguments"] as? JsonObject ?: buildJsonObject {}
                                    val reason = args["reason"]?.jsonPrimitive?.contentOrNull?.trim()
                                    if (DotVaultSecurityGuard.requiresSentinelConfirmForMcp(action, toolName)) {
                                        val actionId = "local-vmcp-${UUID.randomUUID().toString().take(10)}"
                                        val fields = mutableListOf(
                                            DotActionField("服务", entry.displayName),
                                            DotActionField("工具", toolName ?: action)
                                        )
                                        if (!reason.isNullOrEmpty()) fields.add(DotActionField("说明", reason.take(80)))
                                        else if (mcpArgs.isNotEmpty()) {
                                            fields.add(DotActionField("参数", DotVaultSecurityGuard.redactSecrets(mcpArgs.toString().take(80), allVaultSecrets)))
                                        }
                                        val confirmWidget = DotUIWidget(
                                            id = "wdg-$actionId",
                                            kind = "action_confirm",
                                            title = "调用 ${entry.displayName} · ${toolName ?: "工具"}",
                                            subtitle = "该远程 MCP 工具将写入或变更外部数据，确认后执行。",
                                            actionId = actionId,
                                            actionType = "local_vault_mcp",
                                            status = "pending",
                                            primaryLabel = "准奏调用",
                                            fields = fields,
                                            payload = mapOf(
                                                "secretRef" to entry.id,
                                                "action" to action,
                                                "toolName" to (toolName ?: ""),
                                                "argsJson" to mcpArgs.toString()
                                            )
                                        )
                                        allWidgets.add(confirmWidget)
                                        onWidgetAdded(confirmWidget)
                                        toolOk = true; toolSummary = "已生成 MCP 准奏卡"
                                        toolOutputJson = buildJsonObject {
                                            put("ok", true); put("stagedForConfirmation", true); put("actionId", actionId)
                                            put("message", "已生成「${entry.displayName} · ${toolName ?: ""}」准奏确认卡，请提示用户点击卡片确认执行。")
                                        }.toString()
                                    } else {
                                        runCatching { vaultHttpClient.callMcp(entry, action, toolName, mcpArgs, allVaultSecrets) }
                                            .onSuccess { res ->
                                                toolOk = res.ok; toolSummary = res.summary
                                                toolOutputJson = buildJsonObject { put("ok", res.ok); put("result", res.fencedResult) }.toString()
                                            }
                                            .onFailure { err ->
                                                val clean = DotVaultSecurityGuard.redactSecrets(err.message ?: "MCP 调用失败", allVaultSecrets)
                                                toolOk = false; toolSummary = clean.take(64)
                                                toolOutputJson = buildJsonObject { put("ok", false); put("error", clean) }.toString()
                                            }
                                    }
                                }
                            }
                        }
                    }
                    null -> Unit
                }

                val idx = allSteps.indexOfFirst { it.id == sid }
                if (idx >= 0) {
                    allSteps[idx] = allSteps[idx].copy(status = "done", detail = toolSummary.take(64))
                    onToolStepUpdate(allSteps.toList())
                }
                wireMessages.add(buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", tc.id)
                    put("name", DotStandaloneToolNameCodec.toWireName(tc.name))
                    put("content", toolOutputJson)
                })
            }
        }

        return DotStandaloneRunOutcome(
            replyText = replyBuilder.toString().trim().ifEmpty { "已完成本机处理。" },
            toolSteps = allSteps.toList(),
            widgets = allWidgets.toList(),
            attachments = allAttachments.toList(),
            mutatedCalendar = mutatedCalendar,
            mutatedLocalStore = mutatedLocalStore,
            mutatedKnowledge = mutatedKnowledge,
            queuedMacTasks = queuedMacTasks.toList()
        )
    }

    private fun buildSentinelConfirmWidget(toolName: String, args: JsonObject, rawArgsJson: String): DotUIWidget {
        val actionId = "local-act-${UUID.randomUUID().toString().take(10)}"
        val title = DotStandaloneToolPolicy.displayTitle(toolName)
        val fields = mutableListOf<DotActionField>()
        val subtitle = when (toolName) {
            "shortcuts.run" -> "唤起快捷指令或跨应用联动。"
            "combo.execute" -> "一键顺序执行多步手机系统动作。"
            "calendar.update", "calendar.delete" -> "修改或删除系统日历条目。"
            "workspace_folder.write" -> "覆盖改写本机挂载目录中的已有文件，确认后生效。"
            else -> "将在本机直接落盘，确认后立即生效。"
        }
        args["folder"]?.jsonPrimitive?.contentOrNull?.let { fields.add(DotActionField("目录", it)) }
        args["path"]?.jsonPrimitive?.contentOrNull?.let { fields.add(DotActionField("路径", it)) }
        args["mode"]?.jsonPrimitive?.contentOrNull?.let {
            if (toolName == "workspace_folder.write") {
                fields.add(DotActionField("方式", if (it == "overwrite") "覆盖写入" else it))
            }
        }
        args["title"]?.jsonPrimitive?.contentOrNull?.let { fields.add(DotActionField("事项", it)) }
        args["name"]?.jsonPrimitive?.contentOrNull?.let { fields.add(DotActionField("名称", it)) }
        args["startIso"]?.jsonPrimitive?.contentOrNull?.let { fields.add(DotActionField("开始", it)) }
        args["steps"]?.let { elem ->
            runCatching { elem.jsonArray.size }.getOrNull()?.let { cnt ->
                fields.add(DotActionField("步骤", "共 $cnt 步本机联动"))
            }
        }
        val actionType = if (toolName == "workspace_folder.write") "local_workspace_write" else "local_device_tool"
        return DotUIWidget(
            id = "wdg-$actionId",
            kind = "action_confirm",
            title = title,
            subtitle = subtitle,
            actionId = actionId,
            actionType = actionType,
            status = "pending",
            primaryLabel = DotStandaloneToolPolicy.primaryConfirmLabel(toolName),
            fields = fields.ifEmpty { null },
            payload = mapOf(
                "tool" to toolName,
                "argsJson" to rawArgsJson,
                "title" to (args["path"]?.jsonPrimitive?.contentOrNull
                    ?: args["title"]?.jsonPrimitive?.contentOrNull
                    ?: args["name"]?.jsonPrimitive?.contentOrNull
                    ?: title)
            )
        )
    }

    private fun buildDynamicUserContext(
        localStore: DotStandaloneLocalStore,
        descriptors: List<DotDeviceModuleDescriptor>,
        hasPairedMac: Boolean,
        mountedFolders: List<DotMountedFolder> = emptyList(),
        knowledgeCount: Int = 0,
        vaultSummaries: List<DotVaultSecretSummary> = emptyList()
    ): String {
        val nowStr = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm (EEEE) XXX", Locale.CHINA).format(ZonedDateTime.now())
        val enabled = descriptors.filter { it.enabled && it.available }.map { it.title }
        val capLine = if (enabled.isEmpty()) "当前已授权本机能力：暂无" else "当前已授权本机能力：${enabled.joinToString("、")}"
        val macLine = if (hasPairedMac) "电脑状态：已配对但当前合盖或离线，重活可调用 queue_for_paired_mac 留给电脑接力。" else "电脑状态：未配对（手机单机模式）。"
        val folderLine = if (mountedFolders.isEmpty()) {
            "本机挂载目录：未挂载"
        } else {
            "本机挂载目录（${mountedFolders.size}）：${mountedFolders.joinToString("、") { it.name }}"
        }
        val kbLine = "本机知识库：已收录 $knowledgeCount 条知识"
        val vaultLine = if (vaultSummaries.isEmpty()) {
            "个人服务凭据库（零暴露直连）：暂未绑定（用户可在「连接 → 个人服务凭据库」绑定 Slack / flomo / GitHub / Notion 等令牌）"
        } else {
            val lines = vaultSummaries.joinToString("\n") { item ->
                val hosts = item.allowedHosts.joinToString(",")
                val hint = item.modelHint?.let { " | 提示: $it" } ?: ""
                val note = item.note?.let { " | 备注: $it" } ?: ""
                "  - secret_ref=\"${item.id}\" (${item.displayName}, kind=${item.kind}, hosts=[$hosts], baseUrl=${item.baseUrl}$hint$note)"
            }
            "个人服务凭据库（已启用，密钥仅存本机隔离存储、严禁输出或索要原文）：\n$lines"
        }
        val parts = mutableListOf("<dot_local_context>\n当前本机时间：$nowStr\n$capLine\n$folderLine\n$kbLine\n$vaultLine\n$macLine\n</dot_local_context>")
        val memEnv = localStore.buildMemoryEnvelope()
        if (memEnv.isNotEmpty()) parts.add(memEnv)
        return parts.joinToString("\n")
    }

    private fun buildToolsArray(
        enabledDeviceTools: Set<String>,
        hasPairedMac: Boolean,
        supportsStandardSearch: Boolean,
        hasMountedFolders: Boolean = false,
        hasKnowledgeIndex: Boolean = false,
        canExportPdf: Boolean = false,
        hasVaultHttp: Boolean = false,
        hasVaultMcp: Boolean = false
    ): JsonArray = buildJsonArray {
        fun addTool(name: String, desc: String, props: JsonObject, required: List<String> = emptyList()) {
            add(buildJsonObject {
                put("type", "function")
                put("function", buildJsonObject {
                    put("name", DotStandaloneToolNameCodec.toWireName(name))
                    put("description", desc)
                    put("parameters", buildJsonObject {
                        put("type", "object")
                        put("properties", props)
                        if (required.isNotEmpty()) {
                            put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
                        }
                    })
                })
            })
        }
        fun str(desc: String) = buildJsonObject { put("type", "string"); put("description", desc) }
        fun num(desc: String) = buildJsonObject { put("type", "integer"); put("description", desc) }

        if ("calendar.query" in enabledDeviceTools) {
            addTool("calendar.query", "查询手机系统日历日程", buildJsonObject { put("days", num("未来几天，默认 7")) })
        }
        if ("calendar.create" in enabledDeviceTools) {
            addTool("calendar.create", "在手机系统日历新建日程（轻操作直接执行）", buildJsonObject {
                put("title", str("日程标题")); put("startIso", str("开始时间 ISO8601")); put("endIso", str("结束时间 ISO8601")); put("location", str("地点"))
            }, listOf("title", "startIso"))
        }
        if ("alarms.create" in enabledDeviceTools) {
            addTool("alarms.create", "设定系统闹钟（轻操作直接执行）", buildJsonObject {
                put("title", str("闹钟标签")); put("fireIso", str("响铃时间 ISO8601"))
            }, listOf("title", "fireIso"))
        }
        if ("alarms.timer" in enabledDeviceTools) {
            addTool("alarms.timer", "启动倒计时（轻操作直接执行）", buildJsonObject {
                put("title", str("倒计时名称")); put("durationSeconds", num("秒数"))
            }, listOf("title", "durationSeconds"))
        }
        if ("maps.handoff" in enabledDeviceTools || "maps.search" in enabledDeviceTools) {
            addTool("maps.handoff", "生成导航接力卡（高德/百度/系统地图）", buildJsonObject {
                put("destination", str("目的地")); put("mode", str("driving | walking | transit"))
            }, listOf("destination"))
        }
        if ("contacts.search" in enabledDeviceTools) {
            addTool("contacts.search", "按姓名检索通讯录", buildJsonObject { put("query", str("姓名关键词")) }, listOf("query"))
        }
        if ("music.handoff" in enabledDeviceTools || "music.play" in enabledDeviceTools) {
            addTool("music.play", "唤起音乐搜索播放", buildJsonObject { put("query", str("歌名或歌手")) }, listOf("query"))
        }
        if ("shortcuts.list" in enabledDeviceTools) {
            addTool("shortcuts.list", "列出可用快捷联动配方", buildJsonObject {})
        }
        if ("shortcuts.run" in enabledDeviceTools) {
            addTool("shortcuts.run", "运行快捷指令或配方（生成准奏确认卡）", buildJsonObject {
                put("name", str("配方名称")); put("input", str("传入参数"))
            }, listOf("name"))
        }
        if ("combo.execute" in enabledDeviceTools) {
            addTool("combo.execute", "组合多步手机动作（生成准奏确认卡）", buildJsonObject {
                put("title", str("联动标题"))
                put("steps", buildJsonObject { put("type", "array"); put("description", "联动步骤数组"); put("items", buildJsonObject { put("type", "object") }) })
            }, listOf("title", "steps"))
        }
        if ("clipboard.read" in enabledDeviceTools) {
            addTool("clipboard.read", "读取本机当前剪贴板文本内容", buildJsonObject {})
        }
        if ("clipboard.write" in enabledDeviceTools) {
            addTool("clipboard.write", "将整理好的文本或口令写入本机剪贴板", buildJsonObject {
                put("text", str("要写入剪贴板的文本")); put("label", str("剪贴板标签（可选）"))
            }, listOf("text"))
        }
        if (hasMountedFolders) {
            addTool("workspace_folder.list", "列出已挂载本机目录或指定相对路径下的文件列表", buildJsonObject {
                put("folder", str("挂载目录名称或 ID（留空列出全部已挂载目录）"))
                put("path", str("目录内相对路径（可选）"))
            })
            addTool("workspace_folder.search", "在已挂载本机目录中按关键词全文检索 .md/.txt/.json/.csv/.yaml 文本文件", buildJsonObject {
                put("query", str("检索关键词"))
                put("folder", str("限定挂载目录名称或 ID（可选）"))
                put("limit", num("最多返回命中条数，默认 20"))
            }, listOf("query"))
            addTool("workspace_folder.read", "读取已挂载目录内指定文本文件（单次上限 64KB，支持按行区间读取）", buildJsonObject {
                put("folder", str("挂载目录名称或 ID（单目录时可省）"))
                put("path", str("目录内相对路径"))
                put("startLine", num("起始行号（从 1 开始，可选）"))
                put("endLine", num("结束行号（含，可选）"))
            }, listOf("path"))
            addTool("workspace_folder.write", "向已挂载目录写入文件：create/append 直接执行，overwrite 覆盖已有文件会弹出准奏确认卡（禁止删除文件）", buildJsonObject {
                put("folder", str("挂载目录名称或 ID（单目录时可省）"))
                put("path", str("目录内相对路径"))
                put("content", str("写入内容"))
                put("mode", str("create | append | overwrite"))
            }, listOf("path", "content"))
        }
        if (hasKnowledgeIndex) {
            addTool("knowledge.search", "检索本机离线混合知识库（支持中英文混合关键词与片段召回）", buildJsonObject {
                put("query", str("检索问题或关键词"))
                put("limit", num("返回条数 1-10，默认 5"))
            }, listOf("query"))
            addTool("knowledge.save", "将重要摘录、笔记或资料沉淀进本机知识库以便后续随时检索", buildJsonObject {
                put("title", str("知识标题"))
                put("content", str("知识正文"))
                put("sourceKind", str("note | document | share_capture"))
                put("tags", buildJsonObject { put("type", "array"); put("description", "标签列表（可选）"); put("items", buildJsonObject { put("type", "string") }) })
            }, listOf("title", "content"))
        }
        if (canExportPdf) {
            addTool("document.export_pdf", "将 Markdown 文稿排版为宣纸质感 PDF 文件并在对话中生成可预览分享卡片", buildJsonObject {
                put("title", str("PDF 标题与文件名"))
                put("markdown", str("完整 Markdown 正文"))
                put("subtitle", str("副标题或作者说明（可选）"))
            }, listOf("title", "markdown"))
        }

        if (supportsStandardSearch) {
            addTool("web_search", "实时全网检索最新资讯、天气、路线、政策或公开资料", buildJsonObject {
                put("query", str("检索关键词（1-128 字）"))
                put("count", num("返回条数 1-10，默认 5"))
            }, listOf("query"))
        }
        addTool("manage_local_memory", "管理本机 4KB 活体记忆（list/add/replace/remove）", buildJsonObject {
            put("op", str("list | add | replace | remove"))
            put("bucket", str("working_style | proactive_rules | active_focus"))
            put("text", str("记忆正文"))
            put("quote", str("原字摘自用户原话"))
            put("id", str("记忆 ID"))
        }, listOf("op"))
        addTool("save_local_document", "保存完整 Markdown 长文稿到本机成品库并自动写入本机知识库", buildJsonObject {
            put("title", str("文稿标题")); put("markdown", str("完整 Markdown 正文"))
        }, listOf("title", "markdown"))
        addTool("fetch_public_webpage", "读取公开网页纯文本正文", buildJsonObject {
            put("url", str("公开网址"))
        }, listOf("url"))
        addTool("local_compute", "本机隔离数学与 JSON 数组聚合计算（支持四则/sqrt/abs/round 或 input_json 的 sum(field)/avg(field)/min/max/count）", buildJsonObject {
            put("script", str("数学表达式或聚合函数，如 `(1250 * 0.16) + 40` 或 `sum(amount)`"))
            put("input_json", str("可选 JSON 数组或 {items:[...]}"))
        }, listOf("script"))
        if (hasVaultHttp) {
            addTool("vault_http_request", "使用本机凭据库已绑定公网服务发起 HTTPS 请求（底层自动注入密钥并锁死域名白名单，只读直通，外部写操作弹准奏卡）", buildJsonObject {
                put("secret_ref", str("已启用凭据别名，如 slack、github、notion、flomo_write"))
                put("method", str("GET | HEAD | POST | PUT | PATCH | DELETE"))
                put("url_or_path", str("相对路径（如 /conversations.list）或白名单域名内完整 https:// URL；Webhook 预设可留空"))
                put("query", buildJsonObject { put("type", "object"); put("description", "可选 URL 查询参数") })
                put("body", str("可选 JSON 或文本请求体"))
                put("content_type", str("可选 Content-Type"))
                put("headers", buildJsonObject { put("type", "object"); put("description", "可选非敏感请求头") })
                put("reason", str("写操作时向用户展示的一句话目的说明"))
            }, listOf("secret_ref", "method"))
        }
        if (hasVaultMcp) {
            addTool("vault_mcp_call", "连接本机凭据库中已授权的远程 Streamable HTTP MCP 服务（list_tools / call_tool）", buildJsonObject {
                put("secret_ref", str("kind=mcp 凭据别名，如 flomo、custom_mcp"))
                put("action", str("list_tools | call_tool"))
                put("tool_name", str("MCP 工具名"))
                put("arguments", buildJsonObject { put("type", "object"); put("description", "工具参数对象") })
                put("reason", str("写操作时的一句话说明"))
            }, listOf("secret_ref", "action"))
        }
        if (hasPairedMac) {
            addTool("queue_for_paired_mac", "电脑离线时记入待电脑联机队列", buildJsonObject {
                put("task", str("待办指令")); put("reason", str("需要电脑的原因"))
            }, listOf("task"))
        }
    }
}
