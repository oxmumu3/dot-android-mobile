package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotApiClient
import ai.finvo.dot.mobile.core.DotApiException
import ai.finvo.dot.mobile.core.DotPairingParser
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingDiagnosticsTest {

    @Test
    fun pairingWithNoDiscoveredCandidatesGivesActionableGuidance() = runTest {
        val api = DotApiClient(rendezvousBaseUrl = "http://127.0.0.1:1")
        var caught: DotApiException.PairingFailed? = null
        try {
            api.pair(pin = "720019", candidateUrls = emptyList())
        } catch (e: DotApiException.PairingFailed) {
            caught = e
        }
        val msg = caught?.message.orEmpty()
        assertTrue("Expected mDNS/QR/manual IP guidance, got: $msg", msg.contains("改用扫码秒绑"))
        assertTrue("Expected manual LAN IP hint, got: $msg", msg.contains("58471"))
    }

    @Test
    fun manualLanAddressAndQrParsingWorkReliably() {
        assertEquals("http://192.168.1.8:58471", DotPairingParser.normalizeBaseUrl("http://192.168.1.8:58471/"))
        assertEquals("https://dot.example.com", DotPairingParser.normalizeBaseUrl("https://dot.example.com/"))
        val qr = DotPairingParser.parse("dotmobile://pair?pin=720019&lan=http%3A%2F%2F192.168.1.8%3A58471")
        assertEquals("720019", qr?.pin)
        assertEquals("http://192.168.1.8:58471", qr?.lanUrl)
    }
}
