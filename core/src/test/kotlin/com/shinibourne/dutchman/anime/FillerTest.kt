package com.shinibourne.dutchman.anime

import com.shinibourne.dutchman.data.anime.FillerStore
import com.shinibourne.dutchman.data.anime.HttpResult
import com.shinibourne.dutchman.data.playback.EpisodeGuide
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.IOException
import java.nio.file.Files

class FillerTest {
    private val folder = Files.createTempDirectory("filler").toFile()

    @After fun clean() {
        folder.deleteRecursively()
    }

    private fun page(hasNext: Boolean, vararg episodes: Pair<Int, Boolean>) = HttpResult(
        200,
        """{"pagination":{"last_visible_page":2,"has_next_page":$hasNext},"data":[""" +
            episodes.joinToString(",") { (n, filler) -> """{"mal_id":$n,"title":"T","filler":$filler,"recap":false}""" } + "]}"
    )

    @Test fun readsEveryPageOnceAndKeepsIt() = runTest {
        val asked = mutableListOf<String>()
        var time = System.currentTimeMillis()
        var online = true
        val store = FillerStore(folder, get = {
            asked += it.substringAfterLast('/')
            if (!online) throw IOException("offline")
            if (it.endsWith("page=1")) page(true, 1 to false, 26 to true) else page(false, 101 to true, 102 to false)
        }, now = { time }, sleep = {})
        assertEquals(setOf(26, 101), store.of(20, airing = false))
        assertEquals(setOf(26, 101), store.of(20, airing = false))
        assertEquals(listOf("episodes?page=1", "episodes?page=2"), asked)
        // Too old, and no answer: the old list is better than none.
        time += 90L * 24 * 60 * 60 * 1000
        online = false
        assertEquals(setOf(26, 101), store.of(20, airing = false))
        assertEquals(emptySet<Int>(), store.of(21, airing = false))
    }

    @Test fun waitsWhenAskedTo() = runTest {
        val waits = mutableListOf<Long>()
        val answers = ArrayDeque(listOf(HttpResult(429, "", 3), HttpResult(504, ""), page(false, 5 to true)))
        assertEquals(setOf(5), FillerStore(folder, { answers.removeFirst() }, sleep = { waits += it }).of(1, airing = true))
        assertEquals(listOf(3000L, 2000L), waits)
    }

    @Test fun nextPassesOverFiller() {
        val guide = EpisodeGuide.Anime(220, skip = (136..219).toSet() + 26)
        assertEquals(27, guide.after(null, 25)?.episode)
        assertEquals(220, guide.after(null, 135)?.episode)
        assertEquals(29, guide.after(null, 28)?.episode)
        assertNull(EpisodeGuide.Anime(219, skip = (136..219).toSet()).after(null, 135))
    }
}
