package com.shinibourne.dutchman.anime

import com.shinibourne.dutchman.data.anime.AniListParser
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.anime.AnimeNameParser
import com.shinibourne.dutchman.data.anime.AnimeOptions
import com.shinibourne.dutchman.data.anime.AnimeQuery
import com.shinibourne.dutchman.data.anime.HttpResult
import com.shinibourne.dutchman.data.anime.NekoBtSource
import com.shinibourne.dutchman.data.anime.SourceUnavailableException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class NekoBtTest {
    private val frieren = AnimeMedia(
        id = 154587, english = "Frieren: Beyond Journey's End", romaji = "Sousou no Frieren", format = "TV"
    )

    private val pack = "[BlackRabbit] Frieren - Beyond Journey's End (2023) - S01 v2 [Bluray-1080p][Opus 2.0]" +
        "[Dual Audio][AV1] {Tags:L2;V12;C3;A=ja,en;F=en;}"

    private fun item(title: String, hashDigit: Char, anilistId: Int? = null): String {
        val hash = hashDigit.toString().repeat(40)
        val magnet = "magnet:?xt=urn:btih:$hash&amp;tr=https%3A%2F%2Ftracker.nekobt.to%2Fannounce"
        return "<item><title>$title</title><size>1000</size><link>$magnet</link>" +
            "<torznab:attr name=\"seeders\" value=\"7\"/><torznab:attr name=\"infohash\" value=\"$hash\"/>" +
            (anilistId?.let { "<torznab:attr name=\"anilistid\" value=\"$it\"/>" } ?: "") + "</item>"
    }

    private fun feed(vararg items: String) =
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?><rss version=\"2.0\" " +
            "xmlns:torznab=\"http://torznab.com/schemas/2015/feed\"><channel>${items.joinToString("")}</channel></rss>"

    @Test fun seasonPackTagsTrackersAndDedupe() = runTest {
        val queries = mutableListOf<String>()
        val source = NekoBtSource { url ->
            synchronized(queries) { queries += URLDecoder.decode(url.substringAfter("&q="), "UTF-8") }
            HttpResult(200, feed(item(pack, 'a', 154587)))
        }
        val option = source.search(AnimeQuery(frieren, 5, null)).single()
        assertEquals(
            setOf(
                "Frieren: Beyond Journey's End 05", "Sousou no Frieren 05",
                "Frieren: Beyond Journey's End", "Sousou no Frieren"
            ),
            queries.toSet()
        )
        assertTrue("Tags" !in option.label)
        assertEquals(listOf("https://tracker.nekobt.to/announce"), option.trackers)
        assertEquals(7, option.seeders)
        assertEquals(1, option.extraChips.count { it == AnimeOptions.DUAL_AUDIO_CHIP })
        assertTrue(NekoBtSource.ENGLISH_SUBS_CHIP in option.extraChips)
    }

    @Test fun idDecidesTheShowAndEpisodeIsStillChecked() = runTest {
        val xml = feed(
            item("[G] Some Other Spelling - 05", 'a', 154587),
            item("[G] Some Other Spelling - 06", 'b', 154587),
            item("[G] Sousou no Frieren - 05", 'c', 999),
            item("[G] Sousou no Frieren - 05", 'd'),
            item("[G] Another Show - 05", 'e')
        )
        val found = NekoBtSource { HttpResult(200, xml) }.search(AnimeQuery(frieren, 5, null))
        assertEquals(listOf("a".repeat(40), "d".repeat(40)), found.map { it.infoHash })
    }

    @Test fun seasonRevisionIsNotPartOfTheTitle() {
        val release = AnimeNameParser.parse(pack.substringBefore(" {Tags"))
        assertEquals("Frieren - Beyond Journey's End", release.title)
        assertEquals(1, release.season)
        assertTrue(release.isBatch)
    }

    @Test fun blockedOrHtmlIsUnavailable() = runTest {
        val answers = listOf(
            HttpResult(401, ""), HttpResult(403, ""), HttpResult(429, ""),
            HttpResult(200, "<!DOCTYPE html><html></html>")
        )
        for (answer in answers) {
            val failure = runCatching { NekoBtSource { answer }.search(AnimeQuery(frieren, 5, null)) }.exceptionOrNull()
            assertTrue(failure is SourceUnavailableException)
        }
    }

    @Test fun aniListStartDate() {
        val anime = AniListParser.detail("""{"data":{"Media":{"id":1,"startDate":{"year":2027,"month":1,"day":null}}}}""")
        assertEquals("2027-01-01", anime.startDate)
    }
}
