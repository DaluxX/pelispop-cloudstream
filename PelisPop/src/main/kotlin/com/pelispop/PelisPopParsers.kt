package com.pelispop

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI

/** A series/anime card found on the home, listing or search pages. */
data class CardItem(
    val name: String,
    val url: String,
    val posterUrl: String?,
    /** "serie" or "anime" */
    val type: String,
    /** Optional episode label shown on the "Últimos Episodios" row, e.g. "T2 E10". */
    val episodeLabel: String? = null
) {
    val isAnime: Boolean get() = type == "anime"
    val displayName: String get() = if (episodeLabel.isNullOrBlank()) name else "$name ($episodeLabel)"
}

data class CardPage(
    val items: List<CardItem>,
    /** Number of raw cards on the page, including movies that were filtered out. */
    val totalCards: Int,
    val hasNext: Boolean
)

data class EpisodeItem(val season: Int, val episode: Int, val title: String)

data class SeriesDetail(
    val url: String,
    val type: String,
    val slug: String,
    val title: String,
    val posterUrl: String?,
    val plot: String?,
    val year: Int?,
    val tags: List<String>,
    val actors: List<String>,
    val episodes: List<EpisodeItem>,
    val recommendations: List<CardItem>
)

/** A video server extracted from the PelisPop player page (already decrypted). */
data class EmbedServer(
    val server: String,
    val language: String,
    val languageLabel: String,
    val url: String
)

/**
 * Pure HTML/JSON parsing of pelispop.mov. Nothing here performs network calls,
 * which keeps the scraping rules easy to unit test.
 */
object PelisPopParsers {
    const val BASE_URL = "https://pelispop.mov"
    private const val PAGE_SIZE = 24

    private val MAPPER = ObjectMapper()
    private val HASH_EPISODE_REGEX = Regex("""#s(\d+)-e(\d+)""")
    private val DATA_LINK_REGEX = Regex("""dataLink\s*=\s*(\[.*?\])\s*;""", RegexOption.DOT_MATCHES_ALL)
    private val CHALLENGE_REGEX = Regex("""LINK_CHALLENGE\s*=\s*['"]([0-9a-fA-F]+)['"]""")
    private val SALT_REGEX = Regex("""LINK_SALT\s*=\s*['"]([0-9a-fA-F]+)['"]""")
    private val YEAR_REGEX = Regex("""\b(?:19|20)\d{2}\b""")
    private val EPISODE_TAG_REGEX = Regex("""^T\d+\s*E\d+$""", RegexOption.IGNORE_CASE)

    fun absoluteUrl(base: String, url: String): String {
        val value = url.trim()
        return when {
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> base.trimEnd('/') + value
            else -> base.trimEnd('/') + "/" + value
        }
    }

    fun languageLabel(code: String): String = when (code.trim().uppercase()) {
        "LAT" -> "Latino"
        "ESP" -> "Castellano"
        "SUB", "VOSE" -> "Subtítulos"
        "JAP" -> "Japonés sub"
        "KOR" -> "Coreano sub"
        else -> code.trim().ifEmpty { "Video" }
    }

    /** Returns "serie", "anime" or null (for movies and anything else). */
    fun seriesTypeFromUrl(url: String): String? {
        val path = runCatching { URI(url).path }.getOrNull() ?: url
        val segments = path.trim('/').split('/').filter { it.isNotEmpty() }
        val index = segments.indexOfFirst { it == "serie" || it == "anime" || it == "pelicula" }
        return when (segments.getOrNull(index)) {
            "serie" -> "serie"
            "anime" -> "anime"
            else -> null
        }
    }

    /** Parses a listing or search page (24 cards per page, pagination with a.next). */
    fun parseCardPage(html: String, baseUrl: String = "$BASE_URL/"): CardPage {
        val doc = Jsoup.parse(html, baseUrl)
        val articles = cardArticles(doc)
        val hasNext = doc.selectFirst("a.next[href], link[rel=next]") != null || articles.size >= PAGE_SIZE
        return CardPage(parseCardElements(articles), articles.size, hasNext)
    }

    /** Returns the cards of the "Últimos Episodios" row from the home page. */
    fun parseLatestEpisodes(html: String, baseUrl: String = "$BASE_URL/"): List<CardItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val sections = doc.select("section.section")
        val latest = sections.firstOrNull { section ->
            val title = section.selectFirst(".section-title")?.text().orEmpty()
            title.contains("Episodio", ignoreCase = true)
        } ?: sections.firstOrNull() ?: return emptyList()
        return parseCardElements(cardArticles(latest))
    }

    /** Parses the related-series carousel of a detail page. */
    fun parseRecommendations(html: String, baseUrl: String): List<CardItem> {
        val doc = Jsoup.parse(html, baseUrl)
        val related = doc.selectFirst("section.related-content") ?: return emptyList()
        return parseCardElements(cardArticles(related))
    }

    /**
     * Parses a /serie/<slug> or /anime/<slug> page: metadata (from JSON-LD when
     * available), poster, genres, actors and every season/episode.
     */
    fun parseSeriesDetail(
        html: String,
        pageUrl: String,
        baseUrl: String = "$BASE_URL/"
    ): SeriesDetail? {
        val doc = Jsoup.parse(html, pageUrl)
        val ctx = doc.selectFirst("#item-context") ?: return null
        val type = ctx.attr("data-type").trim().lowercase()
        if (type != "serie" && type != "anime") return null

        val cleanUrl = pageUrl.substringBefore("#").substringBefore("?").trim()
        val slug = ctx.attr("data-slug").trim().ifBlank {
            cleanUrl.trimEnd('/').substringAfterLast('/')
        }
        val title = (ctx.selectFirst("h1.entry-title")?.text() ?: ctx.attr("data-title")).trim()
        val poster = upgradePoster(ctx.selectFirst(".post-thumbnail img")?.let { imageUrl(it) })

        val ld = findLdSeries(doc)
        val plot = ld?.path("description")?.asText("")?.trim()?.takeIf { it.isNotEmpty() }
            ?: ctx.selectFirst(".description h2")?.let { heading ->
                val clone = heading.clone()
                clone.select(".meta-details").remove()
                clone.text().trim().takeIf { it.isNotEmpty() }
            }
        val tags = ctx.select("span.genres a").map { it.text().trim() }.filter { it.isNotEmpty() }
            .ifEmpty { stringList(ld?.path("genre")) }
        val year = YEAR_REGEX.find(ctx.selectFirst("span.year")?.text().orEmpty())?.value?.toIntOrNull()
            ?: YEAR_REGEX.find(ld?.path("datePublished")?.asText("").orEmpty())?.value?.toIntOrNull()
        val actors = ld?.path("actor")?.let { nodes ->
            nodes.mapNotNull { node ->
                val name = if (node.isTextual) node.asText() else node.path("name").asText("")
                name.trim().takeIf { it.isNotEmpty() && it != "???" }
            }
        }.orEmpty().distinct()

        // Each episode is an <a class="episode-link" data-season data-episode href="#s1-e1">
        // inside <li class="post episodes"> with the episode title in .entry-title.
        val episodes = ArrayList<EpisodeItem>()
        val seen = HashSet<String>()
        for (anchor in doc.select("a.episode-link, a[data-season][data-episode]")) {
            val attrSeason = anchor.attr("data-season").toIntOrNull()
            val attrEpisode = anchor.attr("data-episode").toIntOrNull()
            val hash = HASH_EPISODE_REGEX.find(anchor.attr("href"))
            val season = attrSeason ?: hash?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val episode = attrEpisode ?: hash?.groupValues?.get(2)?.toIntOrNull() ?: continue
            if (!seen.add("$season-$episode")) continue
            val row = anchor.closest("li.post.episodes")
                ?: anchor.closest("li")
                ?: anchor.closest("article")
                ?: anchor.parent()?.parent()
            val epTitle = row?.selectFirst(".entry-title")?.text()?.trim().orEmpty()
            episodes.add(EpisodeItem(season, episode, epTitle))
        }
        episodes.sortWith(compareBy<EpisodeItem> { it.season }.thenBy { it.episode })

        return SeriesDetail(
            url = cleanUrl,
            type = type,
            slug = slug,
            title = title,
            posterUrl = poster,
            plot = plot,
            year = year,
            tags = tags,
            actors = actors,
            episodes = episodes,
            recommendations = parseRecommendations(html, pageUrl)
        )
    }

    /** Extracts the player iframe URL from the HTML returned by /api/episodio/... */
    fun parseEpisodeIframe(fragmentHtml: String): String? {
        if (fragmentHtml.isBlank()) return null
        val doc = Jsoup.parseBodyFragment(fragmentHtml)
        val iframe = doc.selectFirst("iframe[src], iframe[data-src]") ?: return null
        val src = iframe.attr("src").ifBlank { iframe.attr("data-src") }.trim()
        return src.takeIf { it.isNotEmpty() && it != "about:blank" }
    }

    /**
     * Parses the /vidurl/<id>/ player page: reads `dataLink`, LINK_CHALLENGE and
     * LINK_SALT and decrypts every video server. Languages are kept (LAT, SUB...).
     */
    fun parsePlayer(html: String): List<EmbedServer> {
        val dataLinkJson = DATA_LINK_REGEX.find(html)?.groupValues?.get(1) ?: return emptyList()
        val challenge = CHALLENGE_REGEX.find(html)?.groupValues?.get(1) ?: return emptyList()
        val salt = SALT_REGEX.find(html)?.groupValues?.get(1) ?: return emptyList()
        val root = runCatching { MAPPER.readTree(dataLinkJson) }.getOrNull() ?: return emptyList()
        if (!root.isArray) return emptyList()

        val servers = ArrayList<EmbedServer>()
        val seen = HashSet<String>()
        for (languageNode in root) {
            val language = languageNode.path("video_language").asText("").trim().uppercase().ifBlank { "LAT" }
            val label = languageLabel(language)
            val embeds = languageNode.path("sortedEmbeds")
            if (!embeds.isArray) continue
            for (embed in embeds) {
                val server = embed.path("servername").asText("").trim()
                val type = embed.path("type").asText("video").trim().lowercase()
                val encrypted = embed.path("link").asText("").trim()
                if (server.isEmpty() || encrypted.isEmpty() || type == "download") continue
                val url = runCatching {
                    PelisPopCrypto.decryptEmbedLink(encrypted, challenge, salt)
                }.getOrNull().orEmpty()
                if (!url.startsWith("http://") && !url.startsWith("https://")) continue
                if (seen.add("$language|$server|$url")) {
                    servers.add(EmbedServer(server, language, label, url))
                }
            }
        }
        return servers
    }

    private fun cardArticles(root: Element): List<Element> =
        root.select("article.post").filter { it.id() != "item-context" && !it.hasClass("single") }

    private fun parseCardElements(articles: List<Element>): List<CardItem> {
        val items = LinkedHashMap<String, CardItem>()
        for (article in articles) {
            val link = article.selectFirst("a.lnk-blk[href]") ?: article.selectFirst("a[href]") ?: continue
            val href = link.absUrl("href").ifBlank { link.attr("href") }.trim()
            if (href.isEmpty()) continue
            val cleanUrl = href.substringBefore("#").substringBefore("?").trim().trimEnd('/')
            val type = seriesTypeFromUrl(cleanUrl) ?: continue
            val name = article.selectFirst(".entry-title")?.text()?.trim().orEmpty()
            if (name.isEmpty()) continue
            val poster = article.selectFirst("img")?.let { imageUrl(it) }
            val tag = article.selectFirst(".entry-meta .vote span")?.text()?.trim()
            val episodeLabel = tag?.takeIf { EPISODE_TAG_REGEX.matches(it) }
            if (cleanUrl !in items) {
                items[cleanUrl] = CardItem(name, cleanUrl, poster, type, episodeLabel)
            }
        }
        return items.values.toList()
    }

    private fun imageUrl(img: Element): String? {
        for (attr in listOf("data-src", "data-lazy-src", "data-original", "src")) {
            val value = img.attr(attr).trim()
            if (value.isNotEmpty() && !value.startsWith("data:image")) {
                return img.absUrl(attr).ifBlank { value }
            }
        }
        return null
    }

    private fun upgradePoster(url: String?): String? {
        if (url.isNullOrBlank()) return null
        return url.replace("/w200/", "/w500/").replace("/w300/", "/w500/")
    }

    private fun findLdSeries(doc: Document): JsonNode? {
        for (script in doc.select("script[type=application/ld+json]")) {
            val node = runCatching { MAPPER.readTree(script.data()) }.getOrNull() ?: continue
            findSeriesNode(node)?.let { return it }
        }
        return null
    }

    private fun findSeriesNode(node: JsonNode?): JsonNode? {
        if (node == null) return null
        if (node.isObject) {
            val type = node.path("@type").asText("")
            if (type == "TVSeries" || type == "TVShow") return node
            node.get("@graph")?.let { graph ->
                for (child in graph) findSeriesNode(child)?.let { return it }
            }
        } else if (node.isArray) {
            for (child in node) findSeriesNode(child)?.let { return it }
        }
        return null
    }

    private fun stringList(node: JsonNode?): List<String> {
        if (node == null || node.isMissingNode || node.isNull) return emptyList()
        val result = ArrayList<String>()
        if (node.isArray) {
            for (child in node) {
                val value = if (child.isTextual) child.asText() else child.path("name").asText("")
                if (value.trim().isNotEmpty()) result.add(value.trim())
            }
        } else if (node.isTextual && node.asText().trim().isNotEmpty()) {
            result.add(node.asText().trim())
        }
        return result
    }
}
