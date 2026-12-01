package ai.finvo.dot.mobile.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

sealed class DotApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidEndpoint : DotApiException("电脑连接地址格式不正确")
    class PairingFailed(msg: String) : DotApiException(msg)
    class Unauthorized : DotApiException("电脑授权凭证已变更，请重新输入 6 位码配对")
    class ServerError(msg: String) : DotApiException(msg)
    class StreamInterruptedAfterAck : DotApiException("流式连接短暂中断，电脑仍在后台继续处理")
    class Unreachable : DotApiException("当前未能连上电脑，已为你切换离线暂存")
}

sealed class DotStreamChunk {
    data class Ack(val clientRequestId: String?) : DotStreamChunk()
    data class ToolStart(val step: DotAgentToolStep) : DotStreamChunk()
    data class ToolDone(val step: DotAgentToolStep) : DotStreamChunk()
    data class TextDelta(val delta: String) : DotStreamChunk()
    data class Widgets(val widgets: List<DotUIWidget>) : DotStreamChunk()
    data class Done(val response: DotActionResponse) : DotStreamChunk()
}

data class DotResolvedEndpoint(
    val baseUrl: String,
    val route: DotRouteKind,
    val healedConnection: DotSavedConnection
)

data class DotPairResult(
    val connection: DotSavedConnection,
    val snapshot: DotDashboardSnapshot,
    val route: DotRouteKind,
    val baseUrl: String
)

data class DotFlushResult(
    val snapshot: DotDashboardSnapshot?,
    val acknowledgedIds: Set<String>?
)

class DotApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build(),
    private val rendezvousBaseUrl: String = "https://ntfy.sh"
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private sealed interface DirectProbeEvent {
        data class Lan(val url: String?) : DirectProbeEvent
        data object LanGraceExpired : DirectProbeEvent
        data class Tailnet(val url: String?) : DirectProbeEvent
        data object TailnetGraceExpired : DirectProbeEvent
        data class Remote(val url: String?) : DirectProbeEvent
    }

    data class DotHealthDetails(
        val ok: Boolean,
        val deviceName: String?,
        val pendingApprovalCount: Int,
        val activeRunCount: Int,
        val unreadProactiveCount: Int
    )

    suspend fun probeHealthDetails(
        baseUrl: String,
        timeoutMs: Long = 1600L,
        expectedFingerprint: String? = null
    ): DotHealthDetails? = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: return@withContext null
        val timedClient = client.newBuilder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val req = Request.Builder()
            .url("$norm/api/health")
            .get()
            .header("Cache-Control", "no-store")
            .build()
        suspendCancellableCoroutine { cont ->
            val call = timedClient.newCall(req)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val details = response.use { resp ->
                        if (resp.code != 200) return@use null
                        val body = runCatching { resp.body?.string().orEmpty() }.getOrDefault("")
                        val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull() ?: return@use null
                        val ok = (obj["ok"] as? JsonPrimitive)?.content == "true"
                        if (!ok) return@use null
                        if (!expectedFingerprint.isNullOrEmpty()) {
                            val fp = (obj["fingerprint"] as? JsonPrimitive)?.content
                            if (!fp.isNullOrEmpty() && fp != expectedFingerprint) return@use null
                        }
                        DotHealthDetails(
                            ok = true,
                            deviceName = (obj["deviceName"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() },
                            pendingApprovalCount = (obj["pendingApprovalCount"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                            activeRunCount = (obj["activeRunCount"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0,
                            unreadProactiveCount = (obj["unreadProactiveCount"] as? JsonPrimitive)?.content?.toIntOrNull() ?: 0
                        )
                    }
                    if (cont.isActive) cont.resume(details)
                }
            })
        }
    }

    suspend fun probeHealth(
        baseUrl: String,
        timeoutMs: Long = 1600L,
        expectedFingerprint: String? = null
    ): Boolean = probeHealthDetails(baseUrl, timeoutMs, expectedFingerprint)?.ok == true

    suspend fun probeHostLiveStatus(
        connection: DotSavedConnection,
        candidateLanUrls: List<String> = emptyList(),
        preferRemoteFirst: Boolean = false
    ): DotHostLiveStatus {
        val hid = connection.stableHostId
        val resolved = resolveReachableEndpoint(connection, candidateLanUrls, preferRemoteFirst)
            ?: return DotHostLiveStatus(
                hostId = hid,
                deviceName = connection.deviceName,
                reachable = false,
                routeKind = DotRouteKind.OFFLINE_QUEUE,
                activeBaseUrl = null,
                lastCheckedAtEpochMs = System.currentTimeMillis()
            )
        val details = probeHealthDetails(resolved.baseUrl, timeoutMs = 1800L, expectedFingerprint = hid)
        return DotHostLiveStatus(
            hostId = hid,
            deviceName = details?.deviceName ?: resolved.healedConnection.deviceName,
            reachable = true,
            routeKind = resolved.route,
            activeBaseUrl = resolved.baseUrl,
            pendingApprovalCount = details?.pendingApprovalCount ?: 0,
            activeRunCount = details?.activeRunCount ?: 0,
            unreadProactiveCount = details?.unreadProactiveCount ?: 0,
            lastCheckedAtEpochMs = System.currentTimeMillis()
        )
    }

    suspend fun fetchSuperProductivityStatus(
        baseUrl: String,
        token: String,
        probe: Boolean = true
    ): DotSuperProductivityStatus = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val req = Request.Builder()
            .url("$norm/api/connectors/super-productivity?probe=${if (probe) "true" else "false"}")
            .get()
            .header("Authorization", "Bearer $token")
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401) throw DotApiException.Unauthorized()
            if (resp.code >= 400) throw DotApiException.ServerError("HTTP ${resp.code}")
            json.decodeFromString<DotSuperProductivityStatus>(raw)
        }
    }

    suspend fun configureSuperProductivity(
        baseUrl: String,
        token: String,
        spBaseUrl: String? = null,
        spToken: String? = null,
        enabled: Boolean? = true,
        clear: Boolean = false
    ): DotSuperProductivityStatus = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val payload = buildJsonObject {
            put("clear", clear)
            if (!spBaseUrl.isNullOrBlank()) put("baseUrl", spBaseUrl.trim())
            if (spToken != null) put("token", spToken.trim())
            if (enabled != null) put("enabled", enabled)
        }
        val req = Request.Builder()
            .url("$norm/api/connectors/super-productivity")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Authorization", "Bearer $token")
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401) throw DotApiException.Unauthorized()
            if (resp.code >= 400) {
                val obj = runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
                val msg = (obj?.get("error") as? JsonPrimitive)?.content ?: "HTTP ${resp.code}"
                throw DotApiException.ServerError(msg)
            }
            json.decodeFromString<DotSuperProductivityStatus>(raw)
        }
    }

    suspend fun resolveReachableEndpoint(
        connection: DotSavedConnection,
        candidateLanUrls: List<String> = emptyList(),
        preferRemoteFirst: Boolean = false
    ): DotResolvedEndpoint? {
        var updated = connection
        val expectedFp = DotRendezvousCrypto.computeTokenFingerprint(connection.token)

        val lanCandidates = if (preferRemoteFirst) {
            emptyList()
        } else {
            endpointCandidates(null, candidateLanUrls + (connection.lanUrls.orEmpty()) + listOfNotNull(connection.lanUrl))
        }
        val tailnetCandidates = endpointCandidates(connection.tailscaleUrl, connection.tailscaleUrls.orEmpty())
        val cachedRemote = DotPairingParser.normalizeBaseUrl(connection.remoteUrl)

        return coroutineScope {
            val channel = Channel<DirectProbeEvent>(Channel.UNLIMITED)
            val beaconAsync = kotlinx.coroutines.CompletableDeferred<DotEndpointBeaconPayload?>()
            val beaconFetchJob = launch {
                val res = runCatching { fetchLatestRendezvousBeacon(connection.token) }.getOrNull()
                beaconAsync.complete(res)
            }

            val eagerRemote = cachedRemote != null && (tailnetCandidates.isEmpty() || preferRemoteFirst)
            val lanJob: Job? = if (lanCandidates.isEmpty()) null else launch {
                val hit = firstReachableEndpoint(lanCandidates, timeoutMs = 1100L, expectedFingerprint = expectedFp)
                channel.trySend(DirectProbeEvent.Lan(hit))
            }
            val lanGraceJob: Job? = if (lanCandidates.isEmpty()) null else launch {
                delay(400L)
                channel.trySend(DirectProbeEvent.LanGraceExpired)
            }
            val tailnetJob: Job? = if (tailnetCandidates.isEmpty()) null else launch {
                val hit = firstReachableEndpoint(tailnetCandidates, timeoutMs = 1600L, expectedFingerprint = expectedFp)
                channel.trySend(DirectProbeEvent.Tailnet(hit))
            }
            val tailnetGraceJob: Job? = if (tailnetCandidates.isNotEmpty() && eagerRemote) launch {
                delay(250L)
                channel.trySend(DirectProbeEvent.TailnetGraceExpired)
            } else null
            val remoteJob: Job? = if (eagerRemote) cachedRemote?.let { remote ->
                launch {
                    val ok = probeHealth(
                        remote,
                        timeoutMs = if (preferRemoteFirst) 3500L else 3200L,
                        expectedFingerprint = expectedFp
                    )
                    channel.trySend(DirectProbeEvent.Remote(if (ok) remote else null))
                }
            } else null

            fun cancelDirectProbes(cancelBeacon: Boolean) {
                lanJob?.cancel()
                lanGraceJob?.cancel()
                tailnetJob?.cancel()
                tailnetGraceJob?.cancel()
                remoteJob?.cancel()
                if (cancelBeacon) {
                    beaconFetchJob.cancel()
                    beaconAsync.cancel()
                }
            }

            try {
                var pendingProbes = (if (lanJob != null) 1 else 0) +
                    (if (tailnetJob != null) 1 else 0) +
                    (if (remoteJob != null) 1 else 0)
                var lanGraceActive = lanJob != null
                var tailnetGraceActive = tailnetGraceJob != null
                var bufferedTailnet: String? = null
                var bufferedRemote: String? = null

                while (pendingProbes > 0) {
                    when (val ev = channel.receive()) {
                        is DirectProbeEvent.Lan -> {
                            pendingProbes -= 1
                            lanGraceActive = false
                            lanGraceJob?.cancel()
                            val lan = ev.url
                            if (lan != null) {
                                cancelDirectProbes(cancelBeacon = true)
                                val mergedLan = (listOf(lan) + lanCandidates).distinct()
                                updated = updated.copy(lanUrl = lan, lanUrls = mergedLan)
                                return@coroutineScope DotResolvedEndpoint(lan, DotRouteKind.LAN, updated)
                            }
                            bufferedTailnet?.let { tail ->
                                cancelDirectProbes(cancelBeacon = true)
                                updated = updated.copy(tailscaleUrl = tail)
                                return@coroutineScope DotResolvedEndpoint(tail, DotRouteKind.REMOTE, updated)
                            }
                            if (!tailnetGraceActive && bufferedRemote != null) {
                                val r = bufferedRemote!!
                                cancelDirectProbes(cancelBeacon = true)
                                return@coroutineScope DotResolvedEndpoint(r, DotRouteKind.REMOTE, updated)
                            }
                        }

                        DirectProbeEvent.LanGraceExpired -> {
                            lanGraceActive = false
                            bufferedTailnet?.let { tail ->
                                cancelDirectProbes(cancelBeacon = true)
                                updated = updated.copy(tailscaleUrl = tail)
                                return@coroutineScope DotResolvedEndpoint(tail, DotRouteKind.REMOTE, updated)
                            }
                            if (!tailnetGraceActive && bufferedRemote != null) {
                                val r = bufferedRemote!!
                                cancelDirectProbes(cancelBeacon = true)
                                return@coroutineScope DotResolvedEndpoint(r, DotRouteKind.REMOTE, updated)
                            }
                        }

                        is DirectProbeEvent.Tailnet -> {
                            pendingProbes -= 1
                            tailnetGraceActive = false
                            tailnetGraceJob?.cancel()
                            val tail = ev.url
                            if (tail != null) {
                                bufferedTailnet = tail
                                if (!lanGraceActive) {
                                    cancelDirectProbes(cancelBeacon = true)
                                    updated = updated.copy(tailscaleUrl = tail)
                                    return@coroutineScope DotResolvedEndpoint(tail, DotRouteKind.REMOTE, updated)
                                }
                            } else if (!lanGraceActive && bufferedRemote != null) {
                                val r = bufferedRemote!!
                                cancelDirectProbes(cancelBeacon = true)
                                return@coroutineScope DotResolvedEndpoint(r, DotRouteKind.REMOTE, updated)
                            }
                        }

                        DirectProbeEvent.TailnetGraceExpired -> {
                            tailnetGraceActive = false
                            if (!lanGraceActive && bufferedRemote != null) {
                                val r = bufferedRemote!!
                                cancelDirectProbes(cancelBeacon = true)
                                return@coroutineScope DotResolvedEndpoint(r, DotRouteKind.REMOTE, updated)
                            }
                        }

                        is DirectProbeEvent.Remote -> {
                            pendingProbes -= 1
                            val remote = ev.url
                            if (remote != null) {
                                bufferedRemote = remote
                                if (!lanGraceActive && !tailnetGraceActive) {
                                    cancelDirectProbes(cancelBeacon = true)
                                    return@coroutineScope DotResolvedEndpoint(remote, DotRouteKind.REMOTE, updated)
                                }
                            }
                        }
                    }
                }
            } finally {
                cancelDirectProbes(cancelBeacon = false)
                channel.close()
            }

            if (!eagerRemote && cachedRemote != null && probeHealth(cachedRemote, timeoutMs = 3200L, expectedFingerprint = expectedFp)) {
                beaconFetchJob.cancel()
                return@coroutineScope DotResolvedEndpoint(cachedRemote, DotRouteKind.REMOTE, updated)
            }

            val beacon = runCatching { beaconAsync.await() }.getOrNull()
            if (beacon != null) {
                if (!preferRemoteFirst) {
                    val newLan = DotPairingParser.normalizeBaseUrl(beacon.lanUrl)
                    if (newLan != null) {
                        val mergedLan = (listOf(newLan) + lanCandidates).distinct()
                        updated = updated.copy(lanUrl = newLan, lanUrls = mergedLan)
                        if (newLan !in lanCandidates && probeHealth(newLan, timeoutMs = 1100L, expectedFingerprint = expectedFp)) {
                            return@coroutineScope DotResolvedEndpoint(newLan, DotRouteKind.LAN, updated)
                        }
                    }
                }
                val newTailnet = endpointCandidates(beacon.tailscaleUrl, beacon.tailscaleUrls.orEmpty())
                if (newTailnet.isNotEmpty()) {
                    updated = updated.copy(tailscaleUrl = newTailnet.first(), tailscaleUrls = newTailnet)
                    val unseen = newTailnet.filter { it !in tailnetCandidates }
                    firstReachableEndpoint(unseen, timeoutMs = 1600L, expectedFingerprint = expectedFp)?.let { t ->
                        updated = updated.copy(tailscaleUrl = t)
                        return@coroutineScope DotResolvedEndpoint(t, DotRouteKind.REMOTE, updated)
                    }
                }
                val newRemote = DotPairingParser.normalizeBaseUrl(beacon.remoteUrl)
                if (newRemote != null) {
                    updated = updated.copy(remoteUrl = newRemote)
                    if (newRemote != cachedRemote && probeHealth(newRemote, timeoutMs = 3800L, expectedFingerprint = expectedFp)) {
                        return@coroutineScope DotResolvedEndpoint(newRemote, DotRouteKind.REMOTE, updated)
                    }
                }
            }
            null
        }
    }

    suspend fun probeLanUpgrade(
        connection: DotSavedConnection,
        candidateLanUrls: List<String> = emptyList()
    ): DotResolvedEndpoint? {
        val expectedFp = DotRendezvousCrypto.computeTokenFingerprint(connection.token)
        val lanCandidates = endpointCandidates(null, candidateLanUrls + (connection.lanUrls.orEmpty()) + listOfNotNull(connection.lanUrl))
        val lan = firstReachableEndpoint(lanCandidates, timeoutMs = 1000L, expectedFingerprint = expectedFp) ?: return null
        val mergedLan = (listOf(lan) + lanCandidates).distinct()
        return DotResolvedEndpoint(lan, DotRouteKind.LAN, connection.copy(lanUrl = lan, lanUrls = mergedLan))
    }

    private suspend fun firstReachableEndpoint(
        candidates: List<String>,
        timeoutMs: Long,
        expectedFingerprint: String
    ): String? = coroutineScope {
        if (candidates.isEmpty()) return@coroutineScope null
        for (candidate in candidates) {
            if (probeHealth(candidate, timeoutMs = timeoutMs, expectedFingerprint = expectedFingerprint)) {
                return@coroutineScope candidate
            }
        }
        null
    }

    suspend fun requestPinOnMac(baseUrl: String, rotate: Boolean = false): String = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val payload = buildJsonObject {
            put("rotate", rotate)
            put("platform", "android")
        }
        val req = Request.Builder()
            .url("$norm/api/pair/request-pin")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val obj = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
            val msg = (obj?.get("message") as? JsonPrimitive)?.content
            val err = (obj?.get("error") as? JsonPrimitive)?.content
            if (resp.code >= 400) {
                throw DotApiException.ServerError(err ?: "暂未能向电脑发送配对提醒 (${resp.code})")
            }
            msg ?: "已在电脑屏幕上弹出 6 位配对码，也可以在电脑端 Dot 点「连手机」查看"
        }
    }

    suspend fun pair(
        pin: String,
        candidateUrls: List<String> = emptyList(),
        deviceName: String = "Android"
    ): DotPairResult {
        val cleanPin = pin.filter { it.isDigit() }
        if (cleanPin.length != 6) {
            throw DotApiException.PairingFailed("请输入完整的 6 位数字配对码")
        }
        var ordered = endpointCandidates(null, candidateUrls)
        val pinBeacon = runCatching { fetchPinBootstrapBeacon(cleanPin) }.getOrNull()
        if (pinBeacon != null) {
            val tailnet = endpointCandidates(pinBeacon.tailscaleUrl, pinBeacon.tailscaleUrls.orEmpty())
            val beaconCandidates = listOfNotNull(pinBeacon.lanUrl) + tailnet + listOfNotNull(pinBeacon.remoteUrl)
            ordered = endpointCandidates(null, ordered + beaconCandidates)
        }
        if (ordered.isEmpty()) {
            throw DotApiException.PairingFailed("未找到待配对的电脑（局域网 mDNS 与公网发现均未命中）。请点下方「改用扫码秒绑」，或展开「指定局域网或远程电脑地址」手动填入电脑端显示的 http://局域网IP:58471")
        }
        var lastError: Throwable = DotApiException.PairingFailed("未找到待配对的电脑。请在电脑端 Dot 点「连手机」，核对 6 位配对码")
        for (base in ordered) {
            try {
                val (conn, snap) = exchangePin(base, cleanPin, deviceName)
                val tailnet = endpointCandidates(conn.tailscaleUrl, conn.tailscaleUrls.orEmpty())
                val route = if (base in tailnet || base.lowercase().startsWith("https://")) {
                    DotRouteKind.REMOTE
                } else {
                    DotRouteKind.LAN
                }
                return DotPairResult(conn, snap, route, base)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw lastError
    }

    suspend fun exchangePin(
        baseUrl: String,
        pin: String,
        deviceName: String = "Android"
    ): Pair<DotSavedConnection, DotDashboardSnapshot> = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val payload = buildJsonObject {
            put("pin", pin)
            put("deviceName", deviceName)
        }
        val req = Request.Builder()
            .url("$norm/api/pair")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()
        val timed = client.newBuilder().readTimeout(8, TimeUnit.SECONDS).build()
        timed.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val decoded = runCatching { json.decodeFromString<DotPairResponse>(raw) }.getOrNull()
                ?: throw DotApiException.PairingFailed("电脑返回配对格式异常 (${resp.code})")
            if (resp.code >= 400 || !decoded.ok) {
                throw DotApiException.PairingFailed(decoded.error ?: "配对校验未通过")
            }
            val token = decoded.token ?: throw DotApiException.PairingFailed("电脑返回配对信息不完整")
            val snap = decoded.snapshot ?: throw DotApiException.PairingFailed("电脑返回配对信息不完整")
            val tailnet = endpointCandidates(decoded.tailscaleUrl, decoded.tailscaleUrls.orEmpty())
            val pairedViaTailnet = norm in tailnet
            val mergedLan = endpointCandidates(
                preferred = if (!pairedViaTailnet && norm.startsWith("http://")) norm else decoded.lanUrl,
                urls = listOfNotNull(decoded.lanUrl) + (decoded.lanUrls.orEmpty()) + if (norm.startsWith("http://")) listOf(norm) else emptyList()
            )
            val saved = DotSavedConnection(
                deviceName = decoded.deviceName ?: snap.deviceName,
                token = token,
                lanUrl = mergedLan.firstOrNull(),
                lanUrls = mergedLan,
                remoteUrl = DotPairingParser.normalizeBaseUrl(decoded.remoteUrl)
                    ?: if (!pairedViaTailnet && norm.startsWith("https://")) norm else null,
                rendezvousTopic = decoded.rendezvousTopic,
                port = decoded.port ?: 58471,
                tailscaleUrl = tailnet.firstOrNull(),
                tailscaleUrls = tailnet.ifEmpty { null }
            )
            saved to snap
        }
    }

    suspend fun fetchBootstrap(baseUrl: String, token: String): DotBootstrapResponse {
        val data = authedRequest(baseUrl, "/api/bootstrap", "GET", token, null)
        return json.decodeFromString(data)
    }

    suspend fun fetchSessionDetail(baseUrl: String, token: String, sessionId: String): DotSessionResponse {
        val encoded = encodeSegment(sessionId)
        val data = authedRequest(baseUrl, "/api/sessions/$encoded", "GET", token, null)
        return json.decodeFromString(data)
    }

    suspend fun fetchAllSessions(baseUrl: String, token: String): DotAllSessionsResponse {
        val data = authedRequest(baseUrl, "/api/sessions", "GET", token, null, timeoutMs = 15_000L)
        return json.decodeFromString(data)
    }

    suspend fun createDirectSession(
        baseUrl: String,
        token: String,
        workspaceTitle: String?,
        prompt: String,
        title: String? = null
    ): DotCreateSessionResponse {
        val body = buildJsonObject {
            put("prompt", prompt)
            if (!workspaceTitle.isNullOrBlank()) put("workspaceTitle", workspaceTitle)
            if (!title.isNullOrBlank()) put("title", title)
        }
        val data = authedRequest(baseUrl, "/api/sessions", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun controlSession(
        baseUrl: String,
        token: String,
        sessionId: String,
        action: String,
        callId: String? = null,
        approvalId: String? = null,
        operationId: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            put("action", action)
            put("operationId", operationId ?: UUID.randomUUID().toString())
            if (callId != null) put("callId", callId)
            if (approvalId != null) put("approvalId", approvalId)
        }
        val encoded = encodeSegment(sessionId)
        val data = authedRequest(baseUrl, "/api/sessions/$encoded/control", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun answerSessionQuestion(
        baseUrl: String,
        token: String,
        sessionId: String,
        callId: String,
        answers: List<DotDesktopQuestionAnswer>,
        operationId: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            put("callId", callId)
            put("operationId", operationId ?: UUID.randomUUID().toString())
            put("answers", buildJsonArray {
                for (item in answers) {
                    add(buildJsonObject {
                        put("id", item.id)
                        put("selected", buildJsonArray { item.selected.forEach { add(JsonPrimitive(it)) } })
                        if (!item.custom.isNullOrBlank()) put("custom", item.custom)
                    })
                }
            })
        }
        val encoded = encodeSegment(sessionId)
        val data = authedRequest(baseUrl, "/api/sessions/$encoded/questions/answer", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun fetchConnectors(baseUrl: String, token: String): DotConnectorsResponse {
        val data = authedRequest(baseUrl, "/api/connectors", "GET", token, null)
        return json.decodeFromString(data)
    }

    suspend fun toggleConnector(
        baseUrl: String,
        token: String,
        id: String,
        enabled: Boolean? = null,
        contextMode: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            put("id", id)
            if (enabled != null) put("enabled", enabled)
            if (contextMode != null) put("contextMode", contextMode)
        }
        val data = authedRequest(baseUrl, "/api/connectors/toggle", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun actReminder(
        baseUrl: String,
        token: String,
        action: String,
        id: String? = null,
        text: String? = null,
        timeLabel: String? = null,
        sourceLabel: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            put("action", action)
            if (id != null) put("id", id)
            if (text != null) put("text", text)
            if (timeLabel != null) put("timeLabel", timeLabel)
            if (sourceLabel != null) put("sourceLabel", sourceLabel)
        }
        val data = authedRequest(baseUrl, "/api/reminders", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun actOnTodayCard(
        baseUrl: String,
        token: String,
        cardId: String,
        action: String,
        draftSlip: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            put("cardId", cardId)
            put("action", action)
            if (draftSlip != null) put("draftSlip", draftSlip)
        }
        val data = authedRequest(baseUrl, "/api/today/act", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun undo(baseUrl: String, token: String, undoToken: String): DotActionResponse {
        val body = buildJsonObject { put("undoToken", undoToken) }
        val data = authedRequest(baseUrl, "/api/undo", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun actOnDossier(
        baseUrl: String,
        token: String,
        dossierId: String,
        action: String,
        instruction: String? = null,
        draftText: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            put("action", action)
            if (instruction != null) put("instruction", instruction)
            if (draftText != null) put("draftText", draftText)
        }
        val encoded = encodeSegment(dossierId)
        val data = authedRequest(baseUrl, "/api/dossiers/$encoded/act", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun sendCommand(
        baseUrl: String,
        token: String,
        text: String,
        source: String = "capsule",
        clientRequestId: String? = null,
        operationId: String? = null,
        confirmTierC: String? = null,
        scheduleItemId: String? = null,
        attachments: List<DotOutgoingAttachment>? = null,
        replyToMessageId: String? = null
    ): DotActionResponse {
        val opId = resolveOperationId(operationId, clientRequestId)
        val body = buildJsonObject {
            put("text", text)
            put("source", source)
            put("clientRequestId", clientRequestId ?: opId)
            put("operationId", opId)
            if (confirmTierC != null) put("confirmTierC", confirmTierC)
            if (scheduleItemId != null) put("scheduleItemId", scheduleItemId)
            if (!replyToMessageId.isNullOrBlank()) put("replyToMessageId", replyToMessageId)
            if (!attachments.isNullOrEmpty()) {
                put("attachments", buildAttachmentsArray(attachments))
            }
        }
        val timeout = if (!attachments.isNullOrEmpty()) 30_000L else 15_000L
        val data = authedRequest(baseUrl, "/api/command", "POST", token, body, timeoutMs = timeout)
        return json.decodeFromString(data)
    }

    suspend fun streamCommand(
        baseUrl: String,
        token: String,
        text: String,
        source: String = "chat_drawer",
        clientRequestId: String? = null,
        operationId: String? = null,
        scheduleItemId: String? = null,
        sessionId: String? = null,
        attachments: List<DotOutgoingAttachment>? = null,
        replyToMessageId: String? = null,
        onChunk: suspend (DotStreamChunk) -> Unit
    ): DotActionResponse = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val opId = resolveOperationId(operationId, clientRequestId)
        val scopedId = sessionId?.trim()?.takeIf { it.isNotEmpty() }
        val body = buildJsonObject {
            put("text", text)
            put("source", source)
            put("clientRequestId", clientRequestId ?: opId)
            put("operationId", opId)
            if (scheduleItemId != null) put("scheduleItemId", scheduleItemId)
            if (!replyToMessageId.isNullOrBlank()) put("replyToMessageId", replyToMessageId)
            if (scopedId != null) put("sessionId", scopedId)
            if (!attachments.isNullOrEmpty()) {
                put("attachments", buildAttachmentsArray(attachments))
            }
        }
        val req = Request.Builder()
            .url("$norm/api/chat/stream")
            .header("Authorization", "Bearer $token")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()

        client.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw DotApiException.Unauthorized()
            if (resp.code == 404 && scopedId == null) {
                val fallback = sendCommand(
                    baseUrl = baseUrl,
                    token = token,
                    text = text,
                    source = source,
                    clientRequestId = clientRequestId,
                    operationId = opId,
                    scheduleItemId = scheduleItemId,
                    attachments = attachments,
                    replyToMessageId = replyToMessageId
                )
                onChunk(DotStreamChunk.Done(fallback))
                return@withContext fallback
            }
            if (resp.code >= 400) {
                throw DotApiException.ServerError("流式对话请求失败 (${resp.code})")
            }
            val sourceBody = resp.body?.source() ?: throw DotApiException.ServerError("流式响应为空")
            var finalResp: DotActionResponse? = null
            var didReceiveServerAck = false
            val liveWidgets = mutableListOf<DotUIWidget>()

            @Serializable
            data class NdjsonHeader(
                val type: String = "",
                val clientRequestId: String? = null,
                val step: DotAgentToolStep? = null,
                val delta: String? = null,
                val widget: DotUIWidget? = null,
                val widgets: List<DotUIWidget>? = null,
                val error: String? = null
            )

            try {
                while (!sourceBody.exhausted()) {
                    val rawLine = sourceBody.readUtf8Line() ?: break
                    val trimmed = rawLine.trim()
                    val jsonLine = if (trimmed.startsWith("data:")) trimmed.removePrefix("data:").trim() else trimmed
                    if (jsonLine.isEmpty() || !jsonLine.startsWith("{")) continue
                    val header = runCatching { json.decodeFromString<NdjsonHeader>(jsonLine) }.getOrNull() ?: continue
                    when (header.type) {
                        "ping" -> Unit
                        "ack" -> {
                            didReceiveServerAck = true
                            onChunk(DotStreamChunk.Ack(header.clientRequestId))
                        }
                        "tool_start" -> header.step?.let { onChunk(DotStreamChunk.ToolStart(it)) }
                        "tool_done" -> header.step?.let { onChunk(DotStreamChunk.ToolDone(it)) }
                        "text_delta" -> header.delta?.let { onChunk(DotStreamChunk.TextDelta(it)) }
                        "widget" -> header.widget?.let { w ->
                            val idx = liveWidgets.indexOfFirst { it.id == w.id }
                            if (idx >= 0) liveWidgets[idx] = w else liveWidgets.add(w)
                            onChunk(DotStreamChunk.Widgets(liveWidgets.toList()))
                        }
                        "widgets" -> header.widgets?.let { list ->
                            liveWidgets.clear()
                            liveWidgets.addAll(list)
                            onChunk(DotStreamChunk.Widgets(liveWidgets.toList()))
                        }
                        "done" -> {
                            val doneResp = runCatching { json.decodeFromString<DotActionResponse>(jsonLine) }.getOrNull()
                            if (doneResp != null) {
                                finalResp = doneResp
                                onChunk(DotStreamChunk.Done(doneResp))
                            }
                        }
                        "error" -> throw DotApiException.ServerError(header.error ?: "流式执行异常")
                    }
                }
            } catch (e: IOException) {
                if (didReceiveServerAck && finalResp == null) {
                    throw DotApiException.StreamInterruptedAfterAck()
                }
                throw e
            }
            if (finalResp != null) return@withContext finalResp
            if (didReceiveServerAck) throw DotApiException.StreamInterruptedAfterAck()
            throw DotApiException.ServerError("流式响应未完整收尾")
        }
    }

    suspend fun actOnWidget(baseUrl: String, token: String, payload: JsonObject): DotActionResponse {
        val data = authedRequest(baseUrl, "/api/widgets/act", "POST", token, payload)
        return json.decodeFromString(data)
    }

    suspend fun confirmPendingAction(
        baseUrl: String,
        token: String,
        actionId: String,
        decision: String,
        clientExecuted: Boolean = false,
        receiptText: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            put("decision", decision)
            put("clientExecuted", clientExecuted)
            if (receiptText != null) put("receiptText", receiptText)
        }
        val encoded = encodeSegment(actionId)
        val data = authedRequest(baseUrl, "/api/actions/$encoded/confirm", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun manageRoutine(baseUrl: String, token: String, payload: JsonObject): DotActionResponse {
        val data = authedRequest(baseUrl, "/api/routines", "POST", token, payload)
        return json.decodeFromString(data)
    }

    suspend fun upsertMemoryItem(
        baseUrl: String,
        token: String,
        id: String? = null,
        text: String? = null,
        active: Boolean? = null,
        remove: Boolean = false,
        category: String? = null,
        provenance: String? = null,
        effect: String? = null,
        sourceKind: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            put("remove", remove)
            if (id != null) put("id", id)
            if (text != null) put("text", text)
            if (active != null) put("active", active)
            if (category != null) put("category", category)
            if (provenance != null) put("provenance", provenance)
            if (effect != null) put("effect", effect)
            if (sourceKind != null) put("sourceKind", sourceKind)
        }
        val data = authedRequest(baseUrl, "/api/memory/items", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun syncDeviceContext(
        baseUrl: String,
        token: String,
        events: List<JsonObject> = emptyList(),
        calendarAuthorized: Boolean? = null,
        clear: Boolean = false
    ): DotActionResponse {
        val body = buildJsonObject {
            put("platform", "android")
            put("clear", clear)
            put("events", JsonArray(events))
            if (calendarAuthorized != null) {
                put("permissions", buildJsonObject {
                    put("calendar", calendarAuthorized)
                })
            }
        }
        val data = authedRequest(baseUrl, "/api/device/sync", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun updateRhythm(baseUrl: String, token: String, patch: JsonObject): DotActionResponse {
        val data = authedRequest(baseUrl, "/api/rhythm", "POST", token, patch)
        return json.decodeFromString(data)
    }

    suspend fun updateProactiveSettings(
        baseUrl: String,
        token: String,
        settings: DotProactiveSettings
    ): DotActionResponse {
        val body = buildJsonObject {
            put("cadence", settings.cadence)
            put("autoPrebake", settings.autoPrebake)
            put("dailyPrebakeCap", settings.dailyPrebakeCap)
            put("dailyPushCap", settings.dailyPushCap)
            put("preventIdleSleep", settings.preventIdleSleep)
            put("pushWhenActive", settings.pushWhenActive)
            put("strictRelayPushPrivacy", settings.strictRelayPushPrivacy)
            settings.quietHours?.let { qh ->
                put("quietHours", buildJsonObject {
                    put("start", qh.start)
                    put("end", qh.end)
                })
            }
        }
        val data = authedRequest(baseUrl, "/api/proactive/settings", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun actOnLiveInsight(baseUrl: String, token: String, action: String, id: String): DotActionResponse {
        val body = buildJsonObject {
            put("action", action)
            put("id", id)
        }
        val data = authedRequest(baseUrl, "/api/proactive/insight", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun markMessagesRead(
        baseUrl: String,
        token: String,
        upToMessageId: String? = null,
        messageId: String? = null,
        operationId: String = UUID.randomUUID().toString()
    ): DotActionResponse {
        val body = buildJsonObject {
            put("operationId", operationId)
            if (!upToMessageId.isNullOrBlank()) put("upToMessageId", upToMessageId)
            if (!messageId.isNullOrBlank()) put("messageId", messageId)
        }
        val data = authedRequest(baseUrl, "/api/messages/read", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun acceptOnboardingProposal(
        baseUrl: String,
        token: String,
        proposalId: String,
        proposal: DotOnboardingProposal? = null
    ): DotAcceptProposalResponse {
        val body = buildJsonObject {
            put("proposalId", proposalId)
            if (proposal != null) {
                put("proposal", json.encodeToJsonElement(DotOnboardingProposal.serializer(), proposal))
            }
        }
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/onboarding/accept-proposal",
            method = "POST",
            token = token,
            body = body,
            timeoutMs = 15_000L
        )
        return json.decodeFromString(DotAcceptProposalResponse.serializer(), raw)
    }

    suspend fun fetchOutputArchive(
        baseUrl: String,
        token: String,
        kind: String? = null,
        workspace: String? = null,
        query: String = "",
        limit: Int = 40
    ): DotOutputArchiveResponse {
        val params = mutableListOf("limit=$limit")
        if (!kind.isNullOrBlank()) params.add("kind=${encodeSegment(kind)}")
        if (!workspace.isNullOrBlank()) params.add("workspace=${encodeSegment(workspace)}")
        val cleanQ = query.trim()
        if (cleanQ.isNotEmpty()) params.add("q=${encodeSegment(cleanQ)}")
        val suffix = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/outputs/archive$suffix",
            method = "GET",
            token = token,
            body = null,
            timeoutMs = 12_000L
        )
        return json.decodeFromString(DotOutputArchiveResponse.serializer(), raw)
    }

    suspend fun fetchOutputDetail(
        baseUrl: String,
        token: String,
        outputId: String
    ): DotOutputDetailResponse {
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/outputs/${encodeSegment(outputId)}",
            method = "GET",
            token = token,
            body = null,
            timeoutMs = 12_000L
        )
        return json.decodeFromString(DotOutputDetailResponse.serializer(), raw)
    }

    suspend fun fetchMicroCards(
        baseUrl: String,
        token: String
    ): DotMicroCardListResponse {
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/micro-cards",
            method = "GET",
            token = token,
            body = null,
            timeoutMs = 10_000L
        )
        return json.decodeFromString(DotMicroCardListResponse.serializer(), raw)
    }

    suspend fun refreshMicroCard(
        baseUrl: String,
        token: String,
        id: String,
        live: Boolean = true
    ): DotMicroCardMutationResponse {
        val body = buildJsonObject { put("live", live) }
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/micro-cards/${encodeSegment(id)}/refresh",
            method = "POST",
            token = token,
            body = body,
            timeoutMs = 20_000L
        )
        return json.decodeFromString(DotMicroCardMutationResponse.serializer(), raw)
    }

    suspend fun setMicroCardPinned(
        baseUrl: String,
        token: String,
        id: String,
        pinned: Boolean
    ): DotMicroCardMutationResponse {
        val body = buildJsonObject { put("pinned", pinned) }
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/micro-cards/${encodeSegment(id)}/pin",
            method = "POST",
            token = token,
            body = body,
            timeoutMs = 12_000L
        )
        return json.decodeFromString(DotMicroCardMutationResponse.serializer(), raw)
    }

    suspend fun approveMicroCard(
        baseUrl: String,
        token: String,
        id: String,
        pinnedToToday: Boolean = true
    ): DotMicroCardMutationResponse {
        val body = buildJsonObject { put("pinnedToToday", pinnedToToday) }
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/micro-cards/${encodeSegment(id)}/approve",
            method = "POST",
            token = token,
            body = body,
            timeoutMs = 15_000L
        )
        return json.decodeFromString(DotMicroCardMutationResponse.serializer(), raw)
    }

    suspend fun deleteMicroCard(
        baseUrl: String,
        token: String,
        id: String
    ): DotMicroCardMutationResponse {
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/micro-cards/${encodeSegment(id)}",
            method = "DELETE",
            token = token,
            body = null,
            timeoutMs = 12_000L
        )
        return json.decodeFromString(DotMicroCardMutationResponse.serializer(), raw)
    }

    suspend fun stageMicroCardWeChatShare(
        baseUrl: String,
        token: String,
        id: String
    ): DotMicroCardMutationResponse {
        val body = buildJsonObject { }
        val raw = authedRequest(
            baseUrl = baseUrl,
            path = "/api/micro-cards/${encodeSegment(id)}/share-wechat",
            method = "POST",
            token = token,
            body = body,
            timeoutMs = 12_000L
        )
        return json.decodeFromString(DotMicroCardMutationResponse.serializer(), raw)
    }

    suspend fun sendPresence(
        baseUrl: String,
        token: String,
        clientId: String,
        platform: String = "android",
        surface: String = "chat",
        sessionId: String? = null,
        active: Boolean = true
    ) {
        val body = buildJsonObject {
            put("clientId", clientId)
            put("platform", platform)
            put("surface", surface)
            put("active", active)
            if (!sessionId.isNullOrBlank()) put("sessionId", sessionId)
        }
        runCatching {
            authedRequest(baseUrl, "/api/presence", "POST", token, body)
        }
    }

    suspend fun dismissBackgroundFailure(
        baseUrl: String,
        token: String,
        stage: String? = null
    ): DotActionResponse {
        val body = buildJsonObject {
            if (!stage.isNullOrBlank()) put("stage", stage)
        }
        val data = authedRequest(baseUrl, "/api/health/background/dismiss", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun registerPushDevice(
        baseUrl: String,
        token: String,
        deviceToken: String,
        deviceName: String = "Android"
    ): DotActionResponse {
        val body = buildJsonObject {
            put("operationId", UUID.randomUUID().toString())
            put("platform", "android")
            put("token", deviceToken)
            put("environment", "production")
            put("deviceName", deviceName)
        }
        val data = authedRequest(baseUrl, "/api/push/register", "POST", token, body)
        return json.decodeFromString(data)
    }

    suspend fun flushOfflineQueueWithReceipts(
        baseUrl: String,
        token: String,
        items: List<DotOfflineOutboxItem>
    ): DotFlushResult {
        if (items.isEmpty()) return DotFlushResult(null, emptySet())
        val batch = items.take(50)
        val hasAttachments = batch.any { !it.attachments.isNullOrEmpty() }
        val payload = buildJsonObject {
            put("items", buildJsonArray {
                for (item in batch) {
                    add(buildJsonObject {
                        put("id", item.id)
                        put("operationId", item.id)
                        put("text", item.text)
                        put("source", item.source)
                        item.confirmTierC?.let { put("confirmTierC", it) }
                        item.scheduleItemId?.let { put("scheduleItemId", it) }
                        item.replyToMessageId?.takeIf { it.isNotBlank() }?.let { put("replyToMessageId", it) }
                        item.attachments?.takeIf { it.isNotEmpty() }?.let { put("attachments", buildAttachmentsArray(it)) }
                    })
                }
            })
        }
        val data = authedRequest(
            baseUrl = baseUrl,
            path = "/api/offline/flush",
            method = "POST",
            token = token,
            body = payload,
            timeoutMs = if (hasAttachments) 30_000L else 12_000L
        )

        @Serializable
        data class Receipt(val id: String = "", val error: String? = null)
        @Serializable
        data class FlushResp(
            val ok: Boolean = false,
            val snapshot: DotDashboardSnapshot? = null,
            val results: List<Receipt>? = null,
            val error: String? = null
        )

        val decoded = json.decodeFromString<FlushResp>(data)
        if (!decoded.ok) {
            throw DotApiException.ServerError(decoded.error ?: "离线事项暂时无法同步")
        }
        val sentIds = batch.map { it.id }.toSet()
        val ackIds = decoded.results?.filter { it.error == null && it.id in sentIds }?.map { it.id }?.toSet()
        return DotFlushResult(decoded.snapshot, ackIds)
    }

    suspend fun mergeSoloData(
        baseUrl: String,
        token: String,
        payload: DotStandaloneMergePayload
    ): DotStandaloneMergeResponse = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val req = Request.Builder()
            .url("$norm/api/solo/merge")
            .post(json.encodeToString(DotStandaloneMergePayload.serializer(), payload).toRequestBody(jsonMediaType))
            .header("Authorization", "Bearer $token")
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401) throw DotApiException.Unauthorized()
            if (resp.code == 404) return@withContext DotStandaloneMergeResponse(ok = false, error = "not_supported")
            if (!resp.isSuccessful) {
                throw DotApiException.ServerError("单机数据合并失败 (${resp.code})")
            }
            json.decodeFromString<DotStandaloneMergeResponse>(raw)
        }
    }

    fun attachmentEndpointUrl(baseUrl: String, previewUrl: String, download: Boolean = false): String {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val cleanPath = previewUrl.substringBefore('?')
        if (!cleanPath.startsWith("/api/attachments/")) throw DotApiException.InvalidEndpoint()
        val rawName = cleanPath.removePrefix("/api/attachments/")
        val encoded = encodeSegment(rawName)
        return if (download) "$norm/api/attachments/$encoded?download=1" else "$norm/api/attachments/$encoded"
    }

    suspend fun fetchAttachmentBytes(baseUrl: String, token: String, previewUrl: String): ByteArray = withContext(Dispatchers.IO) {
        val url = attachmentEndpointUrl(baseUrl, previewUrl, download = false)
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Authorization", "Bearer $token")
            .build()
        client.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw DotApiException.Unauthorized()
            if (resp.code >= 400) throw DotApiException.ServerError("读取附件失败 (${resp.code})")
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    suspend fun downloadAttachmentToFile(
        baseUrl: String,
        token: String,
        previewUrl: String,
        destination: File
    ): File = withContext(Dispatchers.IO) {
        val url = attachmentEndpointUrl(baseUrl, previewUrl, download = true)
        val dlClient = client.newBuilder()
            .readTimeout(180_000, TimeUnit.MILLISECONDS)
            .build()
        val req = Request.Builder()
            .url(url)
            .get()
            .header("Authorization", "Bearer $token")
            .build()
        dlClient.newCall(req).execute().use { resp ->
            if (resp.code == 401) throw DotApiException.Unauthorized()
            if (resp.code >= 400) throw DotApiException.ServerError("附件下载失败 (${resp.code})")
            val body = resp.body ?: throw DotApiException.ServerError("附件内容为空")
            destination.parentFile?.mkdirs()
            val tmpFile = File(destination.parentFile, ".tmp-${UUID.randomUUID()}")
            try {
                body.byteStream().use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            output.write(buffer, 0, read)
                        }
                        output.flush()
                    }
                }
                if (destination.exists()) destination.delete()
                if (!tmpFile.renameTo(destination)) {
                    tmpFile.copyTo(destination, overwrite = true)
                    tmpFile.delete()
                }
            } finally {
                if (tmpFile.exists()) tmpFile.delete()
            }
            destination
        }
    }

    suspend fun subscribeEvents(
        baseUrl: String,
        token: String,
        clientId: String? = null,
        deviceName: String = "Android",
        appVersion: String = "1.3.7",
        onSnapshot: suspend (DotDashboardSnapshot) -> Unit,
        onDeviceToolRequest: (suspend (DotDeviceToolRequest) -> Unit)? = null,
        onError: suspend (Throwable) -> Unit
    ) = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val sseClient = client.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .build()
        val urlBuilder = StringBuilder("$norm/api/events?platform=android")
        if (!clientId.isNullOrBlank()) urlBuilder.append("&clientId=").append(encodeSegment(clientId))
        urlBuilder.append("&deviceName=").append(URLEncoder.encode(deviceName, "UTF-8"))
        urlBuilder.append("&appVersion=").append(URLEncoder.encode(appVersion, "UTF-8"))
        val req = Request.Builder()
            .url(urlBuilder.toString())
            .get()
            .header("Authorization", "Bearer $token")
            .header("Accept", "text/event-stream")
            .build()
        try {
            sseClient.newCall(req).execute().use { resp ->
                if (resp.code == 401) throw DotApiException.Unauthorized()
                if (resp.code >= 400) throw DotApiException.ServerError("实时连接断开 (${resp.code})")
                val source = resp.body?.source() ?: return@withContext
                var currentEvent = ""
                val dataLines = mutableListOf<String>()
                while (!source.exhausted()) {
                    val line = source.readUtf8Line() ?: break
                    if (line.isEmpty()) {
                        if (dataLines.isNotEmpty()) {
                            val payload = dataLines.joinToString("\n")
                            if (currentEvent == "snapshot") {
                                runCatching { json.decodeFromString<DotDashboardSnapshot>(payload) }
                                    .onSuccess { onSnapshot(it) }
                            } else if (currentEvent == "device_tool_request") {
                                runCatching { json.decodeFromString<DotDeviceToolRequest>(payload) }
                                    .onSuccess { reqItem -> onDeviceToolRequest?.invoke(reqItem) }
                            }
                            dataLines.clear()
                        }
                        currentEvent = ""
                    } else if (line.startsWith("event:")) {
                        currentEvent = line.removePrefix("event:").trim()
                    } else if (line.startsWith("data:")) {
                        dataLines.add(line.removePrefix("data:").trim())
                    }
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            onError(t)
        }
    }

    suspend fun registerDeviceCapabilities(
        baseUrl: String,
        token: String,
        clientId: String,
        deviceName: String,
        appVersion: String,
        osVersion: String,
        modules: List<DotDeviceModuleDescriptor>
    ) {
        val body = buildJsonObject {
            put("clientId", clientId)
            put("platform", "android")
            put("deviceName", deviceName)
            put("appVersion", appVersion)
            put("osVersion", osVersion)
            put("modules", JsonArray(modules.map { mod ->
                buildJsonObject {
                    put("id", mod.id)
                    put("title", mod.title)
                    put("enabled", mod.enabled)
                    put("available", mod.available)
                    put("tools", JsonArray(mod.tools.map { JsonPrimitive(it) }))
                    mod.privacyMode?.let { put("privacyMode", it) }
                    mod.statusText?.let { put("statusText", it) }
                }
            }))
        }
        authedRequest(baseUrl, "/api/device/capabilities", "POST", token, body)
    }

    suspend fun submitDeviceToolResult(
        baseUrl: String,
        token: String,
        payload: DotDeviceToolResultPayload
    ) {
        val raw = json.encodeToString(DotDeviceToolResultPayload.serializer(), payload)
        val obj = json.decodeFromString(JsonObject.serializer(), raw)
        authedRequest(baseUrl, "/api/device/tool-result", "POST", token, obj)
    }

    suspend fun fetchLatestRendezvousBeacon(bearerTokenHex: String): DotEndpointBeaconPayload? {
        val (topic, _) = DotRendezvousCrypto.deriveRendezvousMaterial(bearerTokenHex)
        val lines = pollNtfyMessages(topic, since = "24h")
        for (msg in lines.asReversed()) {
            if (msg.startsWith("dotbox1:")) {
                runCatching { DotRendezvousCrypto.openEndpointPayload(msg, bearerTokenHex) }
                    .getOrNull()?.let { return it }
            }
        }
        return null
    }

    suspend fun fetchPinBootstrapBeacon(pin: String): DotEndpointBeaconPayload? {
        val (topic, _) = DotRendezvousCrypto.derivePinBootstrapMaterial(pin)
        val lines = pollNtfyMessages(topic, since = "15m")
        for (msg in lines.asReversed()) {
            if (msg.startsWith("dotpair1:")) {
                runCatching { DotRendezvousCrypto.openPinBootstrapPayload(msg, pin) }
                    .getOrNull()?.let { return it }
            }
        }
        return null
    }

    private suspend fun pollNtfyMessages(topic: String, since: String): List<String> = withContext(Dispatchers.IO) {
        val trimmedBase = rendezvousBaseUrl.trimEnd('/')
        val ts = System.currentTimeMillis()
        val url = "$trimmedBase/$topic/json?poll=1&since=$since&_ts=$ts"
        val timed = client.newBuilder().callTimeout(3500, TimeUnit.MILLISECONDS).build()
        val req = Request.Builder().url(url).get().header("Cache-Control", "no-store").build()
        try {
            timed.newCall(req).execute().use { resp ->
                if (resp.code != 200) return@withContext emptyList()
                val text = resp.body?.string().orEmpty()
                text.lineSequence().mapNotNull { line ->
                    val s = line.trim()
                    if (s.isEmpty()) null else {
                        runCatching {
                            val obj = json.parseToJsonElement(s) as? JsonObject
                            (obj?.get("message") as? JsonPrimitive)?.content
                        }.getOrNull()
                    }
                }.toList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private suspend fun authedRequest(
        baseUrl: String,
        path: String,
        method: String,
        token: String,
        body: JsonObject?,
        timeoutMs: Long = 10_000L
    ): String = withContext(Dispatchers.IO) {
        val norm = DotPairingParser.normalizeBaseUrl(baseUrl) ?: throw DotApiException.InvalidEndpoint()
        val reqClient = client.newBuilder()
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val builder = Request.Builder()
            .url("$norm$path")
            .header("Authorization", "Bearer $token")
        if (method == "POST") {
            val payloadStr = (body ?: JsonObject(emptyMap())).toString()
            builder.post(payloadStr.toRequestBody(jsonMediaType))
        } else {
            builder.get()
        }
        reqClient.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (resp.code == 401) throw DotApiException.Unauthorized()
            if (resp.code >= 400) {
                val errMsg = runCatching {
                    val obj = json.parseToJsonElement(raw) as? JsonObject
                    (obj?.get("error") as? JsonPrimitive)?.content
                }.getOrNull() ?: "请求处理未完成 (${resp.code})"
                throw DotApiException.ServerError(errMsg)
            }
            raw
        }
    }

    private fun buildAttachmentsArray(attachments: List<DotOutgoingAttachment>): JsonArray = buildJsonArray {
        for (att in attachments) {
            add(buildJsonObject {
                put("kind", att.kind)
                put("mimeType", att.mimeType)
                put("dataBase64", att.dataBase64)
                att.width?.let { put("width", it) }
                att.height?.let { put("height", it) }
                att.ocrText?.takeIf { it.isNotEmpty() }?.let { put("ocrText", it) }
            })
        }
    }

    private fun encodeSegment(id: String): String {
        if (id.isEmpty() || id == "." || id == "..") throw DotApiException.InvalidEndpoint()
        return URLEncoder.encode(id, "UTF-8").replace("+", "%20")
    }

    private fun resolveOperationId(operationId: String?, clientRequestId: String?): String {
        for (candidate in listOfNotNull(operationId, clientRequestId)) {
            if (runCatching { UUID.fromString(candidate) }.isSuccess) return candidate
        }
        return UUID.randomUUID().toString()
    }

    companion object {
        fun endpointCandidates(preferred: String?, urls: List<String>): List<String> {
            val seen = LinkedHashSet<String>()
            for (raw in listOfNotNull(preferred) + urls) {
                val norm = DotPairingParser.normalizeBaseUrl(raw) ?: continue
                seen.add(norm)
            }
            return seen.toList()
        }
    }
}
