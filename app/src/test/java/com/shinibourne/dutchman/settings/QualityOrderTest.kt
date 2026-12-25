package com.shinibourne.dutchman.settings

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.addon.VideoCodec
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import com.shinibourne.dutchman.data.settings.QualityPreference
import com.shinibourne.dutchman.data.torrent.ProbeResult
import com.shinibourne.dutchman.presentation.state.SourceItems
import org.junit.Assert.assertEquals
import org.junit.Test

class QualityOrderTest {
    private val caps = DeviceCodecCaps.OPTIMISTIC

    private fun option(quality: String, hash: String = quality, seeders: Int = 50) = TorrentOption(
        infoHash = hash, fileIdx = null, quality = quality, sizeBytes = null, seeders = seeders, label = "x",
        source = null, trackers = emptyList(), addonBaseUrl = "", videoCodec = VideoCodec.H264
    )

    private val options = listOf("480p", "720p", "1080p", "2160p", "Unknown").map { option(it) }

    private val expected = mapOf(
        QualityPreference.AUTO to listOf("1080p", "2160p", "720p", "480p", "Unknown"),
        QualityPreference.UHD to listOf("2160p", "1080p", "720p", "480p", "Unknown"),
        QualityPreference.FULL_HD to listOf("1080p", "720p", "480p", "2160p", "Unknown"),
        QualityPreference.HD to listOf("720p", "480p", "1080p", "2160p", "Unknown")
    )

    private fun probes() = options.map { ProbeResult(it.infoHash, it.fileIdx, 5, 5, 1024 * 1024, 100L, false) }

    @Test fun rankForDeviceFollowsEveryChoice() {
        for ((preference, order) in expected) {
            assertEquals(order, TorrentParser.rankForDevice(options, caps, preference).map { it.quality })
        }
    }

    @Test fun rankWithProbesKeepsTheSameOrder() {
        for ((preference, order) in expected) {
            val ranked = TorrentParser.rankForDevice(options, caps, preference)
            val probed = TorrentParser.rankWithProbes(ranked, probes(), preference) { true }
            assertEquals(order, probed.map { it.quality })
        }
    }

    @Test fun autoIsTheDefault() {
        assertEquals(
            TorrentParser.rankForDevice(options, caps),
            TorrentParser.rankForDevice(options, caps, QualityPreference.AUTO)
        )
    }

    @Test fun weakSeedersStillSink() {
        val list = listOf(option("720p", seeders = 2), option("1080p"))
        val ranked = TorrentParser.rankForDevice(list, caps, QualityPreference.HD)
        assertEquals(listOf("1080p", "720p"), ranked.map { it.quality })
    }

    @Test fun cachedComeFirstThenByPreference() {
        val list = listOf(option("1080p", "a"), option("720p", "b"), option("1080p", "c"), option("720p", "d", 2))
        val items = SourceItems.build(list, caps, QualityPreference.HD)
        val sorted = SourceItems.withDebrid(items, setOf("c" to null, "d" to null))
        assertEquals(listOf("d", "c", "b", "a"), sorted.map { it.option.infoHash })
    }

    @Test fun unknownStoredValueIsAuto() {
        assertEquals(QualityPreference.AUTO, QualityPreference.fromStored(null))
        assertEquals(QualityPreference.AUTO, QualityPreference.fromStored("8K"))
        for (q in QualityPreference.entries) assertEquals(q, QualityPreference.fromStored(q.name))
    }
}
