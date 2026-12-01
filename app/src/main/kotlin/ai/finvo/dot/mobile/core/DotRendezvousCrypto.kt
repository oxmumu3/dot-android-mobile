package ai.finvo.dot.mobile.core

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class DotRendezvousException(message: String, cause: Throwable? = null) : Exception(message, cause)

object DotRendezvousCrypto {
    const val PIN_PBKDF2_ITERATIONS = 100_000
    private val json = Json { ignoreUnknownKeys = true }
    private val secureRandom = SecureRandom()

    data class Material(val topic: String, val keyBytes: ByteArray)

    fun deriveRendezvousMaterial(bearerTokenHex: String): Material {
        val cleaned = bearerTokenHex.trim().lowercase()
        val ikm = decodeHex(cleaned)
        if (cleaned.length != 64 || ikm == null) {
            throw DotRendezvousException("配对密钥格式无效")
        }

        val topicSalt = sha256("dot-mobile-rendezvous-topic-v1".toByteArray(Charsets.UTF_8))
        val topicBytes = hkdfSha256(
            ikm = ikm,
            salt = topicSalt,
            info = "ntfy-topic".toByteArray(Charsets.UTF_8),
            length = 16
        )
        val topic = "dotmb1-${toHex(topicBytes)}"

        val encSalt = sha256("dot-mobile-rendezvous-aead-v1".toByteArray(Charsets.UTF_8))
        val symKey = hkdfSha256(
            ikm = ikm,
            salt = encSalt,
            info = "aes-256-gcm-key".toByteArray(Charsets.UTF_8),
            length = 32
        )
        return Material(topic = topic, keyBytes = symKey)
    }

    fun computeTokenFingerprint(bearerTokenHex: String): String {
        val cleaned = bearerTokenHex.trim().lowercase()
        val digest = sha256("dot-mobile-fp:v1:$cleaned".toByteArray(Charsets.UTF_8))
        return toHex(digest).take(12)
    }

    fun sealEndpointPayload(payload: DotEndpointBeaconPayload, bearerTokenHex: String): String {
        val material = deriveRendezvousMaterial(bearerTokenHex)
        val plaintext = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val combined = aesGcmEncrypt(plaintext, material.keyBytes)
        return "dotbox1:${base64UrlEncode(combined)}"
    }

    fun openEndpointPayload(envelope: String, bearerTokenHex: String): DotEndpointBeaconPayload {
        val trimmed = envelope.trim()
        if (!trimmed.startsWith("dotbox1:")) {
            throw DotRendezvousException("加密寻址信封格式无法识别")
        }
        val b64 = trimmed.removePrefix("dotbox1:")
        val raw = base64UrlDecode(b64)
        if (raw == null || raw.size < 29) {
            throw DotRendezvousException("加密寻址信封格式无法识别")
        }
        val material = deriveRendezvousMaterial(bearerTokenHex)
        return try {
            val plaintext = aesGcmDecrypt(raw, material.keyBytes)
            json.decodeFromString<DotEndpointBeaconPayload>(plaintext.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw DotRendezvousException("配对码不匹配或寻址信封已过期", e)
        }
    }

    fun derivePinBootstrapMaterial(pin: String): Material {
        val normalized = pin.trim()
        if (normalized.length != 6 || !normalized.all { it.isDigit() }) {
            throw DotRendezvousException("请输入完整的 6 位数字配对码")
        }
        val hmacKey = SecretKeySpec("dot-mobile-pair-topic-v1".toByteArray(Charsets.UTF_8), "HmacSHA256")
        val mac = Mac.getInstance("HmacSHA256").apply { init(hmacKey) }
            .doFinal(normalized.toByteArray(Charsets.UTF_8))
        val topic = "dotpair1-${toHex(mac).take(14)}"

        val salt = "dot-mobile-pair-aead-salt-v1:$topic".toByteArray(Charsets.UTF_8)
        val derived = try {
            val spec = PBEKeySpec(normalized.toCharArray(), salt, PIN_PBKDF2_ITERATIONS, 256)
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } catch (e: Exception) {
            throw DotRendezvousException("安全密钥派生失败", e)
        }
        return Material(topic = topic, keyBytes = derived)
    }

    fun sealPinBootstrapPayload(payload: DotEndpointBeaconPayload, pin: String): String {
        val material = derivePinBootstrapMaterial(pin)
        val plaintext = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val combined = aesGcmEncrypt(plaintext, material.keyBytes)
        return "dotpair1:${base64UrlEncode(combined)}"
    }

    fun openPinBootstrapPayload(envelope: String, pin: String): DotEndpointBeaconPayload {
        val trimmed = envelope.trim()
        if (!trimmed.startsWith("dotpair1:")) {
            throw DotRendezvousException("加密寻址信封格式无法识别")
        }
        val b64 = trimmed.removePrefix("dotpair1:")
        val raw = base64UrlDecode(b64)
        if (raw == null || raw.size < 29) {
            throw DotRendezvousException("加密寻址信封格式无法识别")
        }
        val material = derivePinBootstrapMaterial(pin)
        return try {
            val plaintext = aesGcmDecrypt(raw, material.keyBytes)
            json.decodeFromString<DotEndpointBeaconPayload>(plaintext.toString(Charsets.UTF_8))
        } catch (e: Exception) {
            throw DotRendezvousException("配对码不匹配或寻址信封已过期", e)
        }
    }

    private fun aesGcmEncrypt(plaintext: ByteArray, keyBytes: ByteArray): ByteArray {
        val iv = ByteArray(12).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        val cipherAndTag = cipher.doFinal(plaintext)
        return iv + cipherAndTag
    }

    private fun aesGcmDecrypt(combined: ByteArray, keyBytes: ByteArray): ByteArray {
        val iv = combined.copyOfRange(0, 12)
        val cipherAndTag = combined.copyOfRange(12, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
        return cipher.doFinal(cipherAndTag)
    }

    private fun hkdfSha256(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(if (salt.isEmpty()) ByteArray(32) else salt, "HmacSHA256"))
            doFinal(ikm)
        }
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(prk, "HmacSHA256")) }
        val out = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            mac.reset()
            mac.update(t)
            mac.update(info)
            mac.update(counter.toByte())
            t = mac.doFinal()
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, out, offset, copyLen)
            offset += copyLen
            counter++
        }
        return out
    }

    private fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    private fun decodeHex(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun toHex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }

    private fun base64UrlEncode(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun base64UrlDecode(text: String): ByteArray? = try {
        val padded = when (text.length % 4) {
            2 -> "$text=="
            3 -> "$text="
            else -> text
        }
        Base64.getUrlDecoder().decode(padded)
    } catch (_: IllegalArgumentException) {
        null
    }
}
