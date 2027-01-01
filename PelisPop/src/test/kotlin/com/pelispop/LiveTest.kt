package com.pelispop

import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in end-to-end test against the live site. It is skipped unless the
 * environment variable PELISPOP_LIVE_TEST=1 is set, so CI/normal test runs
 * never depend on pelispop.mov being online.
 */
class LiveTest {
    private fun liveEnabled(): Boolean = System.getenv("PELISPOP_LIVE_TEST") == "1"

    @Test
    fun fullFlowFromMainPageToPlayableLinks() = runBlocking {
        assumeTrue(liveEnabled())
        val provider = PelisPopProvider()

        // 1. Home rows
        for (tab in provider.mainPage) {
            val page = provider.getMainPage(1, MainPageRequest(tab.name, tab.data, tab.horizontalImages))
            assertNotNull("Main page tab ${tab.name} returned null", page)
            val first = page!!.items.firstOrNull()
            println("MAINPAGE [${tab.name}] sections=${page.items.size} first=${page.items.firstOrNull()?.list?.size} names=${page.items.firstOrNull()?.list?.take(3)?.map { it.name }} hasNext=${page.hasNext}")
            assertTrue("Main page tab ${tab.name} is empty", first != null && first.list.isNotEmpty())
        }

        // 2. Search
        val search = provider.search("amor")
        assertFalse("Search returned no results", search.isNullOrEmpty())
        println("SEARCH results=${search!!.size} first=${search.take(5).map { "${it.name} [${it.type}] ${it.url}" }}")
        assertTrue(search.all { it.type == TvType.TvSeries || it.type == TvType.Anime })

        // 3. Load the first series result
        val series = search.first()
        val loaded = provider.load(series.url)
        assertNotNull("load() returned null for ${series.url}", loaded)
        println("LOAD name=${loaded!!.name} type=${loaded.type} year=${loaded.year} tags=${loaded.tags} actors=${loaded.actors?.size} plot=${loaded.plot?.take(80)} poster=${loaded.posterUrl}")
        assertFalse("No recommendations parsed", loaded.recommendations.isNullOrEmpty())
        val seriesLoaded = loaded as com.lagradost.cloudstream3.TvSeriesLoadResponse
        assertTrue("No episodes found", seriesLoaded.episodes.isNotEmpty())
        println("EPISODES count=${seriesLoaded.episodes.size} first=${seriesLoaded.episodes.first().name} S${seriesLoaded.episodes.first().season}E${seriesLoaded.episodes.first().episode} data=${seriesLoaded.episodes.first().data}")

        // 4. Resolve links for the first episode (all servers/languages)
        val subtitles = ArrayList<SubtitleFile>()
        val links = ArrayList<ExtractorLink>()
        val episode = seriesLoaded.episodes.first()
        val started = System.currentTimeMillis()
        val ok = provider.loadLinks(episode.data, false, { subtitles.add(it) }, { links.add(it) })
        val elapsed = System.currentTimeMillis() - started
        println("LINKS ok=$ok count=${links.size} subtitles=${subtitles.size} elapsedMs=$elapsed")
        for (link in links) {
            println("  LINK source=${link.source} name=${link.name} quality=${link.quality} type=${link.type} referer=${link.referer} url=${link.url}")
        }
        assertTrue("loadLinks returned no links", links.isNotEmpty())
        val servers = links.map { it.source }.toSet()
        println("SERVERS WITH LINKS: $servers")
        // Note: the server list is dynamic (sometimes DoodStream is present, sometimes only
        // VidHigh/FileSunny/Voe), so only the self-hosted players are asserted here.
        assertTrue(servers.any { it.contains("VidHigh") })
        assertTrue(servers.any { it.contains("FileSunny") })
    }

    @Test
    fun animeWithMultipleLanguagesProducesLabeledLinks() = runBlocking {
        assumeTrue(liveEnabled())
        val provider = PelisPopProvider()
        val loaded = provider.load("https://pelispop.mov/anime/black-clover")
        assertNotNull(loaded)
        assertEquals(TvType.Anime, loaded!!.type)
        val series = loaded as com.lagradost.cloudstream3.TvSeriesLoadResponse
        assertTrue("Anime should expose many episodes", series.episodes.size > 100)
        val episode = series.episodes.firstOrNull { it.season == 2 && it.episode == 10 } ?: series.episodes.last()
        println("ANIME name=${series.name} type=${series.type} episodes=${series.episodes.size} testing S${episode.season}E${episode.episode} title=${episode.name}")

        val links = ArrayList<ExtractorLink>()
        val ok = provider.loadLinks(episode.data, false, {}, { links.add(it) })
        println("ANIME LINKS ok=$ok count=${links.size} sources=${links.map { it.source }.distinct()}")
        assertTrue(ok)
        assertTrue(links.any { it.source.contains("Latino") })
        assertTrue(links.any { it.source.contains("Subtítulos") })
    }
}
