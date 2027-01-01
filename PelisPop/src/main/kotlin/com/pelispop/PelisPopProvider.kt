package com.pelispop

import com.fasterxml.jackson.databind.ObjectMapper
import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.ActorData
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import java.net.URI
import java.net.URLEncoder

data class EpisodeSources(val playerUrl: String, val servers: List<EmbedServer>)

class PelisPopProvider : MainAPI() {
    override var mainUrl = PelisPopParsers.BASE_URL
    override var name = "PelisPop"

    override var lang = "es"
    override val supportedTypes = setOf(TvType.TvSeries, TvType.Anime)

    override val hasMainPage = true
    override val hasQuickSearch = true

    override val mainPage = mainPageOf(
        "$mainUrl/" to "Últimos episodios",
        "$mainUrl/series" to "Series",
        "$mainUrl/series/populares" to "Series populares",
        "$mainUrl/animes" to "Anime",
        "$mainUrl/animes/populares" to "Anime populares",
        "$mainUrl/generos/dorama" to "Doramas"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        val isHomeTab = request.data.trimEnd('/').equals(mainUrl.trimEnd('/'), ignoreCase = true)
        if (isHomeTab) {
            if (page > 1) return newHomePageResponse(request.name, emptyList(), hasNext = false)
            val html = app.get("$mainUrl/").text
            val items = PelisPopParsers.parseLatestEpisodes(html).map { it.toSearchResponse() }
            return newHomePageResponse(request.name, items, hasNext = false)
        }

        val url = if (page <= 1) request.data else appendQuery(request.data, "page=$page")
        val html = app.get(url).text
        val parsed = PelisPopParsers.parseCardPage(html)
        return newHomePageResponse(
            request.name,
            parsed.items.map { it.toSearchResponse() },
            hasNext = parsed.hasNext
        )
    }

    override suspend fun quickSearch(query: String): List<SearchResponse>? = search(query)

    override suspend fun search(query: String): List<SearchResponse>? = searchPage(query, 1).items

    override suspend fun search(query: String, page: Int): SearchResponseList? = searchPage(query, page)

    private suspend fun searchPage(query: String, page: Int): SearchResponseList {
        val encoded = URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        val pageParam = if (page > 1) "&page=$page" else ""
        val html = app.get("$mainUrl/search?s=$encoded$pageParam").text
        val parsed = PelisPopParsers.parseCardPage(html)
        return newSearchResponseList(
            parsed.items.map { it.toSearchResponse() },
            hasNext = parsed.hasNext
        )
    }

    override suspend fun load(url: String): LoadResponse? {
        val cleanUrl = url.substringBefore("#").substringBefore("?").trim().trimEnd('/')
        if (cleanUrl.isEmpty()) return null
        val html = app.get(cleanUrl).text
        val detail = PelisPopParsers.parseSeriesDetail(html, cleanUrl) ?: return null

        val episodes = detail.episodes.map { episode ->
            newEpisode("$mainUrl/api/episodio/${detail.type}/${detail.slug}/${episode.season}/${episode.episode}") {
                this.name = episode.title.ifBlank { "Episodio ${episode.episode}" }
                this.season = episode.season
                this.episode = episode.episode
                this.posterUrl = detail.posterUrl
            }
        }
        val recommendations = detail.recommendations.map { it.toSearchResponse() }
        val tvType = if (detail.type == "anime") TvType.Anime else TvType.TvSeries

        return newTvSeriesLoadResponse(detail.title, cleanUrl, tvType, episodes) {
            this.posterUrl = detail.posterUrl
            this.year = detail.year
            this.plot = detail.plot
            this.tags = detail.tags
            this.actors = detail.actors.map { actorName -> ActorData(Actor(actorName)) }
            this.recommendations = recommendations
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val sources = fetchEpisodeSources(data) ?: return false
        var emitted = false
        for (server in sources.servers) {
            val ok = runCatching {
                when {
                    PelisPopExtractors.isTrackingPlayer(server) -> {
                        PelisPopExtractors.extractTracking(server) { link -> callback(link) }
                    }

                    PelisPopExtractors.isDood(server) -> {
                        PelisPopExtractors.extractDood(server, sources.playerUrl) { link -> callback(link) } ||
                            PelisPopExtractors.extractBuiltIn(
                                server,
                                sources.playerUrl,
                                subtitleCallback
                            ) { link -> callback(link) }
                    }

                    else -> {
                        PelisPopExtractors.extractBuiltIn(
                            server,
                            sources.playerUrl,
                            subtitleCallback
                        ) { link -> callback(link) }
                    }
                }
            }.getOrElse { error ->
                println("PelisPop: no se pudo extraer ${server.server}: ${error.message}")
                false
            }
            if (ok) emitted = true
        }
        return emitted
    }

    /** Resolves episode API -> player iframe -> decrypted list of servers. */
    private suspend fun fetchEpisodeSources(dataUrl: String): EpisodeSources? {
        val episodeApiUrl = PelisPopParsers.absoluteUrl(mainUrl, dataUrl)
        val uri = runCatching { URI(episodeApiUrl) }.getOrNull() ?: return null
        val parts = uri.path.orEmpty().trim('/').split('/').filter { it.isNotEmpty() }
        val index = parts.indexOf("episodio")
        if (index < 0) return null
        val type = parts.getOrNull(index + 1)?.lowercase() ?: return null
        val slug = parts.getOrNull(index + 2) ?: return null
        if (type != "serie" && type != "anime") return null

        val seriesUrl = "$mainUrl/$type/$slug"
        val fragmentResponse = app.get(
            episodeApiUrl,
            headers = mapOf("Accept" to "application/json"),
            referer = seriesUrl
        )
        val root = runCatching { MAPPER.readTree(fragmentResponse.text) }.getOrNull() ?: return null
        if (!root.path("success").asBoolean(false)) return null

        val iframe = PelisPopParsers.parseEpisodeIframe(root.path("html").asText("")) ?: return null
        val playerUrl = PelisPopParsers.absoluteUrl(mainUrl, iframe)
        val playerHtml = app.get(playerUrl, referer = seriesUrl).text
        val servers = PelisPopParsers.parsePlayer(playerHtml)
        if (servers.isEmpty()) return null
        return EpisodeSources(playerUrl, servers)
    }

    private fun CardItem.toSearchResponse(): SearchResponse {
        val card = this
        return if (card.isAnime) {
            newAnimeSearchResponse(card.displayName, card.url) {
                this.posterUrl = card.posterUrl
            }
        } else {
            newTvSeriesSearchResponse(card.displayName, card.url) {
                this.posterUrl = card.posterUrl
            }
        }
    }

    private fun appendQuery(url: String, query: String): String {
        val separator = if (url.contains("?")) "&" else "?"
        return "$url$separator$query"
    }

    companion object {
        private val MAPPER = ObjectMapper()
    }
}
