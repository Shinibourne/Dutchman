package com.shinibourne.dutchman.image

import com.shinibourne.dutchman.data.anime.AniListParser
import com.shinibourne.dutchman.data.settings.CacheStorage
import com.shinibourne.dutchman.ui.image.ImageCacheConfig
import com.shinibourne.dutchman.ui.image.ImageUrls
import com.shinibourne.dutchman.ui.image.PosterPrefetch
import com.shinibourne.dutchman.ui.image.ScrollReset
import com.shinibourne.dutchman.ui.image.TileSize
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ImageHelpersTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun tmdbPostersUseW342() {
        assertEquals("https://image.tmdb.org/t/p/w342/a.jpg", ImageUrls.tmdbPoster("/a.jpg"))
        assertNull(ImageUrls.tmdbPoster(null))
        assertNull(ImageUrls.tmdbPoster(" "))
    }

    @Test fun backdropsAreW780UnlessTheScreenIsWide() {
        assertEquals("https://image.tmdb.org/t/p/w780/b.jpg", ImageUrls.tmdbBackdrop("/b.jpg", 412))
        assertEquals("https://image.tmdb.org/t/p/w780/b.jpg", ImageUrls.tmdbBackdrop("/b.jpg", 800))
        assertEquals("https://image.tmdb.org/t/p/w1280/b.jpg", ImageUrls.tmdbBackdrop("/b.jpg", 801))
        assertNull(ImageUrls.tmdbBackdrop(null, 1000))
    }

    @Test fun aniListTilesUseLargeAndKeepExtraLargeForTheHero() {
        val json = """{"data":{"results":{"media":[
            {"id":1,"title":{"romaji":"A"},"coverImage":{"large":"L","extraLarge":"XL"}},
            {"id":2,"title":{"romaji":"B"},"coverImage":{"extraLarge":"XL2"}}]}}}"""
        val (a, b) = AniListParser.rowPage(json).items
        assertEquals("L", a.cover)
        assertEquals("XL", a.coverXl)
        // No large size: the bigger one beats no image.
        assertEquals("XL2", b.cover)
    }

    @Test fun tileSizeFollowsDensity() {
        assertEquals(108, TileSize.PHONE.widthPx(1f))
        assertEquals(281, TileSize.PHONE.widthPx(2.6f))
        assertEquals(416, TileSize.PHONE.heightPx(2.6f))
    }

    @Test fun prefetchTakesTheNextTenSkippingGapsAndQueued() {
        val urls = (0 until 30).map { if (it == 5) null else "u$it" }
        assertEquals((3..12).map { "u$it" }.filter { it != "u5" }, PosterPrefetch.next(urls, 2, emptySet()))
        assertEquals(listOf("u4", "u6"), PosterPrefetch.next(urls, 3, setOf("u7", "u8", "u9", "u10", "u11", "u12", "u13")))
        assertEquals(listOf("u29"), PosterPrefetch.next(urls, 28, emptySet()))
        assertTrue(PosterPrefetch.next(urls, 29, emptySet()).isEmpty())
        assertTrue(PosterPrefetch.next(urls, -1, emptySet()).isEmpty())
        assertTrue(PosterPrefetch.next(emptyList(), 0, emptySet()).isEmpty())
    }

    @Test fun scrollResetsOnlyForANewKey() {
        assertFalse(ScrollReset.shouldReset("frieren", "frieren"))
        assertTrue(ScrollReset.shouldReset("frieren", "dune"))
    }

    @Test fun clearingTheTorrentCacheKeepsTheImageCache() {
        val cacheDir = tmp.newFolder("cache")
        val torrents = CacheStorage.torrentRoot(cacheDir).also { it.mkdirs() }
        File(torrents, "run1").apply { mkdirs() }.let { File(it, "piece.bin").writeText("x") }
        val images = ImageCacheConfig.directory(cacheDir).also { it.mkdirs() }
        File(images, "poster").writeText("img")

        assertFalse(images.startsWith(torrents))
        assertTrue(CacheStorage.clear(torrents))
        assertEquals(0L, CacheStorage.usedBytes(torrents))
        assertTrue(File(images, "poster").exists())
    }

    @Test fun cacheConfigMatchesTheSpec() {
        assertEquals(250L * 1024 * 1024, ImageCacheConfig.DISK_BYTES)
        assertEquals(0.25, ImageCacheConfig.MEMORY_PERCENT, 0.0)
        assertEquals(150, ImageCacheConfig.CROSSFADE_MS)
        assertEquals(File("/c/image_cache"), ImageCacheConfig.directory(File("/c")))
    }
}
