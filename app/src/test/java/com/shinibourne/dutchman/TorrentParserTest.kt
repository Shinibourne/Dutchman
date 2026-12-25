package com.shinibourne.dutchman

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.shinibourne.dutchman.data.addon.AddonStreamResponse
import com.shinibourne.dutchman.data.addon.AddonUrls
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.addon.VideoCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TorrentParserTest {

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()
    private val response: AddonStreamResponse = moshi.adapter(AddonStreamResponse::class.java)
        .fromJson(javaClass.classLoader!!.getResource("torrentio_movie_sample.json")!!.readText())!!

    @Test
    fun parsesFields() {
        val first = TorrentParser.parse(response.streams[0], "https://torrentio.strem.fun")!!
        assertEquals("abcdef0123456789abcdef0123456789abcdef01", first.infoHash)
        assertEquals(0, first.fileIdx)
        assertEquals("2160p", first.quality)
        assertEquals(125, first.seeders)
        assertEquals("ThePirateBay", first.source)
        assertEquals(listOf("udp://tracker.opentrackr.org:1337/announce"), first.trackers)
        assertEquals((15.2 * 1024 * 1024 * 1024).toLong(), first.sizeBytes)
    }

    @Test
    fun skipsStreamsWithoutInfoHash() {
        assertNull(TorrentParser.parse(response.streams[4], "x"))
    }

    @Test
    fun rankDropsDeadDedupesAndSorts() {
        val ranked = TorrentParser.rank(TorrentParser.parseAll(response, "x"))
        assertEquals(listOf("2160p", "1080p"), ranked.map { it.quality })
        assertEquals(800, ranked[1].seeders)
    }

    @Test
    fun buildsUrls() {
        assertEquals(
            "https://torrentio.strem.fun/stream/movie/tt0137523.json",
            AddonUrls.movie("https://torrentio.strem.fun/", "tt0137523")
        )
        assertEquals(
            "https://torrentio.strem.fun/stream/series/tt0903747:1:1.json",
            AddonUrls.episode("https://torrentio.strem.fun", "tt0903747", 1, 1)
        )
    }

    private fun traits(name: String) = TorrentParser.detectTraits(name)

    @Test
    fun detectsHevcHdr10Bit() {
        val t = traits("Movie.2021.2160p.UHD.BluRay.x265.10bit.HDR-GRP")
        assertEquals(VideoCodec.HEVC, t.videoCodec)
        assertTrue(t.isHdr)
        assertTrue(t.is10Bit)
    }

    @Test
    fun detectsCodecSpellings() {
        assertEquals(VideoCodec.HEVC, traits("Show S01E01 1080p WEB h265").videoCodec)
        assertEquals(VideoCodec.HEVC, traits("Movie 1080p H.265 AAC").videoCodec)
        assertEquals(VideoCodec.HEVC, traits("Movie 2160p HEVC").videoCodec)
        assertEquals(VideoCodec.H264, traits("Movie 1080p WEB-DL H.264 AAC").videoCodec)
        assertEquals(VideoCodec.H264, traits("Movie.1080p.BluRay.x264-GRP").videoCodec)
        assertEquals(VideoCodec.H264, traits("Movie 1080p AVC").videoCodec)
        assertEquals(VideoCodec.AV1, traits("Movie 1080p AV1 Opus").videoCodec)
    }

    @Test
    fun detectsHdrSpellings() {
        assertTrue(traits("Movie 2160p HDR10+ HEVC").isHdr)
        assertTrue(traits("Movie 2160p HDR10 HEVC").isHdr)
        assertTrue(traits("Movie 2160p Dolby Vision HEVC").isHdr)
        assertTrue(traits("Movie.2160p.DV.HEVC").isHdr)
        assertTrue(traits("Torrentio\n4k HDR").isHdr)
    }

    @Test
    fun detects10BitSpellings() {
        assertTrue(traits("Anime 1080p Hi10P").is10Bit)
        assertTrue(traits("Movie 1080p 10-bit x265").is10Bit)
        assertTrue(traits("Movie 1080p HEVC Main 10").is10Bit)
        assertFalse(traits("Movie 1080p x264").is10Bit)
    }

    @Test
    fun doesNotMisreadSimilarTokens() {
        val t = traits("Movie 1080p HDRip AVCHD")
        assertEquals(VideoCodec.UNKNOWN, t.videoCodec)
        assertFalse(t.isHdr)
        assertEquals(VideoCodec.UNKNOWN, traits("Movie 720p BluRay").videoCodec)
    }

    @Test
    fun parseFillsTraitsFromNameAndTitle() {
        val first = TorrentParser.parse(response.streams[0], "x")!!
        assertEquals(VideoCodec.HEVC, first.videoCodec)
        assertTrue(first.isHdr)
        assertFalse(first.is10Bit)
        val second = TorrentParser.parse(response.streams[1], "x")!!
        assertEquals(VideoCodec.UNKNOWN, second.videoCodec)
        assertFalse(second.isHdr)
    }

    @Test
    fun rankFillsTraitsForOptionsThatCarryOnlyALabel() {
        val scraped = TorrentOption(
            infoHash = "a", fileIdx = null, quality = "2160p", sizeBytes = null, seeders = 3,
            label = "Movie.2160p.x265.10bit.HDR", source = "apibay", trackers = emptyList(), addonBaseUrl = "x"
        )
        val ranked = TorrentParser.rank(listOf(scraped)).single()
        assertEquals(VideoCodec.HEVC, ranked.videoCodec)
        assertTrue(ranked.isHdr)
        assertTrue(ranked.is10Bit)
    }
}
