package com.shinibourne.dutchman.scraper

import com.shinibourne.dutchman.data.scraper.ApibayApi
import com.shinibourne.dutchman.data.scraper.ApibayItem
import com.shinibourne.dutchman.data.scraper.ApibayParser
import com.shinibourne.dutchman.data.scraper.ApibayScraper
import com.shinibourne.dutchman.data.scraper.MediaQuery
import kotlinx.coroutines.runBlocking
import com.shinibourne.dutchman.data.scraper.ScraperText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApibayScraperTest {

    private val movieQuery = MediaQuery("tt0137523", "Fight Club", 1999)
    private val tvQuery = MediaQuery("tt0903747", "Breaking Bad", 2008, season = 1, episode = 1)

    @Test
    fun parsesMovieSample_byImdbIdOrTitleAndYear() {
        val out = ApibayParser.parse(ScraperTestUtil.apibay("apibay_movie_sample.json"), movieQuery)
        assertEquals(4, out.size)
        val first = out[0]
        assertEquals("a086ce4afabbd8ab949662e30134a49e22d1f0c7", first.infoHash)
        assertEquals("1080p", first.quality)
        assertEquals(704, first.seeders)
        assertEquals(1988049978L, first.sizeBytes)
        assertEquals("apibay", first.source)
        assertEquals("2160p", out[1].quality)
    }

    @Test
    fun movieWithOtherImdbIdOrWrongYearIsRejected() {
        assertTrue(ApibayParser.parse(ScraperTestUtil.apibay("apibay_movie_sample.json"),
            MediaQuery("tt9999999", "Fight Club", 1999)).none { it.label.contains("YIFY") })
        // rows without imdb id fall back to title + year
        assertTrue(ApibayParser.parse(ScraperTestUtil.apibay("apibay_movie_sample.json"),
            MediaQuery("tt0137523", "Fight Club", 2005)).none { it.label.contains("Ralphy") })
    }

    @Test
    fun parsesTvSample_matchingSxxEyyAndTitle() {
        val out = ApibayParser.parse(ScraperTestUtil.apibay("apibay_tv_sample.json"), tvQuery)
        assertEquals(3, out.size) // "The Bad Guys Breaking In" is excluded
        assertEquals(listOf("1080p", "720p", "2160p"), out.map { it.quality })
        assertEquals(53, out[0].seeders)
        val wrongEpisode = ApibayParser.parse(ScraperTestUtil.apibay("apibay_tv_sample.json"),
            tvQuery.copy(episode = 2))
        assertTrue(wrongEpisode.isEmpty())
    }

    @Test
    fun noResultsSentinelYieldsNothing() {
        assertTrue(ApibayParser.parse(ScraperTestUtil.apibay("apibay_no_results.json"), movieQuery).isEmpty())
    }

    @Test
    fun movieFallsBackToTitleSearchWhenImdbLookupIsEmpty() = runBlocking {
        val urls = mutableListOf<String>()
        val api = object : ApibayApi {
            override suspend fun search(url: String): List<ApibayItem> {
                urls += url
                return ScraperTestUtil.apibay(
                    if (url.contains("q=tt0137523")) "apibay_no_results.json" else "apibay_movie_sample.json"
                )
            }
        }
        val out = ApibayScraper(api, "https://apibay.test").search(movieQuery)
        assertEquals(4, out.size)
        assertEquals("https://apibay.test/q.php?q=tt0137523", urls[0])
        assertEquals("https://apibay.test/q.php?q=Fight+Club+1999&cat=200", urls[1])
    }

    @Test
    fun tvQueryUsesTitleAndEpisodeTag() = runBlocking {
        val api = object : ApibayApi {
            override suspend fun search(url: String): List<ApibayItem> {
                lastUrl = url
                return ScraperTestUtil.apibay("apibay_tv_sample.json")
            }
        }
        ApibayScraper(api, "https://apibay.test").search(tvQuery)
        assertEquals("https://apibay.test/q.php?q=Breaking+Bad+S01E01&cat=200", lastUrl)
    }

    private var lastUrl = ""

    private fun item(name: String) = ApibayItem(
        id = "1", name = name, infoHash = "a".repeat(40), seeders = "5", size = "1000"
    )

    private fun matches(name: String, title: String, s: Int, e: Int) =
        ApibayParser.parse(listOf(item(name)), MediaQuery("tt1", title, null, season = s, episode = e)).isNotEmpty()

    @Test
    fun looserTvTitleMatching() {
        assertTrue(matches("Doctor.Who.2005.S10E05.1080p", "Doctor Who (2005)", 10, 5))
        assertTrue(matches("Doctor.Who.S10E05", "Doctor Who (2005)", 10, 5))
        assertTrue(matches("Marvels.Daredevil.S01E01", "Marvel's Daredevil", 1, 1))
        assertTrue(matches("Daredevil.S01E01", "Marvel's Daredevil", 1, 1))
        assertTrue(matches("Law.and.Order.S01E01", "Law & Order", 1, 1))
        assertTrue(matches("The.Simpsons.10x05", "The Simpsons", 10, 5))
        assertFalse(matches("Doctor.Who.S10E06", "Doctor Who (2005)", 10, 5))
        assertFalse(matches("Doctor.Foster.S01E05", "Doctor Who", 1, 5))
    }

    @Test
    fun titleKeysVariants() {
        assertTrue("doctor who" in ScraperText.titleKeys("Doctor Who (2005)"))
        assertTrue("marvels daredevil" in ScraperText.titleKeys("Marvel's Daredevil"))
        assertTrue("daredevil" in ScraperText.titleKeys("Marvel's Daredevil"))
        assertTrue("law and order" in ScraperText.titleKeys("Law & Order"))
        assertTrue("simpsons" in ScraperText.titleKeys("The Simpsons"))
        // single-word remainder is not kept as a possessive-prefix key
        assertFalse("x" in ScraperText.titleKeys("Bob's X"))
    }

    @Test
    fun tvSearchTextDropsYear() = runBlocking {
        val api = object : ApibayApi {
            override suspend fun search(url: String): List<ApibayItem> { lastUrl = url; return emptyList() }
        }
        ApibayScraper(api, "https://apibay.test")
            .search(MediaQuery("tt0436992", "Doctor Who (2005)", 2005, season = 10, episode = 5))
        assertEquals("https://apibay.test/q.php?q=Doctor+Who+S10E05&cat=200", lastUrl)
    }
}
