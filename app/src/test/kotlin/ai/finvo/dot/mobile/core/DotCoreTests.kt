package ai.finvo.dot.mobile.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DotRendezvousCryptoTest {
    private val sampleToken = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"

    @Test
    fun computeTokenFingerprintIsDeterministic12HexChars() {
        val fp1 = DotRendezvousCrypto.computeTokenFingerprint(sampleToken)
        val fp2 = DotRendezvousCrypto.computeTokenFingerprint(sampleToken.uppercase())
        assertEquals(12, fp1.length)
        assertEquals(fp1, fp2)
        assertTrue(fp1.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun sealAndOpenEndpointBoxRoundTrips() {
        val payload = DotEndpointBeaconPayload(
            v = 1,
            lanUrl = "http://192.168.1.42:58471",
            remoteUrl = "https://example.trycloudflare.com",
            deviceName = "MacBook Pro",
            port = 58471,
            tailscaleUrl = "http://100.88.1.5:58471"
        )
        val sealed = DotRendezvousCrypto.sealEndpointPayload(payload, sampleToken)
        assertTrue(sealed.startsWith("dotbox1:"))

        val opened = DotRendezvousCrypto.openEndpointPayload(sealed, sampleToken)
        assertEquals(payload.lanUrl, opened.lanUrl)
        assertEquals(payload.remoteUrl, opened.remoteUrl)
        assertEquals(payload.tailscaleUrl, opened.tailscaleUrl)
        assertEquals("MacBook Pro", opened.deviceName)
    }

    @Test(expected = DotRendezvousException::class)
    fun openEndpointBoxRejectsWrongToken() {
        val sealed = DotRendezvousCrypto.sealEndpointPayload(
            DotEndpointBeaconPayload(lanUrl = "http://10.0.0.2:58471"),
            sampleToken
        )
        val wrongToken = "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff"
        DotRendezvousCrypto.openEndpointPayload(sealed, wrongToken)
    }

    @Test
    fun sealAndOpenPinBootstrapRoundTrips() {
        val payload = DotEndpointBeaconPayload(
            lanUrl = "http://10.0.2.2:58478",
            port = 58478,
            deviceName = "Workstation"
        )
        val envelope = DotRendezvousCrypto.sealPinBootstrapPayload(payload, "042910")
        assertTrue(envelope.startsWith("dotpair1:"))

        val opened = DotRendezvousCrypto.openPinBootstrapPayload(envelope, "042910")
        assertEquals("http://10.0.2.2:58478", opened.lanUrl)
        assertEquals(58478, opened.port)
    }

    @Test(expected = DotRendezvousException::class)
    fun pinBootstrapRejectsTamperedPin() {
        val envelope = DotRendezvousCrypto.sealPinBootstrapPayload(
            DotEndpointBeaconPayload(lanUrl = "http://10.0.2.2:58478"),
            "042910"
        )
        DotRendezvousCrypto.openPinBootstrapPayload(envelope, "042911")
    }
}

class DotPairingParserTest {
    @Test
    fun parsesDotMobileUriWithQueryParams() {
        val parsed = DotPairingParser.parse(
            "dotmobile://pair?pin=042910&lan=http%3A%2F%2F192.168.1.9%3A58471&remote=https%3A%2F%2Fabc.trycloudflare.com&name=Mac"
        )
        assertNotNull(parsed)
        assertEquals("042910", parsed?.pin)
        assertEquals("http://192.168.1.9:58471", parsed?.lanUrl)
        assertEquals("https://abc.trycloudflare.com", parsed?.remoteUrl)
        assertEquals("Mac", parsed?.deviceName)
    }

    @Test
    fun parsesSpacedPinAndDirectHttpUrl() {
        val spaced = DotPairingParser.parse("007 319")
        assertEquals("007319", spaced?.pin)

        val direct = DotPairingParser.parse("http://10.0.2.2:58478/?pin=123456")
        assertEquals("123456", direct?.pin)
        assertEquals("http://10.0.2.2:58478", direct?.lanUrl)
        assertNull(direct?.remoteUrl)

        assertNull(DotPairingParser.parse("hello world"))
    }
}

class DotCylinderPoseTest {
    @Test
    fun centerCardLeadsZIndexAndAdjacentCardsStaySymmetric() {
        val front = DotCylinderPose.forIndex(index = 0, theta = 0.0, count = 4)
        val right = DotCylinderPose.forIndex(index = 1, theta = 0.0, count = 4)
        val left = DotCylinderPose.forIndex(index = 3, theta = 0.0, count = 4)

        assertTrue(front.isFront)
        assertEquals(0.0, front.x, 1e-6)
        assertTrue(front.zIndex > right.zIndex)
        assertEquals(-left.x, right.x, 1e-6)
        assertEquals(-left.yawDeg, right.yawDeg, 1e-6)
        assertEquals(left.scale, right.scale, 1e-6)
        assertTrue(right.isSide)
        assertFalse(right.isFront)
    }
}

class DotChatMarkdownParserTest {
    @Test
    fun parsesHeadingsCalloutListCodeAndDropsLocalFileCitation() {
        val raw = """
            # 今日简报
            > 注意先确认发件人称呼
            - 已整理 [邮件原文](file:///tmp/secret.eml)
            - 查看 [外部参考](https://example.com/report)
            ```kotlin
            val x = 1
            ```
        """.trimIndent()

        val blocks = DotChatMarkdownParser.parseBlocks(raw, isStreaming = false)
        assertTrue(blocks.any { it is DotChatMarkdownBlock.Heading && it.text == "今日简报" })
        assertTrue(blocks.any { it is DotChatMarkdownBlock.Callout })
        assertTrue(blocks.any { it is DotChatMarkdownBlock.CodeBlock && it.text.contains("val x = 1") })

        val listBlock = blocks.filterIsInstance<DotChatMarkdownBlock.ListGroup>().first()
        assertFalse(listBlock.items.first().text.contains("file:///tmp"))
        assertTrue(listBlock.items.last().text.contains("https://example.com/report"))

        val preview = DotChatMarkdownParser.proactiveCardPreview(raw, maxLines = 3)
        assertTrue(preview.contains("今日简报"))
        assertFalse(preview.contains("邮件原文"))
    }
}

class DotStreamCommandTest {
    private fun startMockHttpServer(rawResponse: String): Pair<java.net.ServerSocket, Thread> {
        val server = java.net.ServerSocket(0)
        val thread = Thread {
            try {
                server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    var contentLength = 0
                    while (true) {
                        val line = input.readLine() ?: break
                        if (line.isEmpty()) break
                        if (line.lowercase().startsWith("content-length:")) {
                            contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                        }
                    }
                    if (contentLength > 0) {
                        val buf = CharArray(contentLength)
                        var read = 0
                        while (read < contentLength) {
                            val n = input.read(buf, read, contentLength - read)
                            if (n <= 0) break
                            read += n
                        }
                    }
                    socket.getOutputStream().apply {
                        write(rawResponse.toByteArray(Charsets.UTF_8))
                        flush()
                    }
                }
            } catch (_: Exception) {
            }
        }
        thread.isDaemon = true
        thread.start()
        return server to thread
    }

    @Test
    fun streamCommandIgnoresPingAndCompletesNormally() = kotlinx.coroutines.runBlocking {
        val ndjson = listOf(
            """{"type":"ping","ts":"2026-11-24T14:00:00Z"}""",
            """{"type":"ack","clientRequestId":"req-1"}""",
            """{"type":"ping","ts":"2026-11-24T14:00:15Z"}""",
            """{"type":"text_delta","delta":"已整理完成"}""",
            """{"type":"done","ok":true,"reply":"已整理完成","tier":"tier_a"}"""
        ).joinToString("\n") + "\n"
        val http = "HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nConnection: close\r\n\r\n$ndjson"
        val (server, thread) = startMockHttpServer(http)
        try {
            val api = DotApiClient()
            val chunks = mutableListOf<DotStreamChunk>()
            val resp = api.streamCommand(
                baseUrl = "http://127.0.0.1:${server.localPort}",
                token = "test-token",
                text = "hello",
                clientRequestId = "req-1"
            ) { chunk -> chunks.add(chunk) }
            assertTrue(resp.ok)
            assertEquals("已整理完成", resp.reply)
            assertTrue(chunks.any { it is DotStreamChunk.Ack })
            assertTrue(chunks.any { it is DotStreamChunk.TextDelta && it.delta == "已整理完成" })
        } finally {
            server.close()
            thread.join(2000)
        }
    }

    @Test
    fun streamCommandThrowsStreamInterruptedAfterAckOnTruncatedBody() = kotlinx.coroutines.runBlocking {
        val ndjson = listOf(
            """{"type":"ping","ts":"2026-11-24T14:00:00Z"}""",
            """{"type":"ack","clientRequestId":"req-2"}""",
            """{"type":"ping","ts":"2026-11-24T14:00:15Z"}"""
        ).joinToString("\n") + "\n"
        val http = "HTTP/1.1 200 OK\r\nContent-Type: application/x-ndjson\r\nConnection: close\r\n\r\n$ndjson"
        val (server, thread) = startMockHttpServer(http)
        try {
            val api = DotApiClient()
            var thrown: Throwable? = null
            try {
                api.streamCommand(
                    baseUrl = "http://127.0.0.1:${server.localPort}",
                    token = "test-token",
                    text = "hello",
                    clientRequestId = "req-2"
                ) { }
            } catch (e: Throwable) {
                thrown = e
            }
            assertTrue(
                "Expected StreamInterruptedAfterAck, got $thrown",
                thrown is DotApiException.StreamInterruptedAfterAck
            )
        } finally {
            server.close()
            thread.join(2000)
        }
    }
}
