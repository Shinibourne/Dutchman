package com.shinibourne.dutchman.device

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.addon.VideoCodec
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCodecCapsTest {
    private val strong = DeviceCodecCaps(
        hevc2160p10Bit = true, hevc1080p = true, av11080p = true, h264MaxHeight = 2160
    )
    private val weak = DeviceCodecCaps(
        hevc2160p10Bit = false, hevc1080p = true, av11080p = false, h264MaxHeight = 1080
    )

    private fun option(
        quality: String,
        codec: VideoCodec,
        hdr: Boolean = false,
        tenBit: Boolean = false,
        seeders: Int = 10,
        hash: String = "$quality-$codec-$hdr-$tenBit"
    ) = TorrentOption(
        infoHash = hash, fileIdx = null, quality = quality, sizeBytes = null, seeders = seeders,
        label = hash, source = null, trackers = emptyList(), addonBaseUrl = "x",
        videoCodec = codec, isHdr = hdr, is10Bit = tenBit
    )

    @Test
    fun strongDevicePlaysEverything() {
        assertTrue(strong.canPlay(option("2160p", VideoCodec.HEVC, hdr = true, tenBit = true)))
        assertTrue(strong.canPlay(option("1080p", VideoCodec.AV1)))
        assertTrue(strong.canPlay(option("2160p", VideoCodec.H264)))
    }

    @Test
    fun hevc4kNeedsA4kDecoder() {
        assertFalse(weak.canPlay(option("2160p", VideoCodec.HEVC)))
        assertTrue(weak.canPlay(option("1080p", VideoCodec.HEVC)))
    }

    @Test
    fun hdrOr10BitHevcNeedsMain10() {
        assertFalse(weak.canPlay(option("1080p", VideoCodec.HEVC, hdr = true)))
        assertFalse(weak.canPlay(option("1080p", VideoCodec.HEVC, tenBit = true)))
        assertTrue(weak.copy(hevc1080p10Bit = true).canPlay(option("1080p", VideoCodec.HEVC, hdr = true)))
    }

    @Test
    fun av1NeedsDecoderAndIsLimitedTo1080p() {
        assertFalse(weak.canPlay(option("1080p", VideoCodec.AV1)))
        assertFalse(strong.canPlay(option("2160p", VideoCodec.AV1)))
    }

    @Test
    fun h264IsLimitedByMaxHeightAndHasNo10Bit() {
        assertTrue(weak.canPlay(option("1080p", VideoCodec.H264)))
        assertFalse(weak.canPlay(option("2160p", VideoCodec.H264)))
        assertFalse(strong.canPlay(option("1080p", VideoCodec.H264, tenBit = true)))
    }

    @Test
    fun unknownCodecIsPlayableUnless4kOr10Bit() {
        assertTrue(weak.canPlay(option("1080p", VideoCodec.UNKNOWN)))
        assertFalse(weak.canPlay(option("2160p", VideoCodec.UNKNOWN)))
        assertTrue(strong.canPlay(option("2160p", VideoCodec.UNKNOWN)))
    }

    @Test
    fun playableFirstThen1080pPreferred() {
        val options = listOf(
            option("2160p", VideoCodec.HEVC, hdr = true, seeders = 900),
            option("720p", VideoCodec.H264, seeders = 100),
            option("1080p", VideoCodec.H264, seeders = 5)
        )
        val onWeak = TorrentParser.rankForDevice(options, weak)
        assertEquals(listOf("1080p", "720p", "2160p"), onWeak.map { it.quality })
        assertFalse(weak.canPlay(onWeak.last()))

        val onStrong = TorrentParser.rankForDevice(options, strong)
        assertEquals(listOf("1080p", "2160p", "720p"), onStrong.map { it.quality })
    }

    @Test
    fun withinSameQualityMoreSeedersFirst() {
        val options = listOf(
            option("1080p", VideoCodec.H264, seeders = 5, hash = "a"),
            option("1080p", VideoCodec.H264, seeders = 50, hash = "b")
        )
        assertEquals(listOf("b", "a"), TorrentParser.rankForDevice(options, strong).map { it.infoHash })
    }
}
