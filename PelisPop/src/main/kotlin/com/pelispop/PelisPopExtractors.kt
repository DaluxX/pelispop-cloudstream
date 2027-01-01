package com.pelispop

import com.fasterxml.jackson.databind.ObjectMapper
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import java.net.URI

/**
 * Video extraction for the servers exposed by pelispop.mov.
 *
 *  - vidhigh / filesunny: self-hosted players using the encrypted tracking API
 *    (implemented here so it keeps working regardless of Cloudstream's built-in extractors).
 *  - doodstream: DoodStream mirror (vide0.net -> playmogo.com), resolved with /pass_md5.
 *  - everything else (voe, filemoon, streamwish, ...): delegated to Cloudstream's
 *    built-in extractors through loadExtractor().
 */
object PelisPopExtractors {
    private val MAPPER = ObjectMapper()
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val PASS_MD5_REGEX = Regex("""/pass_md5/[^'"\s<>]+""")
    private val QUALITY_REGEX = Regex("""\b(\d{3,4})[pP]\b""")

    private val DOOD_HINTS = listOf(
        "dood", "vide0", "playmogo", "dsvplay", "ds2play", "ds2video", "d0000d", "d000d", "dooood"
    )

    fun isTrackingPlayer(server: EmbedServer): Boolean {
        val name = server.server.lowercase()
        val host = hostOf(server.url)
        return name == "vidhigh" || name == "filesunny" || host.contains("vidhigh") || host.contains("filesunny")
    }

    fun isDood(server: EmbedServer): Boolean {
        val name = server.server.lowercase()
        val host = hostOf(server.url)
        return name == "doodstream" || name == "dood" || DOOD_HINTS.any { host.contains(it) }
    }

    /** VidHigh / FileSunny: resolves the HLS stream through the encrypted tracking endpoint. */
    suspend fun extractTracking(server: EmbedServer, callback: (ExtractorLink) -> Unit): Boolean {
        val uri = runCatching { URI(server.url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase().orEmpty()
        val slug = uri.path.orEmpty().trimEnd('/').substringAfterLast('/')
        if (host.isEmpty() || slug.isEmpty()) return false

        val baseName = if (server.server.equals("filesunny", true) || host.contains("filesunny")) "FileSunny" else "VidHigh"
        val source = "$baseName ${server.languageLabel}"
        val origin = "${uri.scheme}://${uri.authority}"
        val encryptedSlug = TrackingCrypto.encryptSlugHex(slug, host)
        val trackingUrl = "$origin/api/stream/tracking?c=$encryptedSlug&transport=body"
        val response = app.get(
            trackingUrl,
            headers = mapOf(
                "Accept" to "application/json, text/plain, */*",
                "Origin" to origin
            ),
            referer = server.url
        )
        // okhttp3.Headers.get() is case-insensitive.
        val trackingHeader = response.headers["x-tracking"]
        val encryptedBody = response.text.trim().takeIf { it.isNotEmpty() && it.matches(Regex("[0-9a-fA-F]+")) }
        val cipherHex = trackingHeader?.trim()?.takeIf { it.isNotEmpty() } ?: encryptedBody ?: return false

        val json = TrackingCrypto.decryptTrackingHex(cipherHex, host)
        val stream = MAPPER.readTree(json).path("stream")
        if (stream.isMissingNode || stream.isNull) return false

        var emitted = false

        val hls = stream.path("hls").asText("").trim()
        if (hls.isNotEmpty()) {
            val generated = runCatching {
                M3u8Helper.generateM3u8(
                    source = source,
                    streamUrl = hls,
                    referer = server.url,
                    headers = mapOf("Referer" to server.url),
                    name = source
                )
            }.getOrNull()
            if (!generated.isNullOrEmpty()) {
                generated.forEach { link ->
                    callback(link)
                    emitted = true
                }
            } else {
                callback(
                    newExtractorLink(source, source, hls, ExtractorLinkType.M3U8) {
                        this.referer = server.url
                        this.quality = Qualities.Unknown.value
                    }
                )
                emitted = true
            }
        }

        // Older renders of the player may expose alternative sources.
        for (key in listOf("tiktok", "tiktok_alt", "direct")) {
            val url = stream.path(key).asText("").trim()
            if (url.isEmpty()) continue
            val type = if (key.startsWith("tiktok") || url.contains(".m3u8")) {
                ExtractorLinkType.M3U8
            } else {
                ExtractorLinkType.VIDEO
            }
            callback(
                newExtractorLink(source, source, url, type) {
                    this.referer = server.url
                    this.quality = Qualities.Unknown.value
                }
            )
            emitted = true
        }
        return emitted
    }

    /** DoodStream mirror: fetch the embed page and resolve the CDN URL through /pass_md5. */
    suspend fun extractDood(
        server: EmbedServer,
        referer: String?,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val embedUrl = server.url.replace("/d/", "/e/")
        val request = app.get(embedUrl, referer = referer)
        val finalUrl = request.url
        val base = originOf(finalUrl)
        val html = request.text

        val passPath = PASS_MD5_REGEX.find(html)?.value ?: return false
        val token = passPath.substringAfterLast('/')
        val fileBase = app.get(base + passPath, referer = finalUrl).text.trim()
        if (!fileBase.startsWith("http")) return false

        val randomPart = buildString(10) {
            repeat(10) { append(ALPHABET.random()) }
        }
        val videoUrl = "$fileBase$randomPart?token=$token"
        val title = html.substringAfter("<title>", "").substringBefore("</title>", "")
        val quality = QUALITY_REGEX.find(title)?.groupValues?.get(1)?.toIntOrNull()
        val source = "DoodStream ${server.languageLabel}"
        callback(
            newExtractorLink(source, source, videoUrl, ExtractorLinkType.VIDEO) {
                this.referer = "$base/"
                this.quality = quality ?: Qualities.Unknown.value
            }
        )
        return true
    }

    /** Delegates to Cloudstream's built-in extractors and labels the links with the audio language. */
    suspend fun extractBuiltIn(
        server: EmbedServer,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val found = ArrayList<ExtractorLink>()
        runCatching {
            loadExtractor(server.url, referer, subtitleCallback) { link -> found.add(link) }
        }
        var emitted = false
        for (link in found) {
            val label = server.languageLabel
            val base = link.source.ifBlank { link.name }.ifBlank { server.server }
            val source = if (base.contains(label, ignoreCase = true)) base else "$base $label"
            val relabelled = newExtractorLink(source, source, link.url, link.type) {
                this.referer = link.referer
                this.quality = link.quality
                this.headers = link.headers
                this.extractorData = link.extractorData
                this.audioTracks = link.audioTracks
            }
            callback(relabelled)
            emitted = true
        }
        return emitted
    }

    private fun hostOf(url: String): String =
        runCatching { URI(url).host }.getOrNull()?.lowercase().orEmpty()

    private fun originOf(url: String): String {
        val uri = URI(url)
        return "${uri.scheme}://${uri.authority}"
    }
}
