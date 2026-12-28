package com.shinibourne.dutchman.anime

import com.shinibourne.dutchman.data.anime.AniListParser
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.anime.AnimeStreamingEpisode
import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.presentation.state.AnimeAction
import com.shinibourne.dutchman.presentation.state.AnimeDetails
import com.shinibourne.dutchman.presentation.state.AnimeEpisodeInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnimeDetailsTest {
    private val show = AnimeMedia(1, "Show", null, format = "TV", episodes = 25, startDate = "2013-04-07",
        genres = listOf("Action", "Drama"))
    private val saved = ResumeEntry(754_000L, 1_440_000L, "hash", null)

    private fun history(episode: Int, position: Long, duration: Long = -1L) =
        HistoryEntry(LibraryKind.ANIME, 1, "Show", null, null, episode, position, duration, 0L)

    @Test fun descriptionCleanup() {
        assertEquals("A bold tale.\nNext line", AniListParser.stripHtml("A <b>bold</b> <i>tale</i>.<BR />\nNext line"))
        assertEquals("One\n\nTwo", AniListParser.stripHtml("One<br>\n<br>\n<br>\nTwo"))
        assertEquals("It’s “here” — A&B <x>", AniListParser.stripHtml("It&#8217;s &#x201C;here&rdquo; &mdash; A&amp;B &lt;x&gt;"))
        assertEquals("&lt; &unknown; & co", AniListParser.stripHtml("&amp;lt; &unknown; & co"))
        assertEquals("", AniListParser.stripHtml(null))
    }

    @Test fun metaLine() {
        assertEquals("2013 · 25 eps · TV · Action", AnimeDetails.meta(show))
        assertEquals("25 eps · TV · Action", AnimeDetails.meta(show.copy(startDate = null)))
        assertEquals("2013 · 25 eps · Action", AnimeDetails.meta(show.copy(format = null)))
        assertEquals("2013 · Movie · Action", AnimeDetails.meta(show.copy(format = "MOVIE", episodes = 1)))
        assertEquals("", AnimeDetails.meta(AnimeMedia(2, "x", null)))
    }

    @Test fun buttonPriority() {
        val resumes = mapOf<Int?, ResumeEntry>(3 to saved, 2 to saved)
        assertEquals("Play Episode 5", AnimeDetails.action(show, history(5, 0L), resumes).label)
        assertEquals("Resume Episode 3 · 12:34", AnimeDetails.action(show, history(3, 754_000L), resumes).label)
        assertEquals("Play Episode 1", AnimeDetails.action(show, null, emptyMap()).label)
        val movie = show.copy(format = "MOVIE", episodes = 1)
        assertEquals("Play", AnimeDetails.action(movie, null, emptyMap()).label)
        assertEquals("Resume 12:34", AnimeDetails.action(movie, null, mapOf(null to saved)).label)
        val unaired = show.copy(status = "NOT_YET_RELEASED", episodes = null)
        assertEquals(AnimeAction.NotAired, AnimeDetails.action(unaired, null, emptyMap()))
    }

    @Test fun rangesAndWatched() {
        assertEquals(listOf(1..50), AnimeDetails.ranges(50))
        assertEquals(listOf(1..50, 51..60), AnimeDetails.ranges(60))
        assertEquals(emptyList<IntRange>(), AnimeDetails.ranges(0))
        assertEquals(1, AnimeDetails.pageOf(51, 60))
        assertEquals(0, AnimeDetails.pageOf(99, 60))
        assertEquals(4, AnimeDetails.watchedEpisode(history(5, 0L)))
        assertEquals(5, AnimeDetails.watchedEpisode(history(5, 100L, 100L)))
        assertNull(AnimeDetails.watchedEpisode(history(5, 50L, 100L)))
    }

    @Test fun streamingEpisodesAreMatchedByNumber() {
        val byNumber = AnimeDetails.streamingByNumber(
            listOf(
                AnimeStreamingEpisode("Episode 2 - That Day", "b"),
                AnimeStreamingEpisode("Episode 1", "a"),
                AnimeStreamingEpisode("Episode 13.5 - Recap", "c"),
                AnimeStreamingEpisode("Trailer", "d")
            )
        )
        assertEquals(mapOf(1 to AnimeEpisodeInfo(null, "a"), 2 to AnimeEpisodeInfo("That Day", "b")), byNumber)
    }

    @Test fun detailParsesNativeTitleAndStreamingEpisodes() {
        val anime = AniListParser.detail(
            """{"data":{"Media":{"id":1,"title":{"romaji":"R","native":"N"},
            "streamingEpisodes":[{"title":"Episode 1 - A","thumbnail":"t"},{"title":"Episode 2","thumbnail":null}]}}}"""
        )
        assertEquals("N", anime.nativeTitle)
        assertEquals(listOf(AnimeStreamingEpisode("Episode 1 - A", "t")), anime.streamingEpisodes)
    }
}
