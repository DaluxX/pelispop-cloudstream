package com.pelispop

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsersTest {

    private fun fixture(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("fixtures/$name")
            ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
            ?: error("Missing fixture $name")

    @Test
    fun homePageLatestEpisodesAreParsedWithEpisodeLabels() {
        val items = PelisPopParsers.parseLatestEpisodes(fixture("home.html"))
        assertTrue(items.isNotEmpty())
        val first = items.first()
        assertEquals("Black Clover", first.name)
        assertEquals("T2 E10", first.episodeLabel)
        assertEquals("Black Clover (T2 E10)", first.displayName)
        assertEquals("anime", first.type)
        assertTrue(first.isAnime)
        assertEquals("https://pelispop.mov/anime/black-clover", first.url)
        assertNotNull(first.posterUrl)
        assertTrue(first.posterUrl!!.startsWith("https://image.tmdb.org/"))
        assertTrue(items.all { it.url.startsWith("https://pelispop.mov/serie/") || it.url.startsWith("https://pelispop.mov/anime/") })
    }

    @Test
    fun listingFiltersMoviesOutAndDetectsNextPage() {
        val page = PelisPopParsers.parseCardPage(fixture("listing.html"))
        assertEquals(4, page.totalCards) // 3 series + 1 movie
        assertEquals(3, page.items.size)
        assertTrue(page.hasNext)
        val first = page.items.first()
        assertEquals("Amor en el laboratorio", first.name)
        assertEquals("serie", first.type)
        assertEquals("https://pelispop.mov/serie/amor-en-el-laboratorio-H7Eug6", first.url)
        assertNull(first.episodeLabel)
        assertTrue(page.items.none { it.url.contains("/pelicula/") })
    }

    @Test
    fun searchKeepsOnlySeriesAndAnime() {
        val page = PelisPopParsers.parseCardPage(fixture("search.html"))
        assertEquals(10, page.totalCards)
        assertTrue(page.items.isNotEmpty())
        assertTrue(page.items.size < page.totalCards) // movies were filtered out
        assertTrue(page.items.all { it.type == "serie" || it.type == "anime" })
        assertTrue(page.items.any { it.type == "anime" })
        assertTrue(page.items.any { it.type == "serie" })
        assertFalse(page.hasNext)
        assertTrue(page.items.last().name.isNotBlank())
    }

    @Test
    fun detailParsesMetadataAndAllEpisodes() {
        val html = fixture("detail.html")
        val pageUrl = "https://pelispop.mov/serie/amor-en-el-laboratorio-H7Eug6"
        val detail = PelisPopParsers.parseSeriesDetail(html, pageUrl)
        assertNotNull(detail)
        detail!!
        assertEquals("serie", detail.type)
        assertEquals("amor-en-el-laboratorio-H7Eug6", detail.slug)
        assertEquals("Amor en el laboratorio", detail.title)
        assertEquals(2025, detail.year)
        assertNotNull(detail.posterUrl)
        assertTrue(detail.posterUrl!!.contains("image.tmdb.org"))
        assertTrue(detail.plot!!.contains("investigadora de papas"))
        assertEquals(listOf("Comedia", "Drama", "Dorama"), detail.tags)
        assertTrue(detail.actors.isNotEmpty())
        assertTrue(detail.actors.none { it == "???" })

        assertEquals(12, detail.episodes.size)
        assertEquals(EpisodeItem(1, 1, "Ese cabronazo de Wonhan"), detail.episodes.first())
        assertEquals(EpisodeItem(1, 2, "El director sexi"), detail.episodes[1])
        assertEquals(EpisodeItem(1, 12, "Episodio 12"), detail.episodes.last())
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12), detail.episodes.map { it.episode })

        assertTrue(detail.recommendations.isNotEmpty())
        assertTrue(detail.recommendations.all { it.url.startsWith("https://pelispop.mov/") })
        assertTrue(detail.recommendations.none { it.url.contains("/pelicula/") })
    }

    @Test
    fun movieDetailPageIsNotSupported() {
        val html = fixture("detail.html").replace("data-type=\"serie\"", "data-type=\"pelicula\"")
        assertNull(PelisPopParsers.parseSeriesDetail(html, "https://pelispop.mov/pelicula/algo"))
    }

    @Test
    fun episodeApiFragmentExposesIframeUrl() {
        val json = ObjectMapper().readTree(fixture("episode.json"))
        assertTrue(json.path("success").asBoolean())
        val html = json.path("html").asText()
        val iframe = PelisPopParsers.parseEpisodeIframe(html)
        assertEquals("/vidurl/tt35665377-1x01/", iframe)
        assertEquals(
            "https://pelispop.mov/vidurl/tt35665377-1x01/",
            PelisPopParsers.absoluteUrl("https://pelispop.mov", iframe!!)
        )
        assertNull(PelisPopParsers.parseEpisodeIframe("<div>sin reproductor</div>"))
    }

    @Test
    fun playerPageDecryptsEveryServer() {
        val servers = PelisPopParsers.parsePlayer(fixture("player.html"))
        assertEquals(4, servers.size)
        assertTrue(servers.all { it.language == "LAT" && it.languageLabel == "Latino" })

        val byName = servers.associateBy { it.server }
        assertEquals("https://vidhigh-player.com/J91UeFy7gPc", byName["vidhigh"]?.url)
        assertEquals("https://vide0.net/e/0u34374kavn0", byName["doodstream"]?.url)
        assertEquals("https://voe.sx/e/2mbt706p9kyj", byName["voe"]?.url)
        assertEquals("https://filesunny-play.com/antu", byName["filesunny"]?.url)
    }

    @Test
    fun playerWithoutChallengeReturnsNoServers() {
        assertTrue(PelisPopParsers.parsePlayer("<html><body>nothing</body></html>").isEmpty())
    }

    @Test
    fun urlHelpers() {
        assertEquals("serie", PelisPopParsers.seriesTypeFromUrl("https://pelispop.mov/serie/dexter"))
        assertEquals("anime", PelisPopParsers.seriesTypeFromUrl("https://pelispop.mov/anime/black-clover#s2-e10"))
        assertNull(PelisPopParsers.seriesTypeFromUrl("https://pelispop.mov/pelicula/goodbye-honey-SZIDU4"))
        assertEquals(
            "https://pelispop.mov/vidurl/tt35665377-1x01/",
            PelisPopParsers.absoluteUrl("https://pelispop.mov/", "/vidurl/tt35665377-1x01/")
        )
        assertEquals("https://cdn.example.com/e/abc", PelisPopParsers.absoluteUrl("https://pelispop.mov", "https://cdn.example.com/e/abc"))
        assertEquals("https://other.example.com/e/abc", PelisPopParsers.absoluteUrl("https://pelispop.mov", "//other.example.com/e/abc"))
    }

    @Test
    fun languageLabels() {
        assertEquals("Latino", PelisPopParsers.languageLabel("LAT"))
        assertEquals("Castellano", PelisPopParsers.languageLabel("esp"))
        assertEquals("Subtítulos", PelisPopParsers.languageLabel("SUB"))
        assertEquals("Subtítulos", PelisPopParsers.languageLabel("VOSE"))
    }

    @Test
    fun trackingSourcePrefersTheFullMasterPlaylist() {
        val mapper = ObjectMapper()
        val fileSunny = mapper.readTree(
            """{"tiktok":"https://filesunny-play.com/e/1/play-tt/master.txt","tiktok_alt":"https://filesunny-play.com/api/pl/1/master.txt","hls":"https://cdn.example/play/master.txt","direct":"https://cdn.example/file.mp4"}"""
        )
        assertEquals(
            "hls" to "https://cdn.example/play/master.txt",
            PelisPopExtractors.chooseTrackingSource(fileSunny)
        )
        val vidHigh = mapper.readTree("""{"hls":"https://cdn.example/play/master.txt"}""")
        assertEquals("hls" to "https://cdn.example/play/master.txt", PelisPopExtractors.chooseTrackingSource(vidHigh))
        val mirrorOnly = mapper.readTree("""{"tiktok":"https://filesunny-play.com/e/1/play-tt/master.txt"}""")
        assertEquals(
            "tiktok" to "https://filesunny-play.com/e/1/play-tt/master.txt",
            PelisPopExtractors.chooseTrackingSource(mirrorOnly)
        )
        val directOnly = mapper.readTree("""{"direct":"https://cdn.example/video.mp4"}""")
        assertEquals("direct" to "https://cdn.example/video.mp4", PelisPopExtractors.chooseTrackingSource(directOnly))
        assertNull(PelisPopExtractors.chooseTrackingSource(mapper.readTree("{}")))
    }

    @Test
    fun serverClassification() {
        fun server(name: String, url: String) = EmbedServer(name, "LAT", "Latino", url)

        assertTrue(PelisPopExtractors.isTrackingPlayer(server("vidhigh", "https://vidhigh-embed.com/abc")))
        assertTrue(PelisPopExtractors.isTrackingPlayer(server("filesunny", "https://filesunny-play.com/abc")))
        assertTrue(PelisPopExtractors.isDood(server("doodstream", "https://vide0.net/e/abc")))
        assertTrue(PelisPopExtractors.isDood(server("vip", "https://playmogo.com/e/abc")))
        assertFalse(PelisPopExtractors.isTrackingPlayer(server("voe", "https://voe.sx/e/abc")))
        assertFalse(PelisPopExtractors.isDood(server("voe", "https://voe.sx/e/abc")))
    }
}
