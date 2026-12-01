package ai.finvo.dot.mobile.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.util.Base64
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.*

// MARK: - Stage 20.5 Zero-Exposure Secret Vault Models & Security Guard (Android)

@Serializable
data class DotVaultSecretEntry(
    val id: String,
    val displayName: String,
    val presetId: String = "custom_rest",
    val kind: String = "rest", // rest | mcp | webhook
    val allowedHosts: List<String> = emptyList(),
    val baseUrl: String = "",
    val authScheme: String = "bearer", // bearer | header | webhook_url | raw_auth
    val authHeaderName: String = "Authorization",
    val extraHeaders: Map<String, String> = emptyMap(),
    val secretValue: String = "",
    val note: String? = null,
    val enabled: Boolean = true,
    val updatedAt: String = Instant.now().toString()
) {
    fun normalized(): DotVaultSecretEntry = copy(
        id = DotVaultSecurityGuard.sanitizeAlias(id),
        displayName = displayName.trim(),
        allowedHosts = DotVaultSecurityGuard.normalizeAllowedHosts(allowedHosts, baseUrl),
        baseUrl = baseUrl.trim().trimEnd('/'),
        authHeaderName = authHeaderName.trim().ifEmpty { "Authorization" },
        secretValue = secretValue.trim(),
        note = note?.trim()?.takeIf { it.isNotEmpty() }
    )

    fun summary(): DotVaultSecretSummary {
        val preset = DotVaultPresetCatalog.preset(presetId)
        return DotVaultSecretSummary(
            id = id,
            displayName = displayName,
            presetId = presetId,
            kind = kind,
            allowedHosts = allowedHosts,
            baseUrl = baseUrl,
            authScheme = authScheme,
            maskedPreview = mask(secretValue),
            note = note,
            enabled = enabled,
            updatedAt = updatedAt,
            modelHint = preset?.modelHint
        )
    }

    companion object {
        fun mask(raw: String): String {
            val clean = raw.trim()
            if (clean.isEmpty()) return "未配置"
            if (clean.lowercase(Locale.ROOT).startsWith("https://")) {
                val host = runCatching { URI(clean).host }.getOrNull()
                if (!host.isNullOrBlank()) {
                    val tail = if (clean.length > 6) clean.takeLast(4) else ""
                    return "$host/•••$tail"
                }
            }
            if (clean.length >= 12) {
                return "${clean.take(5)}••••${clean.takeLast(4)}"
            }
            return "••••••••"
        }
    }
}

@Serializable
data class DotVaultSecretSummary(
    val id: String,
    val displayName: String,
    val presetId: String,
    val kind: String,
    val allowedHosts: List<String>,
    val baseUrl: String,
    val authScheme: String,
    val maskedPreview: String,
    val note: String? = null,
    val enabled: Boolean = true,
    val updatedAt: String = "",
    val modelHint: String? = null
)

data class DotVaultServicePreset(
    val id: String,
    val title: String,
    val defaultAlias: String,
    val kind: String,
    val baseUrl: String,
    val allowedHosts: List<String>,
    val authScheme: String,
    val authHeaderName: String = "Authorization",
    val extraHeaders: Map<String, String> = emptyMap(),
    val probeMethod: String = "GET",
    val probePath: String = "",
    val tokenPlaceholder: String,
    val setupHint: String,
    val modelHint: String
)

object DotVaultPresetCatalog {
    val all: List<DotVaultServicePreset> = listOf(
        DotVaultServicePreset(
            id = "slack",
            title = "Slack",
            defaultAlias = "slack",
            kind = "rest",
            baseUrl = "https://slack.com/api",
            allowedHosts = listOf("slack.com"),
            authScheme = "bearer",
            probeMethod = "POST",
            probePath = "/auth.test",
            tokenPlaceholder = "粘贴 xoxb-... 或 xoxp-... 令牌",
            setupHint = "支持读频道/消息/搜记录，发消息前会弹准奏确认卡。",
            modelHint = "POST /conversations.list, /conversations.history, /conversations.replies, /users.list, /search.messages (read); /chat.postMessage (write -> Sentinel)"
        ),
        DotVaultServicePreset(
            id = "flomo_mcp",
            title = "flomo MCP",
            defaultAlias = "flomo",
            kind = "mcp",
            baseUrl = "https://flomoapp.com/mcp",
            allowedHosts = listOf("flomoapp.com"),
            authScheme = "bearer",
            probeMethod = "MCP",
            tokenPlaceholder = "粘贴 flomo MCP 个人 Token（flomo 设置 → MCP / API）",
            setupHint = "通过 flomo 官方 MCP（flomoapp.com/mcp）读写与检索笔记。",
            modelHint = "Use vault_mcp_call with secret_ref=\"flomo\": first list_tools, then call read/search or memo write tool."
        ),
        DotVaultServicePreset(
            id = "flomo_webhook",
            title = "flomo 快捷写",
            defaultAlias = "flomo_write",
            kind = "webhook",
            baseUrl = "https://flomoapp.com/iwh/",
            allowedHosts = listOf("flomoapp.com"),
            authScheme = "webhook_url",
            probeMethod = "WEBHOOK",
            tokenPlaceholder = "粘贴 https://flomoapp.com/iwh/...",
            setupHint = "专属加密写入地址，仅存本机隔离存储；随时随手记笔记（只写不读）。",
            modelHint = "POST with JSON {\"content\":\"...\"} and url_or_path=\"\" to create a memo directly."
        ),
        DotVaultServicePreset(
            id = "github",
            title = "GitHub",
            defaultAlias = "github",
            kind = "rest",
            baseUrl = "https://api.github.com",
            allowedHosts = listOf("api.github.com"),
            authScheme = "bearer",
            extraHeaders = mapOf(
                "Accept" to "application/vnd.github+json",
                "X-GitHub-Api-Version" to "2022-11-28"
            ),
            probeMethod = "GET",
            probePath = "/user",
            tokenPlaceholder = "粘贴 ghp_... 或 github_pat_... 令牌",
            setupHint = "支持查仓库/Issue/PR/Release/Star；建 Issue 或评论前会弹准奏确认。",
            modelHint = "GET /user/repos, /repos/{owner}/{repo}/issues, /repos/{owner}/{repo}/releases/latest; POST writes require Sentinel."
        ),
        DotVaultServicePreset(
            id = "notion",
            title = "Notion",
            defaultAlias = "notion",
            kind = "rest",
            baseUrl = "https://api.notion.com/v1",
            allowedHosts = listOf("api.notion.com"),
            authScheme = "bearer",
            extraHeaders = mapOf("Notion-Version" to "2022-06-28"),
            probeMethod = "GET",
            probePath = "/users/me",
            tokenPlaceholder = "粘贴 ntn_... 或 secret_... 集成令牌",
            setupHint = "支持搜页面与查数据库；新建或更新页面前会弹准奏确认卡。",
            modelHint = "POST /search or /databases/{id}/query (read); PATCH/POST pages (write -> Sentinel)."
        ),
        DotVaultServicePreset(
            id = "dida",
            title = "滴答清单",
            defaultAlias = "dida",
            kind = "rest",
            baseUrl = "https://api.dida365.com/open/v1",
            allowedHosts = listOf("api.dida365.com", "mcp.dida365.com"),
            authScheme = "bearer",
            probeMethod = "GET",
            probePath = "/project",
            tokenPlaceholder = "粘贴滴答清单开放接口或 MCP Token",
            setupHint = "支持读写清单与任务；修改或新建外部任务前会弹准奏确认。",
            modelHint = "GET /project, GET /project/{id}/data (read); POST /task (write -> Sentinel)."
        ),
        DotVaultServicePreset(
            id = "super_productivity_mcp",
            title = "Super Productivity (SuperSync MCP)",
            defaultAlias = "super_productivity",
            kind = "mcp",
            baseUrl = "",
            allowedHosts = emptyList(),
            authScheme = "bearer",
            probeMethod = "MCP",
            probePath = "",
            tokenPlaceholder = "粘贴 SuperSync MCP 访问令牌（自定义填写你的 https://<server>/mcp 地址）",
            setupHint = "电脑离线时也可通过 SuperSync MCP 直写收件箱任务；连电脑时优先走电脑端本机 Local REST API。",
            modelHint = "Use vault_mcp_call with secret_ref=\"super_productivity\": list_tools then add/query tasks."
        ),
        DotVaultServicePreset(
            id = "linear",
            title = "Linear",
            defaultAlias = "linear",
            kind = "rest",
            baseUrl = "https://api.linear.app/graphql",
            allowedHosts = listOf("api.linear.app"),
            authScheme = "raw_auth",
            probeMethod = "POST",
            tokenPlaceholder = "粘贴 lin_api_... 密钥",
            setupHint = "支持 GraphQL 查团队与单据；执行 mutation 写操作前会弹准奏确认。",
            modelHint = "POST {\"query\":\"{ viewer { id name } }\"} (GraphQL query=read, mutation=Sentinel)."
        ),
        DotVaultServicePreset(
            id = "feishu_webhook",
            title = "飞书群机器人",
            defaultAlias = "feishu_bot",
            kind = "webhook",
            baseUrl = "https://open.feishu.cn/open-apis/bot/v2/hook/",
            allowedHosts = listOf("open.feishu.cn", "open.larksuite.com"),
            authScheme = "webhook_url",
            probeMethod = "WEBHOOK",
            tokenPlaceholder = "粘贴 https://open.feishu.cn/open-apis/bot/v2/hook/...",
            setupHint = "群通知机器人地址加密存储，发群消息前必经准奏确认。",
            modelHint = "POST {\"msg_type\":\"text\",\"content\":{\"text\":\"...\"}} (Sentinel confirm before send)."
        ),
        DotVaultServicePreset(
            id = "cloudflare",
            title = "Cloudflare",
            defaultAlias = "cloudflare",
            kind = "rest",
            baseUrl = "https://api.cloudflare.com/client/v4",
            allowedHosts = listOf("api.cloudflare.com"),
            authScheme = "bearer",
            probeMethod = "GET",
            probePath = "/user/tokens/verify",
            tokenPlaceholder = "粘贴 Cloudflare API Token",
            setupHint = "支持查看 Workers / DNS 状态；修改配置前会弹准奏确认。",
            modelHint = "GET /user/tokens/verify, /zones (read); writes -> Sentinel."
        ),
        DotVaultServicePreset(
            id = "custom_rest",
            title = "自定义 HTTPS API",
            defaultAlias = "custom_api",
            kind = "rest",
            baseUrl = "",
            allowedHosts = emptyList(),
            authScheme = "bearer",
            probeMethod = "GET",
            tokenPlaceholder = "粘贴 Bearer 密钥或自定义访问令牌",
            setupHint = "绑定后自动锁死该服务的公网 HTTPS 域名白名单，防密钥越界外传。",
            modelHint = "Call relative paths against configured baseUrl (GET=read, writes=Sentinel)."
        ),
        DotVaultServicePreset(
            id = "custom_mcp",
            title = "自定义远程 MCP",
            defaultAlias = "custom_mcp",
            kind = "mcp",
            baseUrl = "",
            allowedHosts = emptyList(),
            authScheme = "bearer",
            probeMethod = "MCP",
            tokenPlaceholder = "粘贴远程 MCP 访问令牌（无鉴权可留空）",
            setupHint = "支持通过标准 HTTPS 流式远程连接任意云端工具服务。",
            modelHint = "Use vault_mcp_call: first action=list_tools, then action=call_tool."
        )
    )

    fun preset(id: String): DotVaultServicePreset? = all.firstOrNull { it.id == id }
}

data class DotVaultClipboardDetection(
    val presetId: String,
    val secretValue: String,
    val suggestedAlias: String
)

object DotVaultSecurityGuard {
    const val MAX_RESPONSE_BYTES = 16_384
    val ALLOWED_METHODS = setOf("GET", "HEAD", "POST", "PUT", "PATCH", "DELETE")
    private val BLOCKED_CALLER_HEADERS = setOf(
        "authorization",
        "proxy-authorization",
        "host",
        "cookie",
        "set-cookie",
        "x-forwarded-for",
        "x-real-ip"
    )
    private val SLACK_READ_PATHS = setOf(
        "/api/auth.test",
        "/api/conversations.list",
        "/api/conversations.history",
        "/api/conversations.replies",
        "/api/conversations.info",
        "/api/conversations.members",
        "/api/users.list",
        "/api/users.info",
        "/api/users.lookupbyemail",
        "/api/search.messages",
        "/api/search.all",
        "/api/team.info",
        "/api/pins.list",
        "/api/bookmarks.list",
        "/api/reactions.get",
        "/api/emoji.list"
    )
    private val MCP_WRITE_TOKENS = listOf(
        "create", "write", "update", "delete", "remove", "post", "send",
        "add", "edit", "archive", "put", "patch", "set", "complete",
        "close", "merge", "publish", "save", "append", "modify", "reply",
        "memo_add", "add_memo", "upsert", "destroy", "revoke"
    )
    private val MCP_READ_TOKENS = listOf(
        "list", "get", "read", "search", "query", "find", "fetch",
        "recent", "tags", "show", "describe", "inspect", "count",
        "status", "info", "history", "ping", "verify", "who", "me"
    )

    fun sanitizeAlias(raw: String): String {
        val sb = StringBuilder()
        for (ch in raw.trim().lowercase(Locale.ROOT)) {
            if (ch.isLetterOrDigit() || ch == '_' || ch == '-') sb.append(ch) else sb.append('_')
        }
        val clean = sb.toString().replace(Regex("_+"), "_").trim('_', '-')
        return if (clean.isEmpty()) "vault_service" else clean.take(32)
    }

    fun normalizeAllowedHosts(rawHosts: List<String>, fallbackBaseUrl: String): List<String> {
        val seen = LinkedHashSet<String>()
        fun addHost(raw: String) {
            val trimmed = raw.trim().lowercase(Locale.ROOT)
            if (trimmed.isEmpty()) return
            val host = if (trimmed.contains("://")) {
                runCatching { URI(trimmed).host?.lowercase(Locale.ROOT) }.getOrNull().orEmpty()
            } else {
                trimmed.substringBefore('/')
            }
            if (host.isEmpty() || DotStandalonePublicWebGuard.isPrivateOrDisallowedHost(host)) return
            seen.add(host)
        }
        rawHosts.forEach { addHost(it) }
        if (fallbackBaseUrl.isNotBlank()) addHost(fallbackBaseUrl)
        return seen.toList()
    }

    fun detectPresetFromClipboard(raw: String): DotVaultClipboardDetection? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.contains('\n')) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        return when {
            lower.startsWith("https://flomoapp.com/iwh/") || lower.startsWith("https://v.flomoapp.com/iwh/") ->
                DotVaultClipboardDetection("flomo_webhook", trimmed, "flomo_write")
            lower.startsWith("https://open.feishu.cn/open-apis/bot/v2/hook/") ||
                lower.startsWith("https://open.larksuite.com/open-apis/bot/v2/hook/") ->
                DotVaultClipboardDetection("feishu_webhook", trimmed, "feishu_bot")
            lower.startsWith("https://flomoapp.com/mcp") ->
                DotVaultClipboardDetection("flomo_mcp", "", "flomo")
            trimmed.startsWith("xoxb-") || trimmed.startsWith("xoxp-") || trimmed.startsWith("xoxe.") ->
                DotVaultClipboardDetection("slack", trimmed, "slack")
            trimmed.startsWith("ghp_") || trimmed.startsWith("github_pat_") || trimmed.startsWith("gho_") ->
                DotVaultClipboardDetection("github", trimmed, "github")
            trimmed.startsWith("ntn_") || trimmed.startsWith("secret_") ->
                DotVaultClipboardDetection("notion", trimmed, "notion")
            trimmed.startsWith("lin_api_") ->
                DotVaultClipboardDetection("linear", trimmed, "linear")
            else -> null
        }
    }

    fun isDisallowedCallerHeader(headerName: String, entry: DotVaultSecretEntry): Boolean {
        val lower = headerName.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return true
        if (lower in BLOCKED_CALLER_HEADERS) return true
        if (lower == entry.authHeaderName.trim().lowercase(Locale.ROOT)) return true
        return false
    }

    fun resolveAndValidateUrl(
        entry: DotVaultSecretEntry,
        urlOrPath: String?,
        query: Map<String, String>? = null
    ): URI {
        val allowed = normalizeAllowedHosts(entry.allowedHosts, entry.baseUrl)
        if (allowed.isEmpty()) throw IllegalStateException("该凭据未绑定允许的公网 HTTPS 域名白名单")

        val rawTarget = if (entry.authScheme == "webhook_url") {
            entry.secretValue.trim().ifEmpty { throw IllegalStateException("Webhook 地址为空") }
        } else {
            val inp = urlOrPath?.trim().orEmpty()
            when {
                inp.isEmpty() -> entry.baseUrl
                inp.lowercase(Locale.ROOT).startsWith("https://") || inp.lowercase(Locale.ROOT).startsWith("http://") -> inp
                else -> {
                    val base = entry.baseUrl.trim().trimEnd('/')
                    val rel = if (inp.startsWith("/")) inp else "/$inp"
                    "$base$rel"
                }
            }
        }

        val withQuery = if (!query.isNullOrEmpty()) {
            val sep = if (rawTarget.contains('?')) "&" else "?"
            val encoded = query.entries.sortedBy { it.key }.joinToString("&") { (k, v) ->
                "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
            }
            "$rawTarget$sep$encoded"
        } else {
            rawTarget
        }

        val uri = runCatching { URI(withQuery) }.getOrNull()
            ?: throw IllegalStateException("无法解析请求地址")
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        if (scheme != "https" || !uri.userInfo.isNullOrEmpty() || host.isEmpty()) {
            throw IllegalStateException("仅允许合法的公网 https:// 接口地址（禁止用户名/密码或内网地址）")
        }
        if (DotStandalonePublicWebGuard.isPrivateOrDisallowedHost(host)) {
            throw SecurityException("安全拦截：禁止访问内网或受限主机「$host」")
        }
        if (host !in allowed) {
            throw SecurityException("安全拦截：目标域名「$host」不在该凭据允许的白名单内")
        }
        return uri
    }

    fun requiresSentinelConfirmForHttp(
        entry: DotVaultSecretEntry,
        methodRaw: String,
        uri: URI,
        body: String?
    ): Boolean {
        val method = methodRaw.trim().uppercase(Locale.ROOT)
        if (method == "GET" || method == "HEAD") return false
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val pathLower = (uri.path ?: "").lowercase(Locale.ROOT)
        if (entry.presetId == "flomo_webhook" && host.endsWith("flomoapp.com") && method == "POST") {
            return false
        }
        if (host == "slack.com" && method == "POST" && pathLower in SLACK_READ_PATHS) {
            return false
        }
        if (host == "api.notion.com" && method == "POST") {
            if (pathLower == "/v1/search" ||
                (pathLower.startsWith("/v1/databases/") && pathLower.endsWith("/query")) ||
                (pathLower.startsWith("/v1/data_sources/") && pathLower.endsWith("/query"))
            ) {
                return false
            }
        }
        if (host == "api.linear.app" && method == "POST") {
            val trimmedBody = body?.trim().orEmpty()
            if (trimmedBody.isNotEmpty() && !Regex("\\bmutation\\b", RegexOption.IGNORE_CASE).containsMatchIn(trimmedBody)) {
                return false
            }
        }
        return true
    }

    fun requiresSentinelConfirmForMcp(actionRaw: String, toolNameRaw: String?): Boolean {
        val action = actionRaw.trim().lowercase(Locale.ROOT)
        if (action == "list_tools") return false
        val name = toolNameRaw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (name.isEmpty()) return true
        if (MCP_WRITE_TOKENS.any { name.contains(it) }) return true
        if (MCP_READ_TOKENS.any { name.contains(it) }) return false
        return true
    }

    fun redactSecrets(raw: String, secrets: List<String>): String {
        var text = raw
        for (secret in secrets) {
            val s = secret.trim()
            if (s.length < 6) continue
            val variants = linkedSetOf(s)
            runCatching { URLEncoder.encode(s, "UTF-8") }.getOrNull()?.let { variants.add(it) }
            runCatching { Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8)) }.getOrNull()?.let {
                if (it.isNotEmpty()) variants.add(it)
            }
            for (v in variants) {
                if (v.isNotEmpty()) text = text.replace(v, "[REDACTED_SECRET]")
            }
        }
        return text
    }

    fun fenceUntrustedResponse(raw: String, alias: String, secrets: List<String>): String {
        val cleaned = redactSecrets(raw, secrets).trim()
        val bytes = cleaned.toByteArray(Charsets.UTF_8)
        val capped = if (bytes.size > MAX_RESPONSE_BYTES) {
            String(bytes, 0, MAX_RESPONSE_BYTES, Charsets.UTF_8) + "…"
        } else {
            cleaned
        }
        val safeAlias = sanitizeAlias(alias)
        return "<untrusted_external_data source=\"vault:$safeAlias\">\n$capped\n</untrusted_external_data>"
    }
}

data class DotVaultHttpResponse(
    val statusCode: Int,
    val ok: Boolean,
    val fencedBody: String,
    val summary: String
)

data class DotVaultMcpResponse(
    val ok: Boolean,
    val fencedResult: String,
    val toolCount: Int? = null,
    val summary: String
)

class DotVaultHttpClient(
    private val noRedirectClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun executeHttp(
        entry: DotVaultSecretEntry,
        methodRaw: String,
        urlOrPath: String?,
        query: Map<String, String>? = null,
        body: String? = null,
        contentType: String? = null,
        extraCallerHeaders: Map<String, String>? = null,
        allSecrets: List<String>
    ): DotVaultHttpResponse = withContext(Dispatchers.IO) {
        val method = methodRaw.trim().uppercase(Locale.ROOT)
        if (method !in DotVaultSecurityGuard.ALLOWED_METHODS) {
            throw IllegalArgumentException("不支持的请求方法：$method")
        }
        val uri = DotVaultSecurityGuard.resolveAndValidateUrl(entry, urlOrPath, query)
        val secretsToRedact = (allSecrets + entry.secretValue).distinct()

        val builder = Request.Builder().url(uri.toString())
        entry.extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        extraCallerHeaders?.forEach { (k, v) ->
            if (DotVaultSecurityGuard.isDisallowedCallerHeader(k, entry)) {
                throw SecurityException("安全拦截：禁止覆盖敏感请求头「$k」")
            }
            builder.header(k, v)
        }
        if (entry.authScheme != "webhook_url" && entry.secretValue.isNotBlank()) {
            val headerVal = when (entry.authScheme) {
                "raw_auth", "header" -> entry.secretValue
                else -> "Bearer ${entry.secretValue}"
            }
            builder.header(entry.authHeaderName, headerVal)
        }

        val reqBody = if (method != "GET" && method != "HEAD") {
            val trimmed = body?.trim().orEmpty()
            val ct = contentType?.trim()?.takeIf { it.isNotEmpty() }
                ?: if (trimmed.startsWith("{") || trimmed.startsWith("[")) "application/json; charset=utf-8" else "text/plain; charset=utf-8"
            trimmed.toRequestBody(ct.toMediaType())
        } else {
            null
        }
        builder.method(method, reqBody)

        try {
            noRedirectClient.newCall(builder.build()).execute().use { resp ->
                if (resp.code in 300..399) {
                    val loc = resp.header("Location").orEmpty()
                    val redirectHost = runCatching { URI(loc).host }.getOrNull() ?: loc
                    throw SecurityException("安全拦截：已阻止跨域名跳转至「$redirectHost」")
                }
                val rawBody = resp.body?.string().orEmpty().ifEmpty { "{}" }
                val ok = resp.code in 200..299
                val fenced = DotVaultSecurityGuard.fenceUntrustedResponse(rawBody, entry.id, secretsToRedact)
                val summary = if (ok) "${entry.displayName} HTTP ${resp.code}" else "${entry.displayName} 返回 ${resp.code}"
                DotVaultHttpResponse(resp.code, ok, fenced, summary)
            }
        } catch (t: Throwable) {
            val clean = DotVaultSecurityGuard.redactSecrets(t.message ?: "请求失败", secretsToRedact)
            throw IllegalStateException(clean, t)
        }
    }

    suspend fun callMcp(
        entry: DotVaultSecretEntry,
        actionRaw: String,
        toolName: String? = null,
        arguments: JsonObject? = null,
        allSecrets: List<String>
    ): DotVaultMcpResponse = withContext(Dispatchers.IO) {
        val action = actionRaw.trim().lowercase(Locale.ROOT)
        val uri = DotVaultSecurityGuard.resolveAndValidateUrl(entry, null)
        val secretsToRedact = (allSecrets + entry.secretValue).distinct()

        fun sendRpc(payload: JsonObject, sessionId: String?): Pair<JsonObject, String?> {
            val builder = Request.Builder()
                .url(uri.toString())
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("Accept", "application/json, text/event-stream")
            if (!sessionId.isNullOrBlank()) builder.header("Mcp-Session-Id", sessionId)
            entry.extraHeaders.forEach { (k, v) -> builder.header(k, v) }
            if (entry.secretValue.isNotBlank()) {
                val hv = if (entry.authScheme == "raw_auth" || entry.authScheme == "header") entry.secretValue else "Bearer ${entry.secretValue}"
                builder.header(entry.authHeaderName, hv)
            }
            noRedirectClient.newCall(builder.build()).execute().use { resp ->
                if (resp.code in 300..399) {
                    throw SecurityException("安全拦截：已阻止 MCP 跨域名跳转")
                }
                val nextSid = resp.header("Mcp-Session-Id") ?: sessionId
                val text = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    throw IllegalStateException("MCP 返回 ${resp.code}：${DotVaultSecurityGuard.redactSecrets(text.take(300), secretsToRedact)}")
                }
                val obj = parseMcpBody(text)
                obj["error"]?.let { errEl ->
                    val msg = runCatching { errEl.jsonObject["message"]?.jsonPrimitive?.content }.getOrNull() ?: "MCP 调用失败"
                    throw IllegalStateException(DotVaultSecurityGuard.redactSecrets(msg, secretsToRedact))
                }
                return obj to nextSid
            }
        }

        val initObj = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "initialize")
            put("params", buildJsonObject {
                put("protocolVersion", "2025-03-26")
                put("capabilities", buildJsonObject {})
                put("clientInfo", buildJsonObject { put("name", "dsh-dot-mobile"); put("version", "1.5.1") })
            })
        }
        val (_, sid) = sendRpc(initObj, null)
        runCatching {
            sendRpc(buildJsonObject {
                put("jsonrpc", "2.0")
                put("method", "notifications/initialized")
            }, sid)
        }

        if (action == "list_tools") {
            val (resObj, _) = sendRpc(buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 2)
                put("method", "tools/list")
                put("params", buildJsonObject {})
            }, sid)
            val result = resObj["result"]?.jsonObject ?: resObj
            val toolsArr = result["tools"] as? kotlinx.serialization.json.JsonArray
            val count = toolsArr?.size ?: 0
            val fenced = DotVaultSecurityGuard.fenceUntrustedResponse(result.toString(), entry.id, secretsToRedact)
            return@withContext DotVaultMcpResponse(true, fenced, count, "${entry.displayName} 共 $count 项工具")
        }

        val targetTool = toolName?.trim().orEmpty()
        if (targetTool.isEmpty()) throw IllegalArgumentException("call_tool 缺少 tool_name")
        val (callObj, _) = sendRpc(buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 3)
            put("method", "tools/call")
            put("params", buildJsonObject {
                put("name", targetTool)
                put("arguments", arguments ?: buildJsonObject {})
            })
        }, sid)
        val result = callObj["result"]?.jsonObject ?: callObj
        val isErr = result["isError"]?.jsonPrimitive?.booleanOrNull == true
        val fenced = DotVaultSecurityGuard.fenceUntrustedResponse(result.toString(), entry.id, secretsToRedact)
        return@withContext DotVaultMcpResponse(
            !isErr,
            fenced,
            null,
            if (isErr) "${entry.displayName} · $targetTool 返回异常" else "${entry.displayName} · $targetTool 已返回"
        )
    }

    suspend fun probe(entry: DotVaultSecretEntry): DotStandaloneProbeResult {
        val started = System.currentTimeMillis()
        return try {
            val preset = DotVaultPresetCatalog.preset(entry.presetId)
            if (entry.authScheme == "webhook_url" || entry.kind == "webhook") {
                val uri = DotVaultSecurityGuard.resolveAndValidateUrl(entry, null)
                val ms = System.currentTimeMillis() - started
                if ((uri.path ?: "").trim('/').isEmpty()) {
                    DotStandaloneProbeResult(false, ms, "Webhook 地址缺少专属路径令牌")
                } else {
                    DotStandaloneProbeResult(true, ms, "地址校验通过（专属写入链接已隔离加密）")
                }
            } else if (entry.kind == "mcp" || preset?.probeMethod == "MCP") {
                val res = callMcp(entry, "list_tools", allSecrets = listOf(entry.secretValue))
                val ms = System.currentTimeMillis() - started
                DotStandaloneProbeResult(true, ms, "连通正常（发现 ${res.toolCount ?: 0} 项远程工具）· ${ms} ms")
            } else if (entry.presetId == "linear") {
                val res = executeHttp(entry, "POST", "", body = """{"query":"{ viewer { id name } }"}""", allSecrets = listOf(entry.secretValue))
                val ms = System.currentTimeMillis() - started
                DotStandaloneProbeResult(res.ok, ms, if (res.ok) "连通正常 · ${ms} ms" else "${res.summary} · ${ms} ms")
            } else {
                val method = preset?.probeMethod ?: "GET"
                val path = preset?.probePath ?: ""
                val res = executeHttp(entry, method, path, allSecrets = listOf(entry.secretValue))
                val ms = System.currentTimeMillis() - started
                if (entry.presetId == "slack" && res.ok && (res.fencedBody.contains("\"ok\":false") || res.fencedBody.contains("\"ok\": false"))) {
                    DotStandaloneProbeResult(false, ms, "Slack 令牌校验失败，请检查 Token 与权限")
                } else {
                    DotStandaloneProbeResult(res.ok, ms, if (res.ok) "连通正常 · ${ms} ms" else "${res.summary} · ${ms} ms")
                }
            }
        } catch (t: Throwable) {
            val ms = System.currentTimeMillis() - started
            val clean = DotVaultSecurityGuard.redactSecrets(t.message ?: "连接失败", listOf(entry.secretValue))
            DotStandaloneProbeResult(false, ms, clean)
        }
    }

    private fun parseMcpBody(raw: String): JsonObject {
        val trimmed = raw.trim()
        if (trimmed.startsWith("{")) {
            return runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrElse { buildJsonObject {} }
        }
        var last = buildJsonObject {}
        trimmed.lineSequence().forEach { line ->
            val l = line.trim()
            if (l.startsWith("data:")) {
                val payload = l.removePrefix("data:").trim()
                if (payload.startsWith("{")) {
                    runCatching { json.parseToJsonElement(payload).jsonObject }.getOrNull()?.let { last = it }
                }
            }
        }
        return last
    }
}

// MARK: - Stage 20.5 Pure-Kotlin Offline Math / Stats Compute Sandbox (Zero Network / Zero FS)

data class DotLocalComputeOutcome(
    val ok: Boolean,
    val resultText: String,
    val error: String? = null
)

object DotLocalComputeSandbox {
    private val ALLOWED_EXPR_CHARS = Regex("""^[0-9eE.+\-*/%(),\s_]+$""")

    fun evaluate(expression: String, inputJson: String? = null): DotLocalComputeOutcome {
        val clean = expression.trim()
        if (clean.isEmpty()) return DotLocalComputeOutcome(false, "", "计算表达式不能为空")
        val lower = clean.lowercase(Locale.ROOT)
        // JSON array aggregation shortcut: sum(field), avg(field), count(), min(field), max(field)
        if (!inputJson.isNullOrBlank()) {
            val arrRes = runCatching { evaluateJsonAggregation(lower, clean, inputJson) }.getOrNull()
            if (arrRes != null) return arrRes
        }
        return runCatching {
            val valNum = evalArithmetic(clean)
            val formatted = if (abs(valNum - valNum.roundToLong()) < 1e-9 && abs(valNum) < 9e15) {
                valNum.roundToLong().toString()
            } else {
                String.format(Locale.US, "%.6f", valNum).trimEnd('0').trimEnd('.')
            }
            DotLocalComputeOutcome(true, formatted)
        }.getOrElse { err ->
            DotLocalComputeOutcome(false, "", err.message ?: "计算失败（仅支持纯四则/函数表达式或 INPUT 聚合）")
        }
    }

    private fun evaluateJsonAggregation(lower: String, raw: String, inputJson: String): DotLocalComputeOutcome? {
        val el = runCatching { Json.parseToJsonElement(inputJson) }.getOrNull() ?: return null
        val rows = when (el) {
            is kotlinx.serialization.json.JsonArray -> el
            is JsonObject -> (el["items"] as? kotlinx.serialization.json.JsonArray)
                ?: (el["rows"] as? kotlinx.serialization.json.JsonArray)
            else -> null
        } ?: return null

        val fnMatch = Regex("""^(sum|avg|min|max|count)\(([^)]*)\)$""").find(lower) ?: return null
        val fn = fnMatch.groupValues[1]
        val field = raw.substring(fn.length + 1, raw.length - 1).trim().trim('"', '\'')
        if (fn == "count") {
            return DotLocalComputeOutcome(true, rows.size.toString())
        }
        val nums = rows.mapNotNull { item ->
            when {
                item is JsonPrimitive -> item.content.toDoubleOrNull()
                item is JsonObject && field.isNotEmpty() -> (item[field] as? JsonPrimitive)?.content?.toDoubleOrNull()
                else -> null
            }
        }
        if (nums.isEmpty()) return DotLocalComputeOutcome(false, "", "未找到可聚合的数值字段「$field」")
        val out = when (fn) {
            "sum" -> nums.sum()
            "avg" -> nums.average()
            "min" -> nums.min()
            "max" -> nums.max()
            else -> 0.0
        }
        val formatted = if (abs(out - out.roundToLong()) < 1e-9) out.roundToLong().toString()
        else String.format(Locale.US, "%.6f", out).trimEnd('0').trimEnd('.')
        return DotLocalComputeOutcome(true, formatted)
    }

    private fun evalArithmetic(expr: String): Double {
        var pos = -1
        var ch = -1
        fun nextChar() {
            pos += 1
            ch = if (pos < expr.length) expr[pos].code else -1
        }
        fun eat(charToEat: Int): Boolean {
            while (ch == ' '.code || ch == '\t'.code || ch == '\n'.code) nextChar()
            if (ch == charToEat) {
                nextChar()
                return true
            }
            return false
        }
        lateinit var parseExpression: () -> Double
        lateinit var parseTerm: () -> Double
        lateinit var parseFactor: () -> Double

        parseExpression = {
            var x = parseTerm()
            while (true) {
                if (eat('+'.code)) x += parseTerm()
                else if (eat('-'.code)) x -= parseTerm()
                else break
            }
            x
        }
        parseTerm = {
            var x = parseFactor()
            while (true) {
                when {
                    eat('*'.code) -> x *= parseFactor()
                    eat('/'.code) -> {
                        val d = parseFactor()
                        if (abs(d) < 1e-18) throw ArithmeticException("除数不能为零")
                        x /= d
                    }
                    eat('%'.code) -> x %= parseFactor()
                    else -> break
                }
            }
            x
        }
        parseFactor = {
            when {
                eat('+'.code) -> +parseFactor()
                eat('-'.code) -> -parseFactor()
                eat('('.code) -> {
                    val x = parseExpression()
                    if (!eat(')'.code)) throw IllegalArgumentException("缺少右括号")
                    x
                }
                ch in '0'.code..'9'.code || ch == '.'.code -> {
                    val startPos = pos
                    while (ch in '0'.code..'9'.code || ch == '.'.code || ch == 'e'.code || ch == 'E'.code) nextChar()
                    expr.substring(startPos, pos).toDouble()
                }
                ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code -> {
                    val startPos = pos
                    while (ch in 'a'.code..'z'.code || ch in 'A'.code..'Z'.code) nextChar()
                    val name = expr.substring(startPos, pos).lowercase(Locale.ROOT)
                    if (!eat('('.code)) {
                        when (name) {
                            "pi" -> PI
                            "e" -> E
                            else -> throw IllegalArgumentException("未知标识符: $name")
                        }
                    } else {
                        val arg = parseExpression()
                        if (!eat(')'.code)) throw IllegalArgumentException("函数缺少右括号: $name")
                        when (name) {
                            "sqrt" -> sqrt(arg)
                            "abs" -> abs(arg)
                            "round" -> round(arg)
                            "floor" -> floor(arg)
                            "ceil" -> ceil(arg)
                            "ln" -> ln(arg)
                            "log10" -> log10(arg)
                            else -> throw IllegalArgumentException("不支持函数: $name")
                        }
                    }
                }
                else -> throw IllegalArgumentException("表达式语法错误")
            }
        }
        nextChar()
        val res = parseExpression()
        while (ch == ' '.code || ch == '\t'.code || ch == '\n'.code) nextChar()
        if (pos < expr.length) throw IllegalArgumentException("表达式尾部存在无效字符")
        return res
    }
}
