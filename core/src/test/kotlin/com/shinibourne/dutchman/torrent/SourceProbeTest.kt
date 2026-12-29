package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import com.shinibourne.dutchman.data.torrent.ProbeCounts
import com.shinibourne.dutchman.data.torrent.ProbeEngine
import com.shinibourne.dutchman.data.torrent.ProbeResult
import com.shinibourne.dutchman.data.torrent.ProbeSession
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.data.torrent.StreamStatus
import com.shinibourne.dutchman.presentation.state.ProbeState
import com.shinibourne.dutchman.presentation.state.SourceItems
import com.shinibourne.dutchman.presentation.state.SourceProbeCoordinator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SourceProbeTest {
    private val caps = DeviceCodecCaps(
        hevc2160p10Bit = false, hevc1080p = true, av11080p = false, h264MaxHeight = 1080
    )

    private fun option(hash: String) = TorrentOption(
        infoHash = hash, fileIdx = null, quality = "1080p", sizeBytes = null, seeders = 20, label = "x",
        source = null, trackers = emptyList(), addonBaseUrl = ""
    )

    private fun result(hash: String, peers: Int, pieceMb: Int, failed: Boolean = false, metaMs: Long = 100) =
        ProbeResult(hash, null, peers, 0, pieceMb shl 20, metaMs, failed)

    private fun rank(hashes: List<String>, vararg probes: ProbeResult) =
        TorrentParser.rankWithProbes(hashes.map(::option), probes.toList()) { true }.map { it.infoHash }

    @Test fun smallPieceSingleBeatsLargePiecePackRegardlessOfPeers() {
        assertEquals(listOf("single", "pack"), rank(listOf("pack", "single"), result("pack", 80, 32), result("single", 0, 8)))
    }

    @Test fun fasterMetadataWinsWithinAPieceBucket() {
        assertEquals(
            listOf("fast", "slow", "mid"),
            rank(
                listOf("mid", "slow", "fast"),
                result("mid", 50, 12, metaMs = 50),
                result("slow", 50, 4, metaMs = 3_000),
                result("fast", 1, 4, metaMs = 2_000)
            )
        )
    }

    @Test fun unprobedKeepOrderBelowHealthyAndAboveDead() {
        assertEquals(
            listOf("good", "u1", "u2", "bad"),
            rank(listOf("bad", "u1", "good", "u2"), result("bad", 0, 0, failed = true), result("good", 5, 2))
        )
    }

    @Test fun failedProbeIsLabelledAndRankedLast() {
        val items = SourceItems.build(listOf(option("bad"), option("good")), caps)
        val state = ProbeState(
            items,
            results = listOf(result("bad", 0, 0, failed = true), result("good", 12, 4)),
            finished = true
        )
        val shown = SourceItems.withProbes(items, state)
        assertEquals(listOf("good", "bad"), shown.map { it.option.infoHash })
        assertEquals(SourceItems.FAST_START_CHIP, shown[0].chips.first())
        assertEquals(SourceItems.NO_PEERS_CHIP, shown[1].chips.first())
        // The pressed row stays where it is.
        assertEquals("bad", SourceItems.withProbes(items, state, pressedIndex = 0)[0].option.infoHash)
    }

    @Test fun chipsFollowPieceSizeWithoutPeerCounts() {
        assertEquals(listOf("Fast start"), SourceItems.probeChips(result("a", 30, 8)))
        assertEquals(emptyList<String>(), SourceItems.probeChips(result("a", 30, 12)))
        assertEquals(listOf("Slow start"), SourceItems.probeChips(result("a", 30, 16)))
        assertEquals(listOf("No peers right now"), SourceItems.probeChips(result("a", 0, 0, failed = true)))
    }

    private class FakeEngine(var pieceLength: Int?) : ProbeEngine {
        override val status = MutableStateFlow(StreamStatus())
        val added = mutableListOf<String>()
        val removed = mutableListOf<String>()
        var closed = false

        override fun openProbeSession(root: File): ProbeSession = object : ProbeSession {
            override fun add(infoHash: String, trackers: List<String>) { added += infoHash }
            override fun pieceLength(infoHash: String) = this@FakeEngine.pieceLength
            override fun counts(infoHash: String) = ProbeCounts(7, 3)
            override fun remove(infoHash: String) { removed += infoHash }
            override fun close() { closed = true }
        }
    }

    private val items = SourceItems.build((1..6).map { option("h$it") }, caps)

    @Test fun probesTopFourAtOnce() = runTest {
        val engine = FakeEngine(pieceLength = 4 shl 20)
        val coordinator = SourceProbeCoordinator(this, { engine }, StandardTestDispatcher(testScheduler))
        coordinator.start(items, File("probe"))
        runCurrent()
        assertEquals(4, engine.added.size)
        advanceUntilIdle()
        assertEquals(4, engine.added.size)
        assertEquals(4, coordinator.state.value.results.size)
        assertTrue(coordinator.state.value.finished)
        assertTrue(engine.closed)
    }

    @Test fun startingPlaybackCancelsPendingProbes() = runTest {
        val engine = FakeEngine(pieceLength = null)
        val coordinator = SourceProbeCoordinator(this, { engine }, StandardTestDispatcher(testScheduler))
        coordinator.start(items, File("probe"))
        advanceTimeBy(1_000)
        engine.status.value = StreamStatus(StreamState.FETCHING_METADATA)
        advanceUntilIdle()
        assertEquals(4, engine.added.size)
        assertEquals(4, engine.removed.size)
        assertTrue(engine.closed)
        assertFalse(coordinator.state.value.checking)
        assertFalse(coordinator.state.value.finished)
        // And nothing starts while the stream runs.
        coordinator.start(items, File("probe"))
        advanceUntilIdle()
        assertEquals(4, engine.added.size)
    }

    @Test fun resultArrivingAfterCancelDoesNotChangeState() = runTest {
        val engine = FakeEngine(pieceLength = null)
        val logs = mutableListOf<String>()
        val coordinator = SourceProbeCoordinator(this, { engine }, StandardTestDispatcher(testScheduler)) { logs += it }
        coordinator.start(items, File("probe"))
        runCurrent()
        coordinator.cancel()
        // The metadata turns up late.
        engine.pieceLength = 4 shl 20
        advanceUntilIdle()
        assertEquals(ProbeState(), coordinator.state.value)
        assertTrue(logs.isEmpty())
        assertTrue(engine.closed)
    }
}
