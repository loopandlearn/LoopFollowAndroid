package com.loopandlearn.loopfollow.remotecore

import java.net.URI
import java.net.URLDecoder
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** RFC 6238 one-time codes (HMAC-SHA1, 30 s steps, 6 digits) from Loop's otpauth:// QR code URL. */
object TOTPGenerator {
    const val PERIOD_SECONDS = 30L

    fun generateTOTP(secret: String, nowMillis: Long = System.currentTimeMillis()): String {
        val counter = nowMillis / 1000 / PERIOD_SECONDS
        val counterData = ByteArray(8) { i -> ((counter shr (56 - i * 8)) and 0xFF).toByte() }
        val hmac = hmacSHA1(base32Decode(secret), counterData)
        val offset = hmac.last().toInt() and 0x0F
        val value = ((hmac[offset].toInt() and 0xFF) shl 24) or
            ((hmac[offset + 1].toInt() and 0xFF) shl 16) or
            ((hmac[offset + 2].toInt() and 0xFF) shl 8) or
            (hmac[offset + 3].toInt() and 0xFF)
        return String.format(java.util.Locale.US, "%06d", (value and 0x7FFFFFFF) % 1_000_000)
    }

    /** The current code for an otpauth:// URL with a `secret`, or the `otp` query value of any other URL. */
    fun extractOTPFromURL(urlString: String, nowMillis: Long = System.currentTimeMillis()): String? {
        if (urlString.isEmpty()) return null
        // A QR label may carry characters java.net.URI rejects but a lenient parser accepts.
        val escaped = buildString {
            for (c in urlString) if (c in " \"<>{}|\\^`") append("%%%02X".format(c.code)) else append(c)
        }
        val uri = runCatching { URI(escaped) }.getOrNull() ?: return null
        if (uri.isOpaque) return null
        if (uri.scheme == "otpauth") {
            queryParameter(uri, "secret")?.let { return generateTOTP(it, nowMillis) }
        }
        return queryParameter(uri, "otp")
    }

    /** The first value of [name] in the URI's query, decoded; null when absent. */
    private fun queryParameter(uri: URI, name: String): String? {
        val query = uri.rawQuery ?: return null
        for (part in query.split("&")) {
            val index = part.indexOf('=')
            val key = if (index >= 0) part.substring(0, index) else part
            if (runCatching { URLDecoder.decode(key, "UTF-8") }.getOrNull() != name) continue
            val value = if (index >= 0) part.substring(index + 1) else ""
            return runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()
        }
        return null
    }

    private fun base32Decode(string: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val result = ArrayList<Byte>()
        var buffer = 0
        var bitsLeft = 0
        for (char in string.uppercase()) {
            val value = alphabet.indexOf(char)
            if (value < 0) continue
            buffer = (buffer shl 5) or value
            bitsLeft += 5
            while (bitsLeft >= 8) {
                bitsLeft -= 8
                result.add(((buffer shr bitsLeft) and 0xFF).toByte())
            }
            buffer = buffer and ((1 shl bitsLeft) - 1)
        }
        return result.toByteArray()
    }

    private fun hmacSHA1(key: ByteArray, data: ByteArray): ByteArray {
        // HMAC zero-pads the key, so an empty key equals a single zero byte; SecretKeySpec rejects empty keys.
        val mac = Mac.getInstance("HmacSHA1")
        mac.init(SecretKeySpec(if (key.isEmpty()) ByteArray(1) else key, "HmacSHA1"))
        return mac.doFinal(data)
    }
}
