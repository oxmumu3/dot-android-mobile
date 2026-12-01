package ai.finvo.dot.mobile.core

import java.net.URI

data class DotParsedPairingInput(
    val pin: String? = null,
    val lanUrl: String? = null,
    val remoteUrl: String? = null,
    val deviceName: String? = null
)

object DotPairingParser {
    fun parse(raw: String): DotParsedPairingInput? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null

        // 1. Check dotmobile://pair?... URI
        val uri = tryParseUri(trimmed)
        if (uri != null && uri.scheme?.lowercase() == "dotmobile") {
            val map = parseQuery(uri.rawQuery)
            val rawPin = map["pin"]?.filter { it.isDigit() }
            val validPin = rawPin?.takeIf { it.length == 6 }
            return DotParsedPairingInput(
                pin = validPin,
                lanUrl = normalizeBaseUrl(map["lan"]),
                remoteUrl = normalizeBaseUrl(map["remote"]),
                deviceName = map["name"]
            )
        }

        // 2. Check pure 6-digit PIN (allowing spaces or hyphens like "007 319")
        val digitsOnly = trimmed.filter { it.isDigit() }
        if (digitsOnly.length == 6 && trimmed.all { it.isDigit() || it.isWhitespace() || it == '-' }) {
            return DotParsedPairingInput(pin = digitsOnly)
        }

        // 3. Check direct HTTP(S) URL with optional ?pin=...
        val lower = trimmed.lowercase()
        if ((lower.startsWith("http://") || lower.startsWith("https://")) && uri != null && !uri.host.isNullOrBlank()) {
            val map = parseQuery(uri.rawQuery)
            val pinParam = map["pin"]?.filter { it.isDigit() }?.takeIf { it.length == 6 }
            val portSuffix = if (uri.port > 0) ":${uri.port}" else ""
            val hostPart = if (uri.host.contains(":") && !uri.host.startsWith("[")) "[${uri.host}]" else uri.host
            val base = normalizeBaseUrl("${uri.scheme}://$hostPart$portSuffix")
            val isHttps = uri.scheme?.lowercase() == "https"
            return DotParsedPairingInput(
                pin = pinParam,
                lanUrl = if (isHttps) null else base,
                remoteUrl = if (isHttps) base else null
            )
        }

        return null
    }

    fun normalizeBaseUrl(raw: String?): String? {
        var text = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        while (text.endsWith("/")) {
            text = text.dropLast(1)
        }
        val uri = tryParseUri(text) ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        if (uri.host.isNullOrBlank()) return null
        return text
    }

    private fun tryParseUri(value: String): URI? = try {
        URI(value)
    } catch (_: Exception) {
        null
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in rawQuery.split("&")) {
            val idx = pair.indexOf("=")
            if (idx <= 0) continue
            val k = java.net.URLDecoder.decode(pair.substring(0, idx), "UTF-8").lowercase()
            val v = java.net.URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            if (v.isNotEmpty()) out[k] = v
        }
        return out
    }
}
