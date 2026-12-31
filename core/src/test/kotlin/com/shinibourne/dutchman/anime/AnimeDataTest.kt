package com.shinibourne.dutchman.anime

import com.shinibourne.dutchman.data.anime.AniListClient
import com.shinibourne.dutchman.data.anime.AniListParser
import com.shinibourne.dutchman.data.anime.AnimeIds
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.anime.AnimeOptions
import com.shinibourne.dutchman.data.anime.AnimeQuery
import com.shinibourne.dutchman.data.anime.AnimeSource
import com.shinibourne.dutchman.data.anime.AnimeSourceRegistry
import com.shinibourne.dutchman.data.anime.AnimeToshoParser
import com.shinibourne.dutchman.data.anime.AnimeTrackPolicy
import com.shinibourne.dutchman.data.anime.FribbParser
import com.shinibourne.dutchman.data.anime.HttpResult
import com.shinibourne.dutchman.data.anime.NyaaRssParser
import com.shinibourne.dutchman.data.anime.NyaaSource
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.ui.player.TrackInfo
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private const val HASH = "0123456789abcdef0123456789abcdef01234567"
private const val HASH2 = "89abcdef0123456789abcdef0123456789abcdef"

class AnimeDataTest {

    private val media = """
        {"id":154587,"title":{"english":null,"romaji":"Sousou no Frieren"},
         "synonyms":["Frieren: Beyond Journey's End"],"coverImage":{"large":"c.jpg"},"bannerImage":null,
         "description":"An <i>elf</i> mage.<br><br>(Source: &quot;X&quot;)","genres":["Fantasy"],
         "averageScore":91,"format":"TV","episodes":28,"duration":24,"status":"RELEASING",
         "nextAiringEpisode":{"episode":6,"airingAt":1700000000}}
    """

    @Test fun aniListDetail() {
        val anime = AniListParser.detail("""{"data":{"Media":$media}}""")
        assertEquals("Sousou no Frieren", anime.title)
        assertEquals("An elf mage.\n\n(Source: \"X\")", anime.description)
        assertEquals(1440, anime.runtimeSeconds)
        assertEquals(5, anime.episodeCount)
        assertEquals("c.jpg", anime.cover)
    }

    @Test fun aniListHome() {
        val home = AniListParser.home(
            """{"data":{"trending":{"media":[$media]},"season":{"media":[]},"popular":{"media":[$media]}}}"""
        )
        assertEquals(1, home.trending.size)
        assertTrue(home.season.isEmpty())
        assertEquals(154587, home.popular.single().id)
    }

    @Test fun aniListCachesAndHonoursRetryAfter() = runTest {
        var calls = 0
        var time = 0L
        val waits = mutableListOf<Long>()
        val client = AniListClient(
            post = {
                calls++
                if (calls == 1) HttpResult(429, "", 7) else HttpResult(200, """{"data":{"Media":$media}}""")
            },
            now = { time },
            sleep = { waits += it }
        )
        client.detail(154587)
        client.detail(154587)
        assertEquals(2, calls)
        assertEquals(listOf(7_000L), waits)
        time = 11 * 60 * 1000L
        client.detail(154587)
        assertEquals(3, calls)
    }

    @Test fun theLastHomePageIsKeptForTheNextStart() = runTest {
        val file = java.io.File.createTempFile("anime", ".json").apply { delete() }
        try {
            val page = """{"data":{"trending":{"media":[$media]},"season":{"media":[]},"popular":{"media":[]}}}"""
            assertNull(AniListClient(homeFile = file).savedHome())
            AniListClient(post = { HttpResult(200, page) }, homeFile = file).home()
            val offline = AniListClient(post = { throw IOException("offline") }, homeFile = file)
            assertEquals(listOf(154587), offline.savedHome()?.trending?.map { it.id })
            val muchLater = AniListClient(now = { System.currentTimeMillis() + 15 * 24 * 60 * 60 * 1000L }, homeFile = file)
            assertNull(muchLater.savedHome())
            // An empty answer does not replace a good page.
            val empty = """{"data":{"trending":{"media":[]},"season":{"media":[]},"popular":{"media":[]}}}"""
            AniListClient(post = { HttpResult(200, empty) }, homeFile = file).home()
            assertEquals(1, offline.savedHome()?.trending?.size)
            file.writeText("{broken")
            assertNull(offline.savedHome())
        } finally {
            file.delete()
        }
    }

    @Test fun fribbMapping() {
        val json = """[
          {"anidb_id":1,"anilist_id":290,"kitsu_id":265,"imdb_id":["tt0286390"],"themoviedb_id":{"tv":26209},
           "season":{"tvdb":1,"tmdb":1}},
          {"anidb_id":7,"anilist_id":164,"kitsu_id":142,"imdb_id":[""],"themoviedb_id":{"movie":[128]}},
          {"anidb_id":159}
        ]"""
        val map = FribbParser.parse(Buffer().writeUtf8(json))
        assertEquals(AnimeIds(265, "tt0286390", 26209, 1, 1), map[290])
        assertEquals(AnimeIds(142, null, 128, 7, null), map[164])
        assertEquals(2, map.size)
    }

    private fun rss(vararg titles: Pair<String, String>) =
        """<?xml version="1.0" encoding="utf-8"?><rss xmlns:nyaa="https://nyaa.si/xmlns/nyaa" version="2.0"><channel>""" +
            titles.joinToString("") { (title, hash) ->
                "<item><title>$title</title><nyaa:seeders>42</nyaa:seeders>" +
                    "<nyaa:infoHash>$hash</nyaa:infoHash><nyaa:size>1.4 GiB</nyaa:size></item>"
            } + "</channel></rss>"

    @Test fun nyaaRss() {
        val item = NyaaRssParser.parse(rss("[SubsPlease] Sousou no Frieren - 05 (1080p) [ABCD1234].mkv" to HASH)).single()
        assertEquals(HASH, item.infoHash)
        assertEquals(42, item.seeders)
        assertEquals(1503238553L, item.sizeBytes)
    }

    @Test fun animeToshoJson() {
        val json = """[{"title":"[Group] Show - 05 (1080p)","info_hash":"$HASH","total_size":734003200,"seeders":null,
            "magnet_uri":"magnet:?xt=urn:btih:X&tr=http%3A%2F%2Ft.example%2Fannounce","num_files":1},
            {"title":"no hash"}]"""
        val item = AnimeToshoParser.parse(json).single()
        assertEquals(734003200L, item.sizeBytes)
        assertEquals(0, item.seeders)
        assertEquals(listOf("http://t.example/announce"), item.trackers)
    }

    private val frieren = AnimeMedia(
        id = 154587, english = "Frieren: Beyond Journey's End", romaji = "Sousou no Frieren",
        format = "TV", durationMinutes = 24
    )

    @Test fun registryFiltersDedupesAndIsolatesFailures() = runTest {
        val feed = rss(
            "[SubsPlease] Sousou no Frieren - 05 (1080p).mkv" to HASH,
            "[SubsPlease] Sousou no Frieren - 06 (1080p).mkv" to HASH2,
            "[SubsPlease] Another Show - 05 (1080p).mkv" to HASH2
        )
        val broken = object : AnimeSource {
            override val id = "broken"
            override suspend fun search(query: AnimeQuery): List<TorrentOption> = throw IOException("down")
        }
        val registry = AnimeSourceRegistry(listOf(broken, NyaaSource { feed }))
        val option = registry.search(AnimeQuery(frieren, 5, null)).single()
        assertEquals(HASH, option.infoHash)
        assertEquals(EpisodeTarget(5, null), option.target)
        assertEquals(1440, option.runtimeSeconds)
        assertEquals(listOf("SubsPlease"), option.extraChips)
    }

    @Test fun batchSizeIsPerEpisode() = runTest {
        val feed = rss("[Group] Sousou no Frieren (01-14) [Dual Audio] [Batch]" to HASH)
        val option = NyaaSource { feed }.search(AnimeQuery(frieren, 5, null)).first()
        assertEquals(1503238553L / 14, option.sizeBytes)
        assertTrue(AnimeOptions.BATCH_CHIP in option.extraChips)
        assertTrue(AnimeOptions.DUAL_AUDIO_CHIP in option.extraChips)
    }

    @Test fun resumeKeysDoNotCollide() {
        assertEquals("anilist:21:5", PlaybackItem(0, null, 5, HASH, null, anilistId = 21).key)
        assertEquals("anilist:21", PlaybackItem(0, null, null, HASH, null, anilistId = 21).key)
        assertEquals("21", PlaybackItem(21, null, null, HASH, null).key)
    }

    @Test fun trackDefaults() {
        fun t(id: String, label: String, language: String?) = TrackInfo(id, label, language, false)
        val audio = listOf(t("1", "English", "eng"), t("2", "Japanese", "jpn"))
        val subs = listOf(t("3", "Signs & Songs", "eng"), t("4", "Full Subtitles", "eng"), t("5", "Deutsch", "ger"))
        assertEquals("2", AnimeTrackPolicy.audio(audio)?.id)
        assertEquals("4", AnimeTrackPolicy.subtitle(subs)?.id)
        assertNull(AnimeTrackPolicy.subtitle(listOf(subs[2])))
        assertTrue(AnimeTrackPolicy.isAss("application/x-media3-cues", "text/x-ssa"))
    }
}
