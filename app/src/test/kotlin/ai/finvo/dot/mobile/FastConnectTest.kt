package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotApiClient
import ai.finvo.dot.mobile.core.DotEndpointBeaconPayload
import ai.finvo.dot.mobile.core.DotRendezvousCrypto
import ai.finvo.dot.mobile.core.DotRouteKind
import ai.finvo.dot.mobile.core.DotSavedConnection
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class FastConnectTest {
    private val sampleToken = "a1b2c3d4".repeat(8)

    private fun makeMockClient(
        healthyBases: Set<String>,
        slowFailDelaysMs: Map<String, Long> = emptyMap(),
        beaconPayloadJson: String = "",
        counts: ConcurrentHashMap<String, AtomicInteger>
    ): DotApiClient {
        val okHttp = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val url = req.url
                if (url.host == "ntfy.example") {
                    return@addInterceptor Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(beaconPayloadJson.toResponseBody("text/plain".toMediaType()))
                        .build()
                }
                val base = "${url.scheme}://${url.host}${if ((url.scheme == "http" && url.port != 80) || (url.scheme == "https" && url.port != 443)) ":${url.port}" else ""}"
                counts.computeIfAbsent(base) { AtomicInteger(0) }.incrementAndGet()
                val delayMs = slowFailDelaysMs[base] ?: 0L
                if (delayMs > 0L) {
                    try {
                        Thread.sleep(delayMs)
                    } catch (_: InterruptedException) {
                        throw java.io.IOException("Interrupted")
                    }
                }
                if (base in healthyBases) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body("""{"ok":true,"app":"dot-mobile-bridge"}""".toResponseBody("application/json".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Unavailable")
                        .body("".toResponseBody(null))
                        .build()
                }
            }
            .build()
        return DotApiClient(client = okHttp, rendezvousBaseUrl = "https://ntfy.example")
    }

    @Test
    fun cellularPreferRemoteFirstSkipsLanAndConnectsRemote() = runBlocking {
        val counts = ConcurrentHashMap<String, AtomicInteger>()
        val client = makeMockClient(
            healthyBases = setOf("https://dot-mac.example.com"),
            counts = counts
        )
        val conn = DotSavedConnection(
            deviceName = "MacBook-Pro",
            token = sampleToken,
            lanUrl = "http://192.168.1.50:58471",
            remoteUrl = "https://dot-mac.example.com",
            port = 58471
        )
        val hit = client.resolveReachableEndpoint(
            conn,
            candidateLanUrls = listOf("http://192.168.1.50:58471"),
            preferRemoteFirst = true
        )
        assertNotNull(hit)
        assertEquals("https://dot-mac.example.com", hit?.baseUrl)
        assertEquals(DotRouteKind.REMOTE, hit?.route)
        assertEquals(0, counts["http://192.168.1.50:58471"]?.get() ?: 0)
        assertTrue((counts["https://dot-mac.example.com"]?.get() ?: 0) >= 1)
    }

    @Test
    fun wifiPrefersFastLanAndFallsBackQuicklyWhenLanStalls() = runBlocking {
        val counts1 = ConcurrentHashMap<String, AtomicInteger>()
        val fastLanClient = makeMockClient(
            healthyBases = setOf("http://192.168.1.50:58471", "https://dot-mac.example.com"),
            counts = counts1
        )
        val conn = DotSavedConnection(
            deviceName = "MacBook-Pro",
            token = sampleToken,
            lanUrl = "http://192.168.1.50:58471",
            remoteUrl = "https://dot-mac.example.com",
            port = 58471
        )
        val lanHit = fastLanClient.resolveReachableEndpoint(conn, preferRemoteFirst = false)
        assertEquals("http://192.168.1.50:58471", lanHit?.baseUrl)
        assertEquals(DotRouteKind.LAN, lanHit?.route)

        val counts2 = ConcurrentHashMap<String, AtomicInteger>()
        val stalledLanClient = makeMockClient(
            healthyBases = setOf("https://dot-mac.example.com"),
            slowFailDelaysMs = mapOf("http://192.168.1.50:58471" to 950L),
            counts = counts2
        )
        val t0 = System.currentTimeMillis()
        val remoteHit = stalledLanClient.resolveReachableEndpoint(conn, preferRemoteFirst = false)
        val elapsedMs = System.currentTimeMillis() - t0
        assertEquals("https://dot-mac.example.com", remoteHit?.baseUrl)
        assertEquals(DotRouteKind.REMOTE, remoteHit?.route)
        assertTrue("Expected fallback < 850ms, got ${elapsedMs}ms", elapsedMs < 850L)
    }

    @Test
    fun beaconDeduplicatesAlreadyFailedRemoteUrl() = runBlocking {
        val failedRemote = "https://stale-down.trycloudflare.com"
        val envelope = DotRendezvousCrypto.sealEndpointPayload(
            DotEndpointBeaconPayload(v = 1, remoteUrl = failedRemote, deviceName = "MacBook-Pro", port = 58471),
            sampleToken
        )
        val lineJson = """{"message":"$envelope"}"""
        val counts = ConcurrentHashMap<String, AtomicInteger>()
        val client = makeMockClient(
            healthyBases = emptySet(),
            beaconPayloadJson = lineJson,
            counts = counts
        )
        val conn = DotSavedConnection(
            deviceName = "MacBook-Pro",
            token = sampleToken,
            lanUrl = null,
            remoteUrl = failedRemote,
            port = 58471
        )
        val hit = client.resolveReachableEndpoint(conn, preferRemoteFirst = true)
        assertNull(hit)
        assertEquals(1, counts[failedRemote]?.get() ?: 0)
    }
}
