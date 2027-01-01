package com.pelispop

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CryptoTest {

    @Test
    fun base64CodecMatchesKnownValues() {
        assertEquals("hello world", String(Base64Codec.decode("aGVsbG8gd29ybGQ="), Charsets.UTF_8))
        assertEquals(
            "https://vidhigh-player.com/J91UeFy7gPc",
            String(
                Base64Codec.decode(
                    "aHR0cHM6Ly92aWRoaWdoLXBsYXllci5jb20vSjkxVWVGeTdnUGM="
                ),
                Charsets.UTF_8
            )
        )
        val bytes = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        assertArrayEquals(bytes, Base64Codec.decode(Base64Codec.encode(bytes)))
        assertEquals("YQ==", Base64Codec.encode("a".toByteArray()))
        assertEquals("YWI=", Base64Codec.encode("ab".toByteArray()))
        assertEquals("YWJj", Base64Codec.encode("abc".toByteArray()))
    }

    @Test
    fun playerLinkDecryptsWithChallengeAndSalt() {
        val link = PelisPopCrypto.decryptEmbedLink(
            "ZXbew77qAOTgIiHs+Qxpi5+L9HlK6U3s/OGmYvCF3Bvlks3lXXcqGphJJcCw2cfJB823zyzmO6xCRp2lzxE/JA==",
            "dd2e496396e5845705e33fc0d79a75e9",
            "6d07665b9850a0db"
        )
        assertEquals("https://vidhigh-player.com/J91UeFy7gPc", link)

        val filesunny = PelisPopCrypto.decryptEmbedLink(
            "nzKSpIo2UFp9LqVmY55TKqLwb/LoboKZr5LVqm4Ab2xvhHYoLYbt/8YMsdQ1/1Hi",
            "dd2e496396e5845705e33fc0d79a75e9",
            "6d07665b9850a0db"
        )
        assertEquals("https://filesunny-play.com/antu", filesunny)
    }

    @Test
    fun trackingKeyAndIvMatchThePlayerBundle() {
        assertEquals("1d54a1d53c1d56e1d6811d53c1d6831d", TrackingCrypto.keyHex())
        assertEquals(
            "1f5101f5dd1f5111f6aa1f6e126a1766",
            TrackingCrypto.ivHex("vidhigh-player.com")
        )
        assertEquals(
            "1f5101f5dd1f5111f6aa1f6e126a1666",
            TrackingCrypto.ivHex("filesunny-play.com")
        )
    }

    @Test
    fun trackingSlugEncryptionMatchesCapturedRequests() {
        assertEquals(
            "5bd139f9d4d8f609ff0dcffd87b09346",
            TrackingCrypto.encryptSlugHex("UHiRXAABHG0", "vidhigh-player.com")
        )
        assertEquals(
            "cc96eab5bc50092de7cc1d92d1bacb6c",
            TrackingCrypto.encryptSlugHex("z6qy", "filesunny-play.com")
        )
        // The same request generates the same ciphertext for the current day.
        assertEquals(
            TrackingCrypto.encryptSlugHex("UHiRXAABHG0", "vidhigh-player.com"),
            TrackingCrypto.encryptSlugHex("UHiRXAABHG0", "vidhigh-player.com")
        )
    }

    @Test
    fun trackingCiphertextCanBeDecryptedBack() {
        val host = "vidhigh-player.com"
        val original = """{"stream":{"hls":"https://example.com/master.txt"}}"""
        val encrypted = TrackingCrypto.encryptSlugHex(original, host)
        assertTrue(encrypted.matches(Regex("[0-9a-f]+")))
        assertEquals(original, TrackingCrypto.decryptTrackingHex(encrypted, host))
    }
}
