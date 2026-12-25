package com.shinibourne.dutchman.scraper

import com.shinibourne.dutchman.data.scraper.EztvApi
import com.shinibourne.dutchman.data.scraper.EztvItem
import com.shinibourne.dutchman.data.scraper.EztvParser
import com.shinibourne.dutchman.data.scraper.EztvResponse
import com.shinibourne.dutchman.data.scraper.EztvScraper
import com.shinibourne.dutchman.data.scraper.MediaQuery
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EztvScraperTest {

    private val query = MediaQuery("tt0903747", "Breaking Bad", 2008, season = 2, episode = 2)

    @Test
    fun parsesSampleAndFiltersBySeasonAndEpisode() {
        val resp = ScraperTestUtil.eztv("eztv_sample.json")
        assertEquals(77, resp.torrentsCount)
        val out = EztvParser.parse(resp.torrents, query)
        assertEquals(1, out.size)
        val o = out[0]
        assertEquals("1697fa425af41580da18a07b3dd0bc6b589c51a0", o.infoHash)
        assertEquals("480p", o.quality)
        assertEquals(924303336L, o.sizeBytes)
        assertEquals("EZTV", o.source)
        assertEquals(7, o.trackers.size)
        assertEquals("udp://tracker.opentrackr.org:1337/announce", o.trackers[0])
        assertTrue(EztvParser.parse(resp.torrents, query.copy(season = 3)).isEmpty())
    }

    @Test
    fun requestsDigitsOnlyImdbIdAndSkipsMovies() = runBlocking {
        val urls = mutableListOf<String>()
        val api = object : EztvApi {
            override suspend fun getTorrents(url: String): EztvResponse {
                urls += url
                return ScraperTestUtil.eztv("eztv_sample.json").copy(torrentsCount = 2)
            }
        }
        val scraper = EztvScraper(api, "https://eztv.test")
        assertEquals(1, scraper.search(query).size)
        assertEquals(listOf("https://eztv.test/api/get-torrents?imdb_id=0903747&limit=100&page=1"), urls)
        assertTrue(scraper.search(MediaQuery("tt0137523", "Fight Club", 1999)).isEmpty())
        assertEquals(1, urls.size)
    }

    private fun item(season: Int, episode: Int, n: Int) = EztvItem(
        hash = "%040x".format(season * 10000 + episode * 100 + n),
        filename = "Show.S%02dE%02d.720p.mkv".format(season, episode),
        season = season.toString(), episode = episode.toString(), seeds = 5, sizeBytes = "1000"
    )

    /** Newest-first fake feed: [pages] pages of 100 rows; season [seasonOf] gives each page's season. */
    private fun fakeApi(pages: Int, seasonOf: (Int) -> Int, extra: Map<Int, List<EztvItem>> = emptyMap(), requested: MutableList<Int>) =
        object : EztvApi {
            override suspend fun getTorrents(url: String): EztvResponse {
                val page = Regex("page=(\\d+)").find(url)!!.groupValues[1].toInt()
                requested += page
                val rows = (1..100).map { item(seasonOf(page), 100 - it + 1, page * 1000 + it) }.toMutableList()
                rows += extra[page].orEmpty()
                return EztvResponse(torrentsCount = pages * 100 + extra.values.sumOf { it.size }, torrents = rows)
            }
        }

    @Test
    fun findsTargetOnPage4Of6AndStopsByPage5() = runBlocking {
        val requested = mutableListOf<Int>()
        // pages 1-3: season 10+, page 4: season 9, pages 5-6: season 8
        val api = fakeApi(6, { p -> if (p <= 3) 10 else if (p == 4) 9 else 8 }, requested = requested)
        val out = EztvScraper(api, "https://eztv.test").search(
            MediaQuery("tt0000001", "Show", 2000, season = 9, episode = 11)
        )
        assertTrue(out.isNotEmpty())
        assertTrue(requested.maxOrNull()!! <= 5)
    }

    @Test
    fun targetOlderThanEverythingStopsOnceSeasonsDropBelow() = runBlocking {
        val requested = mutableListOf<Int>()
        // page 1: season 5, page 2: season 4, page 3: season 3 (target is season 4 -> but 'older than everything' = season 1 query)
        val api = fakeApi(10, { p -> if (p == 1) 5 else if (p == 2) 4 else 3 }, requested = requested)
        val out = EztvScraper(api, "https://eztv.test").search(
            MediaQuery("tt0000001", "Show", 2000, season = 4, episode = 150)
        )
        assertTrue(out.isEmpty())
        assertEquals(listOf(1, 2, 3), requested) // page 3 is entirely season 3 < 4 -> stop
    }

    @Test
    fun timeoutReturnsCollectedSoFar() = runBlocking {
        val api = object : EztvApi {
            override suspend fun getTorrents(url: String): EztvResponse {
                if (url.endsWith("page=2")) kotlinx.coroutines.delay(10_000)
                return EztvResponse(1000, (1..100).map { item(3, 100 - it + 1, it) })
            }
        }
        val out = EztvScraper(api, "https://eztv.test", deadlineMs = 200).search(
            MediaQuery("tt0000001", "Show", 2000, season = 3, episode = 5)
        )
        assertEquals(1, out.size)
    }

    @Test
    fun farBehindStopsAfterPageOne() = runBlocking {
        val requested = mutableListOf<Int>()
        val api = fakeApi(6, { p -> 37 - p + 1 }, requested = requested)
        val out = EztvScraper(api, "https://eztv.test").search(
            MediaQuery("tt0000001", "Show", 2000, season = 20, episode = 5)
        )
        assertTrue(out.isEmpty())
        assertEquals(listOf(1), requested)
    }

    @Test
    fun targetOnPageOneIsFoundWithoutMorePages() = runBlocking {
        val requested = mutableListOf<Int>()
        // page 1: seasons 37..35 (target S36 present), more pages exist
        val api = object : EztvApi {
            override suspend fun getTorrents(url: String): EztvResponse {
                requested += Regex("page=(\\d+)").find(url)!!.groupValues[1].toInt()
                val rows = (37 downTo 35).flatMap { s -> (1..3).map { item(s, 10 - it, s * 10 + it) } }
                return EztvResponse(1000, rows)
            }
        }
        val out = EztvScraper(api, "https://eztv.test").search(
            MediaQuery("tt0000001", "Show", 2000, season = 36, episode = 8)
        )
        assertEquals(1, out.size)
        assertEquals(listOf(1), requested)
    }
}
