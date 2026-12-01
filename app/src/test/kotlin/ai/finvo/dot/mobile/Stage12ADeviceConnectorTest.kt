package ai.finvo.dot.mobile

import ai.finvo.dot.mobile.core.DotAndroidHandoffUrlBuilder
import ai.finvo.dot.mobile.core.DotDeviceModuleDescriptor
import ai.finvo.dot.mobile.core.DotDeviceToolRequest
import ai.finvo.dot.mobile.core.DotDeviceToolResultPayload
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Stage12ADeviceConnectorTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun handoffUrlsEncodeChineseDestinationsAndQueries() {
        val amap = DotAndroidHandoffUrlBuilder.amapUrl("上海外滩", 31.2397, 121.4998)
        assertTrue(amap.startsWith("androidamap://route?"))
        assertTrue(amap.contains("dlat=31.2397"))

        val baidu = DotAndroidHandoffUrlBuilder.baiduMapsUrl("上海外滩", 31.2397, 121.4998)
        assertTrue(baidu.startsWith("baidumap://map/direction?"))

        val netease = DotAndroidHandoffUrlBuilder.neteaseMusicUrl("Taylor Swift")
        assertEquals("orpheus://search?keyword=Taylor%20Swift", netease)

        val call = DotAndroidHandoffUrlBuilder.phoneCallUrl("+86 138-0013-8000")
        assertEquals("tel:+8613800138000", call)
    }

    @Test
    fun deviceToolRequestAndModuleDescriptorRoundTrip() {
        val raw = """{"requestId":"devreq-1","operationId":"op-1","tool":"maps.handoff","args":{"name":"外滩"},"timeoutMs":12000}"""
        val req = json.decodeFromString(DotDeviceToolRequest.serializer(), raw)
        assertEquals("devreq-1", req.requestId)
        assertEquals("maps.handoff", req.tool)

        val mod = DotDeviceModuleDescriptor(id = "alarms", title = "闹钟", enabled = true, tools = listOf("alarms.create"))
        val encoded = json.encodeToString(DotDeviceModuleDescriptor.serializer(), mod)
        assertTrue(encoded.contains("alarms.create"))

        val resultPayload = DotDeviceToolResultPayload(requestId = "devreq-1", ok = true)
        assertTrue(json.encodeToString(DotDeviceToolResultPayload.serializer(), resultPayload).contains("devreq-1"))
    }
}
