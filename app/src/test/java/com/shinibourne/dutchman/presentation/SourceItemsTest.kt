package com.shinibourne.dutchman.presentation

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.VideoCodec
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import com.shinibourne.dutchman.presentation.state.SourceItems
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceItemsTest {
    private val caps = DeviceCodecCaps(
        hevc2160p10Bit = false, hevc1080p = true, av11080p = false, h264MaxHeight = 1080
    )

    private fun option(
        hash: String,
        quality: String = "1080p",
        seeders: Int = 10,
        size: Long? = 2L * 1024 * 1024 * 1024,
        codec: VideoCodec = VideoCodec.H264,
        hdr: Boolean = false
    ) = TorrentOption(
        infoHash = hash, fileIdx = null, quality = quality, sizeBytes = size, seeders = seeders, label = "x",
        source = null, trackers = emptyList(), addonBaseUrl = "", videoCodec = codec, isHdr = hdr
    )

    @Test fun buildRanksPlayableFirstAndMapsRows() {
        val items = SourceItems.build(
            listOf(
                option("uhd", quality = "2160p", codec = VideoCodec.HEVC, seeders = 500),
                option("hd", quality = "1080p", seeders = 5)
            ),
            caps
        )
        assertEquals(listOf("hd", "uhd"), items.map { it.option.infoHash })
        assertTrue(items[0].playable)
        assertFalse(items[1].playable)
        assertEquals("1080p · 2.0 GB · 👤 5", items[0].headline)
        assertEquals(listOf("4K", "HEVC"), items[1].chips)
    }

    @Test fun headlineNamesTheSite() {
        val base = option("a", quality = "1080p", seeders = 148, size = 579L * 1024 * 1024)
        assertEquals("1080p · 579 MB · 👤 148 · Nyaa", SourceItems.headlineFor(base.copy(source = "Nyaa")))
        // Torrentio's source is the indexer; the row names Torrentio.
        assertEquals(
            "1080p · 579 MB · 👤 148 · Torrentio",
            SourceItems.headlineFor(base.copy(source = "YTS", site = "Torrentio"))
        )
    }

    @Test fun sizeFormats() {
        assertEquals("?", SourceItems.formatSize(null))
        assertEquals("700 MB", SourceItems.formatSize(700L * 1024 * 1024))
        assertEquals("1.5 GB", SourceItems.formatSize(1_610_612_736L))
    }

    @Test fun hdrChip() {
        assertEquals(listOf("HEVC", "HDR"), SourceItems.chipsFor(option("a", codec = VideoCodec.HEVC, hdr = true)))
    }

    @Test fun highBitrateGetsAChipAndRanksBelowSameQuality() {
        val runtime = 3_600
        val limit = 800L * 1024 * runtime
        val items = SourceItems.build(
            listOf(
                option("big", seeders = 500, size = limit + runtime).copy(runtimeSeconds = runtime),
                option("small", seeders = 5, size = limit).copy(runtimeSeconds = runtime),
                option("sd", quality = "720p", seeders = 900, size = 1_000L).copy(runtimeSeconds = runtime)
            ),
            caps
        )
        assertEquals(listOf("small", "big", "sd"), items.map { it.option.infoHash })
        assertEquals(listOf(SourceItems.HIGH_BITRATE_CHIP), items[1].chips)
        assertTrue(items[0].chips.isEmpty())
    }

    @Test fun unknownRuntimeOrSizeIsNotHighBitrate() {
        assertTrue(SourceItems.chipsFor(option("a", size = 50L * 1024 * 1024 * 1024)).isEmpty())
        assertTrue(SourceItems.chipsFor(option("b", size = null).copy(runtimeSeconds = 60)).isEmpty())
    }

    private fun many(n: Int) = SourceItems.build(List(n) { option("h$it", seeders = n - it) }, caps)

    @Test fun top20ThenShowAll() {
        val items = many(35)
        assertEquals(20, SourceItems.visible(items, showAll = false).size)
        assertTrue(SourceItems.hasHidden(items, showAll = false))
        assertEquals(35, SourceItems.visible(items, showAll = true).size)
        assertFalse(SourceItems.hasHidden(items, showAll = true))
    }

    @Test fun noShowAllWhenTwentyOrFewer() {
        for (n in listOf(0, 1, 20)) {
            val items = many(n)
            assertEquals(n, SourceItems.visible(items, showAll = false).size)
            assertFalse(SourceItems.hasHidden(items, showAll = false))
        }
        assertTrue(SourceItems.hasHidden(many(21), showAll = false))
    }

    @Test
    fun `tv pack gets a Pack chip`() {
        assertTrue(SourceItems.PACK_CHIP in SourceItems.chipsFor(option("a").copy(isPack = true)))
        assertFalse(SourceItems.PACK_CHIP in SourceItems.chipsFor(option("a")))
    }

    @Test
    fun `anime batch keeps one batch chip and no Pack chip`() {
        val chips = SourceItems.chipsFor(
            option("a").copy(isPack = true, extraChips = listOf(com.shinibourne.dutchman.data.anime.AnimeOptions.BATCH_CHIP))
        )
        assertEquals(listOf("Batch"), chips)
    }
}
