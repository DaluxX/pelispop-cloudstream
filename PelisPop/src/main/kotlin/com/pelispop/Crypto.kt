package com.pelispop

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Small dependency-free helpers used to decrypt the links of the PelisPop player
 * and the tracking endpoint of the VidHigh / FileSunny players.
 *
 * They are self-contained on purpose (no android.util.Base64, no java.util.Base64)
 * so they work on every Android version supported by Cloudstream and can be
 * covered by plain JVM unit tests.
 */
internal object Hex {
    private const val DIGITS = "0123456789abcdef"

    fun encode(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            out.append(DIGITS[v ushr 4])
            out.append(DIGITS[v and 0x0F])
        }
        return out.toString()
    }

    fun decode(value: String): ByteArray {
        val s = value.trim()
        require(s.length % 2 == 0) { "Invalid hex string length" }
        val out = ByteArray(s.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(s[i * 2], 16)
            val lo = Character.digit(s[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "Invalid hex character" }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }
}

internal object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE = IntArray(128) { -1 }.also { table ->
        for (i in ALPHABET.indices) table[ALPHABET[i].code] = i
    }

    fun decode(input: String): ByteArray {
        val out = ByteArrayOutputStream(input.length * 3 / 4 + 3)
        var buffer = 0
        var bits = 0
        for (ch in input) {
            if (ch == '=') break
            val value = if (ch.code < 128) DECODE[ch.code] else -1
            if (value < 0) continue // skip whitespace or line breaks
            buffer = (buffer shl 6) or value
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer shr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    fun encode(bytes: ByteArray): String {
        val out = StringBuilder((bytes.size + 2) / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = if (i + 1 < bytes.size) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < bytes.size) bytes[i + 2].toInt() and 0xFF else 0
            out.append(ALPHABET[b0 ushr 2])
            out.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            out.append(if (i + 1 < bytes.size) ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            out.append(if (i + 2 < bytes.size) ALPHABET[b2 and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }
}

internal object AesCbc {
    private const val TRANSFORMATION = "AES/CBC/PKCS5Padding"

    fun encrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }

    fun decrypt(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(data)
    }
}

/** Decrypts the server links embedded in https://pelispop.mov/vidurl/<id>/ pages. */
internal object PelisPopCrypto {
    /**
     * Each link in `dataLink` is Base64( IV[16] || AES-256-CBC(link, key) ).
     * The key is SHA-256(LINK_CHALLENGE + LINK_SALT) and both values are rendered
     * into the HTML on every request.
     */
    fun decryptEmbedLink(encryptedBase64: String, challenge: String, salt: String): String {
        val key = MessageDigest.getInstance("SHA-256")
            .digest((challenge + salt).toByteArray(Charsets.UTF_8))
        val raw = Base64Codec.decode(encryptedBase64)
        require(raw.size > 16) { "Ciphertext too short" }
        val iv = raw.copyOfRange(0, 16)
        val ciphertext = raw.copyOfRange(16, raw.size)
        val plain = AesCbc.decrypt(ciphertext, key, iv)
        return String(plain, Charsets.UTF_8).replace("`", "").trim()
    }
}

/**
 * Protocol used by the VidHigh / FileSunny players:
 *
 *  - key hex = codepoints of "𝕊𝔼𝕮𝚁𝔼𝚃𝓚𝓔𝓨𝟙𝟚𝟛" + day number, truncated/padded to 32 hex chars
 *  - iv  hex = codepoints of "🔐🗝️🔑🚪🛡️⚡" + hostname, truncated/padded to 32 hex chars
 *  - GET /api/stream/tracking?c=<AES-CBC(slug) as hex>&transport=body
 *  - the response carries the encrypted JSON in the `X-Tracking` header
 */
internal object TrackingCrypto {
    // 𝕊 𝔼 𝕮 𝚁 𝔼 𝚃 𝓚 𝓔 𝓨 𝟙 𝟚 𝟛
    private val KEY_CODEPOINTS = intArrayOf(
        0x1D54A, 0x1D53C, 0x1D56E, 0x1D681, 0x1D53C, 0x1D683,
        0x1D4DA, 0x1D4D4, 0x1D4E8, 0x1D7D9, 0x1D7DA, 0x1D7DB
    )

    // 🔐 🗝️ 🔑 🚪 🛡️ ⚡
    private val SALT_CODEPOINTS = intArrayOf(0x1F510, 0x1F5DD, 0x1F511, 0x1F6AA, 0x1F6E1, 0x26A1)

    fun keyHex(nowMillis: Long = System.currentTimeMillis()): String {
        val day = nowMillis / 86_400_000L
        val prefix = KEY_CODEPOINTS.joinToString("") { Integer.toHexString(it) }
        return (prefix + java.lang.Long.toHexString(day)).take(32).padEnd(32, '0')
    }

    fun ivHex(hostname: String): String {
        val prefix = SALT_CODEPOINTS.joinToString("") { Integer.toHexString(it) }
        val value = prefix + Hex.encode(hostname.toByteArray(Charsets.UTF_8))
        return value.take(32).padEnd(32, '0')
    }

    fun encryptSlugHex(
        slug: String,
        hostname: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val key = Hex.decode(keyHex(nowMillis))
        val iv = Hex.decode(ivHex(hostname))
        return Hex.encode(AesCbc.encrypt(slug.toByteArray(Charsets.UTF_8), key, iv))
    }

    fun decryptTrackingHex(
        cipherHex: String,
        hostname: String,
        nowMillis: Long = System.currentTimeMillis()
    ): String {
        val key = Hex.decode(keyHex(nowMillis))
        val iv = Hex.decode(ivHex(hostname))
        return String(AesCbc.decrypt(Hex.decode(cipherHex), key, iv), Charsets.UTF_8)
    }
}
