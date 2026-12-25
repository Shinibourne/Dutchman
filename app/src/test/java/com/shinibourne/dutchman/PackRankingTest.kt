package com.shinibourne.dutchman

import com.shinibourne.dutchman.data.addon.AddonStream
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import com.shinibourne.dutchman.ui.navigation.canPop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackRankingTest {
    private val caps = DeviceCodecCaps.OPTIMISTIC

    private fun option(hash: String, seeders: Int, pack: Boolean = false, quality: String = "1080p") =
        TorrentOption(hash, null, quality, null, seeders, hash, null, emptyList(), "x", isPack = pack)

    private fun order(vararg options: TorrentOption) =
        TorrentParser.rankForDevice(options.toList(), caps).map { it.infoHash }

    @Test
    fun `pack ranks below a single with 30 percent of its seeders`() {
        assertEquals(listOf("single", "pack"), order(option("pack", 100, true), option("single", 30)))
    }

    @Test
    fun `pack keeps its place above a weak single`() {
        assertEquals(listOf("pack", "single"), order(option("pack", 100, true), option("single", 14)))
        assertEquals(listOf("pack", "single"), order(option("pack", 20, true), option("single", 9)))
    }

    @Test
    fun `strong single beats a much bigger pack`() {
        assertEquals(listOf("single", "pack"), order(option("pack", 160, true), option("single", 45)))
        assertEquals(listOf("single", "pack"), order(option("pack", 1000, true), option("single", 15)))
    }

    @Test
    fun `single under 15 seeders and under 30 percent leaves the pack first`() {
        assertEquals(listOf("pack", "single"), order(option("pack", 160, true), option("single", 12)))
    }

    @Test
    fun `weak source sinks below a healthy one of any quality`() {
        assertEquals(listOf("720", "1080"), order(option("1080", 1), option("720", 200, quality = "720p")))
        assertEquals(listOf("1080", "720"), order(option("1080", 6), option("720", 200, quality = "720p")))
        assertEquals(listOf("1080", "720"), order(option("1080", 5), option("720", 200, quality = "720p")))
    }

    @Test
    fun `movies keep their order apart from the weak tier`() {
        assertEquals(listOf("a", "b"), order(option("a", 160), option("b", 45)))
        assertEquals(listOf("b", "a"), order(option("a", 1), option("b", 45)))
        assertEquals(listOf("b", "a", "c"), order(option("a", 3), option("b", 12), option("c", 1)))
    }

    @Test
    fun `pack is not moved below another quality`() {
        assertEquals(
            listOf("pack", "single"),
            order(option("pack", 100, true), option("single", 90, quality = "720p"))
        )
    }

    @Test
    fun `every pack stays listed`() {
        assertEquals(
            listOf("a", "b", "big", "small", "weak"),
            order(
                option("big", 100, true), option("small", 40, true),
                option("a", 50), option("b", 35), option("weak", 5)
            )
        )
    }

    @Test
    fun `torrentio title with a file line is a pack`() {
        fun parse(title: String) = TorrentParser.parse(AddonStream(title = title, infoHash = "abc"), "x")!!
        assertTrue(parse("Show S01 Batch\nShow - 03.mkv\n👤 12 💾 1 GB").isPack)
        assertFalse(parse("Show - 03.mkv\n👤 12 💾 1 GB\nMulti Audio").isPack)
    }

    @Test
    fun `back button pops only from the top screen with something underneath`() {
        assertTrue(canPop("detail", "detail", hasPrevious = true))
        assertFalse(canPop("detail", "home", hasPrevious = false))
        assertFalse(canPop("player", "detail", hasPrevious = true))
        assertFalse(canPop("home", "home", hasPrevious = false))
    }
}
