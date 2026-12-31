package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.torrent.StreamPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamPlanTest {
    private val mib = 1024L * 1024

    @Test
    fun bitrateIsSizeOverRuntime() {
        assertEquals(1_000_000L, StreamPlan.bytesPerSec(7_200_000_000L, 7200))
    }

    @Test
    fun bitrateFallsBackToTwoMbPerSecWhenUnknown() {
        assertEquals(2 * mib, StreamPlan.bytesPerSec(5_000_000_000L, null))
        assertEquals(2 * mib, StreamPlan.bytesPerSec(5_000_000_000L, 0))
        assertEquals(2 * mib, StreamPlan.bytesPerSec(0, 7200))
    }

    @Test
    fun windowIsSixtySecondsOfPieces() {
        assertEquals(120, StreamPlan.windowPieces(2 * mib, mib.toInt()))
        assertEquals(30, StreamPlan.windowPieces(2 * mib, (4 * mib).toInt()))
    }

    @Test
    fun windowIsClamped() {
        assertEquals(StreamPlan.MIN_WINDOW_PIECES, StreamPlan.windowPieces(100_000, (4 * mib).toInt()))
        assertEquals(StreamPlan.MAX_WINDOW_PIECES, StreamPlan.windowPieces(10 * mib, (256 * 1024)))
        assertEquals(StreamPlan.MIN_WINDOW_PIECES, StreamPlan.windowPieces(2 * mib, 0))
    }

    @Test
    fun startupCoversTenSecondsOfHeadAndTwoMbOfTail() {
        val pieces = StreamPlan.startupPieces(0, mib.toInt(), 1000 * mib, mib)
        assertEquals((0..9).toList() + listOf(998, 999), pieces)
    }

    @Test
    fun startupAccountsForFileOffsetAndOverlap() {
        // File starts mid-piece and is smaller than 10 s of video: head and tail overlap.
        val pieces = StreamPlan.startupPieces(512 * 1024, mib.toInt(), 10 * mib, mib)
        assertEquals((0..10).toList(), pieces)
    }

    @Test
    fun readyOnlyWhenEveryHeadAndTailPieceIsPresent() {
        val needed = StreamPlan.startupPieces(0, mib.toInt(), 1000 * mib, 2 * mib)
        val have = needed.toMutableSet()
        assertTrue(StreamPlan.isReady(needed) { it in have })
        have.remove(999) // index/cues at the tail still missing
        assertFalse(StreamPlan.isReady(needed) { it in have })
        have.add(999)
        have.remove(0)
        assertFalse(StreamPlan.isReady(needed) { it in have })
    }

    @Test
    fun startupProgressIsPercentOfNeededPieces() {
        assertEquals(50, StreamPlan.startupProgress(listOf(1, 2, 3, 4)) { it <= 2 })
        assertEquals(100, StreamPlan.startupProgress(emptyList()) { false })
    }

    @Test
    fun initialPrioritiesAreIgnoreExceptStartupPiecesTop() {
        val ignore = StreamPlan.PIECE_PRIORITY_IGNORE
        val top = StreamPlan.PIECE_PRIORITY_TOP
        // 100 pieces; the selected file covers 10..89; startup = head 10..12 + tail 88..89.
        val startup = listOf(10, 11, 12, 88, 89)
        val out = StreamPlan.initialPiecePriorities(100, 10..89, startup)
        assertEquals(100, out.size)
        for (p in out.indices) assertEquals("piece $p", if (p in startup) top else ignore, out[p])
    }

    @Test
    fun initialPrioritiesDropStartupPiecesOutsideFileOrTorrent() {
        val out = StreamPlan.initialPiecePriorities(20, 5..15, listOf(4, 5, 15, 16, 25, -1))
        val topPieces = out.indices.filter { out[it] == StreamPlan.PIECE_PRIORITY_TOP }
        assertEquals(listOf(5, 15), topPieces)
    }

    @Test
    fun initialPrioritiesMatchRealStartupPlan() {
        val pieces = StreamPlan.startupPieces(0, mib.toInt(), 1000 * mib, 2 * mib)
        val range = StreamPlan.pieceRange(0, mib.toInt(), 0, 1000 * mib - 1)
        val out = StreamPlan.initialPiecePriorities(1000, range, pieces)
        assertEquals(pieces, out.indices.filter { out[it] == StreamPlan.PIECE_PRIORITY_TOP })
    }

    @Test
    fun initialPrioritiesHandleEmptyInputs() {
        assertEquals(0, StreamPlan.initialPiecePriorities(0, 0..0, emptyList()).size)
        assertTrue(StreamPlan.initialPiecePriorities(5, 0..4, emptyList()).all { it == StreamPlan.PIECE_PRIORITY_IGNORE })
    }

    @Test
    fun noPeerTimeoutIsOneHundredTwentySeconds() {
        assertFalse(StreamPlan.noPeerTimedOut(119_999))
        assertTrue(StreamPlan.noPeerTimedOut(120_000))
    }

    @Test
    fun prefetchStartsAfterWindowAndReachesTenMinutesAhead() {
        // 1 MiB/s, 1 MiB pieces: horizon = 600 pieces; window = 60 pieces.
        val r = StreamPlan.prefetchRange(100, 60, 100_000, mib, mib.toInt())
        assertEquals(160..700, r)
    }

    @Test
    fun prefetchIsClampedToLastPiece() {
        assertEquals(160..300, StreamPlan.prefetchRange(100, 60, 300, mib, mib.toInt()))
    }

    @Test
    fun prefetchIsEmptyWhenWindowReachesTheEnd() {
        assertTrue(StreamPlan.prefetchRange(100, 60, 159, mib, mib.toInt()).isEmpty())
        assertTrue(StreamPlan.prefetchRange(100, 60, 160, mib, mib.toInt()).let { it == 160..160 })
    }

    @Test
    fun prefetchIsEmptyWhenHorizonIsInsideWindow() {
        // Tiny bitrate: 600 s is fewer pieces than the 8-piece minimum window.
        assertTrue(StreamPlan.prefetchRange(0, 8, 1000, 1_000, mib.toInt()).isEmpty())
    }

    // ---- first window / initial priorities (nothing the player needs soon is IGNORE)

    @Test
    fun firstWindowStartsAtTheFilesFirstPiece() {
        assertEquals(0..119, StreamPlan.firstWindow(0, mib.toInt(), 1000 * mib, 120))
        // File starts mid-piece 5: the window starts at piece 5.
        assertEquals(5..24, StreamPlan.firstWindow(5 * mib + 512 * 1024, mib.toInt(), 1000 * mib, 20))
    }

    @Test
    fun firstWindowIsClampedToTheFilesLastPiece() {
        assertEquals(0..9, StreamPlan.firstWindow(0, mib.toInt(), 10 * mib, 120))
        assertTrue(StreamPlan.firstWindow(0, mib.toInt(), 0, 120).isEmpty())
    }

    @Test
    fun initialPrioritiesMarkWindowTopAndPrefetchLow() {
        val ignore = StreamPlan.PIECE_PRIORITY_IGNORE
        val low = StreamPlan.PIECE_PRIORITY_LOW
        val top = StreamPlan.PIECE_PRIORITY_TOP
        // 3000 one-MiB pieces, 2 MiB/s: startup = head 0..15 + tail 2998..2999; window 0..119; prefetch 120..1200.
        val startup = StreamPlan.startupPieces(0, mib.toInt(), 3000 * mib, 2 * mib)
        val window = StreamPlan.firstWindow(0, mib.toInt(), 3000 * mib, 120)
        val prefetch = StreamPlan.prefetchRange(window.first, 120, 2999, 2 * mib, mib.toInt())
        assertEquals(120..1200, prefetch)
        val out = StreamPlan.initialPiecePriorities(3000, 0..2999, startup, window, prefetch)
        for (p in out.indices) {
            val expected = when {
                p in startup || p in window -> top
                p in prefetch -> low
                else -> ignore
            }
            assertEquals("piece $p", expected, out[p])
        }
        // Nothing from the file start through the end of the prefetch region is IGNORE.
        assertTrue((0..1200).none { out[it] == ignore })
    }

    @Test
    fun initialPrioritiesTopWinsOverLowWhereRangesOverlap() {
        val out = StreamPlan.initialPiecePriorities(20, 0..19, emptyList(), 0..9, 5..14)
        assertEquals(StreamPlan.PIECE_PRIORITY_TOP, out[7])
        assertEquals(StreamPlan.PIECE_PRIORITY_LOW, out[12])
        assertEquals(StreamPlan.PIECE_PRIORITY_IGNORE, out[15])
    }

    @Test
    fun initialPrioritiesClampWindowAndPrefetchToTheFile() {
        // File covers pieces 5..15 of a 20-piece torrent; ranges spill over on both sides.
        val out = StreamPlan.initialPiecePriorities(20, 5..15, emptyList(), 3..8, 14..30)
        val nonIgnore = out.indices.filter { out[it] != StreamPlan.PIECE_PRIORITY_IGNORE }
        assertEquals((5..8).toList() + listOf(14, 15), nonIgnore)
    }

    // ---- seek re-plan

    @Test
    fun isSeekOnlyWhenThePieceIsOutsideAnExistingWindow() {
        assertFalse(StreamPlan.isSeek(null, 50))
        assertFalse(StreamPlan.isSeek(IntRange.EMPTY, 50))
        assertFalse(StreamPlan.isSeek(10..20, 10))
        assertFalse(StreamPlan.isSeek(10..20, 20))
        assertTrue(StreamPlan.isSeek(10..20, 21))
        assertTrue(StreamPlan.isSeek(10..20, 9))
    }

    @Test
    fun tailReadOfDownloadedStartupPieceIsNotASeek() {
        val startup = setOf(0, 1, 2, 998, 999)
        val have = setOf(0, 1, 2, 998, 999)
        assertFalse(StreamPlan.isSeek(0..119, 999, 120..700, startup) { it in have })
        // Back to the downloaded head afterwards (window currently at the tail): not a seek either.
        assertFalse(StreamPlan.isSeek(999..999, 0, IntRange.EMPTY, startup) { it in have })
    }

    @Test
    fun startupPieceThatIsNotDownloadedYetIsASeek() {
        assertTrue(StreamPlan.isSeek(0..119, 999, 120..700, setOf(998, 999)) { false })
    }

    @Test
    fun readOfDownloadedPrefetchPieceIsNotASeek() {
        assertFalse(StreamPlan.isSeek(0..119, 300, 120..700, emptySet()) { true })
        assertFalse(StreamPlan.isSeek(0..119, 120, 120..700, emptySet()) { true })
        assertFalse(StreamPlan.isSeek(0..119, 700, 120..700, emptySet()) { true })
    }

    @Test
    fun readOfMissingPrefetchPieceIsASeek() {
        assertTrue(StreamPlan.isSeek(0..119, 300, 120..700, emptySet()) { false })
        assertTrue(StreamPlan.isSeek(0..119, 120, 120..700, emptySet()) { false })
        assertTrue(StreamPlan.isSeek(0..119, 700, 120..700, emptySet()) { false })
    }

    @Test
    fun readFarOutsideWindowAndPrefetchIsASeek() {
        val startup = setOf(0, 1, 2, 998, 999)
        assertTrue(StreamPlan.isSeek(0..119, 701, 120..700, startup) { true })
        assertTrue(StreamPlan.isSeek(0..119, 850, 120..700, startup) { it in startup })
        assertTrue(StreamPlan.isSeek(300..419, 5, 420..900, startup) { false })
    }

    @Test
    fun seekRaisesOnlyTargetAndNextPiece() {
        val plan = StreamPlan.seekPlan(0..9, 10..19, 500, 5, 1000) { false }
        assertEquals(500..504, plan.window)
        assertEquals(
            listOf(StreamPlan.PieceDeadline(500, 0), StreamPlan.PieceDeadline(501, 300)),
            plan.top
        )
    }

    @Test
    fun seekDefersTheRestOfTheNewWindow() {
        val plan = StreamPlan.seekPlan(0..9, 10..19, 500, 5, 1000) { false }
        assertEquals(listOf(502, 503, 504), plan.deferred)
        // Raised and deferred pieces together are exactly the missing window.
        assertEquals((500..504).toList(), (plan.top.map { it.piece } + plan.deferred).sorted())
    }

    @Test
    fun seekDefersOverlappingOldWindowPiecesInsteadOfKeepingThemTop() {
        // New window 8..12 overlaps the old window/prefetch; piece 9 is downloaded.
        val plan = StreamPlan.seekPlan(0..9, 10..19, 8, 5, 1000) { it == 9 }
        assertEquals(8..12, plan.window)
        // 9 is downloaded: only the target (8, deadline 0) is requested. 10, 11, 12 are deferred.
        assertEquals(listOf(StreamPlan.PieceDeadline(8, 0)), plan.top)
        assertEquals(listOf(10, 11, 12), plan.deferred)
        assertTrue(plan.ignore.none { it in plan.window })
        assertEquals((0..7).toList() + (13..19).toList(), plan.ignore)
    }

    @Test
    fun seekIgnoresOldWindowAndPrefetchExceptDownloadedPieces() {
        val have = setOf(2, 3, 12)
        val plan = StreamPlan.seekPlan(0..9, 10..19, 500, 5, 1000) { it in have }
        assertEquals((0..19).filter { it !in have }, plan.ignore)
    }

    @Test
    fun seekWindowIsClampedToTheLastPiece() {
        val plan = StreamPlan.seekPlan(null, IntRange.EMPTY, 998, 120, 999) { false }
        assertEquals(998..999, plan.window)
        assertEquals(listOf(0, 300), plan.top.map { it.deadlineMs })
        assertTrue(plan.deferred.isEmpty())
        assertTrue(plan.ignore.isEmpty())
    }

    @Test
    fun seekToTheLastPieceHasNoNextPiece() {
        val plan = StreamPlan.seekPlan(null, IntRange.EMPTY, 999, 120, 999) { false }
        assertEquals(listOf(StreamPlan.PieceDeadline(999, 0)), plan.top)
        assertTrue(plan.deferred.isEmpty())
    }

    @Test
    fun seekWithAllWindowPiecesPresentRaisesAndDefersNothing() {
        val plan = StreamPlan.seekPlan(0..9, IntRange.EMPTY, 500, 5, 1000) { it >= 500 }
        assertTrue(plan.top.isEmpty())
        assertTrue(plan.deferred.isEmpty())
        assertEquals((0..9).toList(), plan.ignore)
    }

    @Test
    fun seekFocusIsTargetAtZeroAndNextAtThreeHundred() {
        assertEquals(
            listOf(StreamPlan.PieceDeadline(7, 0), StreamPlan.PieceDeadline(8, 300)),
            StreamPlan.seekFocus(7, 100)
        )
        assertEquals(listOf(StreamPlan.PieceDeadline(100, 0)), StreamPlan.seekFocus(100, 100))
        assertTrue(StreamPlan.seekFocus(101, 100).isEmpty())
        assertTrue(StreamPlan.seekFocus(-1, 100).isEmpty())
    }

    // ---- deferred window release

    @Test
    fun whileSeekingOnlyFocusPiecesAreRaisedEachTick() {
        // Playhead window 500..619, target 500 still missing.
        val raises = StreamPlan.windowRaises(500, 619, 500, 2999)
        assertEquals(listOf(StreamPlan.PieceDeadline(500, 0), StreamPlan.PieceDeadline(501, 300)), raises)
    }

    @Test
    fun afterTheTargetArrivesTheWholeWindowIsRaisedWithTheNormalRamp() {
        val raises = StreamPlan.windowRaises(500, 504, -1, 2999)
        assertEquals((500..504).toList(), raises.map { it.piece })
        assertEquals(listOf(200, 350, 500, 650, 800), raises.map { it.deadlineMs })
    }

    @Test
    fun releaseRestoresWindowAndPrefetchTogether() {
        // Seek to 500 with a 120-piece window: deferred 502..619 until the target arrives.
        val plan = StreamPlan.seekPlan(0..119, 120..700, 500, 120, 2999) { false }
        assertEquals((502..619).toList(), plan.deferred)
        // Release: every deferred piece is in the window raise list and the prefetch region is non-empty again.
        val released = StreamPlan.windowRaises(500, plan.window.last, -1, 2999).map { it.piece }
        assertTrue(released.containsAll(plan.deferred))
        assertTrue(StreamPlan.prefetchRange(500, 120, 2999, 2 * mib, mib.toInt()).let { !it.isEmpty() && it.first == 620 })
    }

    @Test
    fun windowRaisesIsEmptyForAnEmptyWindowWithoutASeek() {
        assertTrue(StreamPlan.windowRaises(10, 9, -1, 100).isEmpty())
    }

    // ---- startup deadlines

    @Test
    fun startupHeadPieceHasDeadlineZeroAndTheRestIncrease() {
        assertEquals(0, StreamPlan.startupDeadlineMs(0))
        assertEquals(100, StreamPlan.startupDeadlineMs(1))
        val pieces = StreamPlan.startupPieces(0, mib.toInt(), 1000 * mib, 2 * mib)
        val deadlines = pieces.indices.map { StreamPlan.startupDeadlineMs(it) }
        assertEquals(0, deadlines.first())
        assertTrue(deadlines.zipWithNext().all { (a, b) -> b > a })
    }

    // ---- diagnostics

    @Test
    fun pendingPieceLineHasPieceBlocksAndPeers() {
        assertEquals(
            "Pending seek piece 1234: blocks finished=3 requested=2 total=176 peers=118",
            StreamPlan.pendingPieceLine("seek", 1234, 3, 2, 176, 118)
        )
    }

    @Test
    fun windowDeadlinesRampNormallyAndStaggerAfterASeek() {
        assertEquals(200, StreamPlan.windowDeadlineMs(0, seeking = false))
        assertEquals(350, StreamPlan.windowDeadlineMs(1, seeking = false))
        assertEquals(0, StreamPlan.windowDeadlineMs(0, seeking = true))
        assertEquals(StreamPlan.SEEK_STAGGER_MS, StreamPlan.windowDeadlineMs(1, seeking = true))
    }

    @Test fun ignoredPieceOutsideWindowAndPrefetchIsAbandoned() {
        assertEquals("superseded", StreamPlan.abandonReason(5, 100..110, 111..200, true, 0))
        assertEquals("superseded", StreamPlan.abandonReason(500, 100..110, IntRange.EMPTY, true, 0))
    }

    @Test fun waitInsideWindowOrPrefetchIsKept() {
        assertEquals(null, StreamPlan.abandonReason(105, 100..110, 111..200, true, 1_000))
        assertEquals(null, StreamPlan.abandonReason(150, 100..110, 111..200, true, 1_000))
    }

    @Test fun wantedPieceIsNeverAbandoned() {
        assertEquals(null, StreamPlan.abandonReason(5, 100..110, 111..200, false, 120_000))
    }

    @Test fun ignoredPieceIsAbandonedAfter45Seconds() {
        assertEquals(null, StreamPlan.abandonReason(105, 100..110, IntRange.EMPTY, true, 45_000))
        assertEquals("ignored-timeout", StreamPlan.abandonReason(105, 100..110, IntRange.EMPTY, true, 45_001))
    }

    @Test fun stalledCountsOnlyInWindowWaits() {
        assertEquals(false, StreamPlan.isStalled(listOf(5 to 60_000L, 500 to 60_000L), 100..110, 1_000))
        assertEquals(false, StreamPlan.isStalled(listOf(5 to 60_000L, 105 to 999L), 100..110, 1_000))
        assertEquals(true, StreamPlan.isStalled(listOf(5 to 60_000L, 105 to 1_000L), 100..110, 1_000))
        assertEquals(false, StreamPlan.isStalled(listOf(105 to 5_000L), null, 1_000))
    }

    // ---- resume

    @Test
    fun resumeOffsetIsProportionalAndNeedsPositionAndDuration() {
        assertEquals(250 * mib, StreamPlan.resumeOffset(1000 * mib, 900_000, 3_600_000))
        assertEquals(1000 * mib - 1, StreamPlan.resumeOffset(1000 * mib, 4_000_000, 3_600_000))
        assertEquals(null, StreamPlan.resumeOffset(1000 * mib, null, 3_600_000))
        assertEquals(null, StreamPlan.resumeOffset(1000 * mib, 0, 3_600_000))
        assertEquals(null, StreamPlan.resumeOffset(1000 * mib, 900_000, null))
        assertEquals(null, StreamPlan.resumeOffset(0, 900_000, 3_600_000))
    }

    @Test
    fun startupSetAndInitialWindowWithoutResume() {
        val pieces = StreamPlan.startupPieces(0, mib.toInt(), 1000 * mib, 2 * mib)
        assertEquals((0..15).toList() + listOf(998, 999), pieces)
        assertEquals(0..119, StreamPlan.firstWindow(0, mib.toInt(), 1000 * mib, 120))
    }

    @Test
    fun resumeAddsTargetAndNextPieceAndMovesTheWindowThere() {
        val startup = StreamPlan.startupPieces(0, mib.toInt(), 1000 * mib, 2 * mib)
        assertEquals(listOf(459, 460), StreamPlan.resumePieces(0, mib.toInt(), 1000 * mib, 459 * mib + 5, startup))
        val window = StreamPlan.firstWindow(0, mib.toInt(), 1000 * mib, 120, 459 * mib + 5)
        assertEquals(459..578, window)
        assertEquals(579, StreamPlan.prefetchRange(window.first, 120, 999, 2 * mib, mib.toInt()).first)
    }

    @Test
    fun resumeStartsLoadingALittleBeforeTheEstimate() {
        // 30 s of video.
        assertEquals(840 * mib, StreamPlan.resumeStart(900 * mib, 2 * mib, 400, mib.toInt()))
        // Early in the film: a third of the way back at most.
        assertEquals(8 * mib, StreamPlan.resumeStart(12 * mib, 2 * mib, 400, mib.toInt()))
        // Few, large pieces: a quarter of the window at most.
        assertEquals(884 * mib, StreamPlan.resumeStart(900 * mib, 2 * mib, 8, 8 * mib.toInt()))
        assertEquals(0L, StreamPlan.resumeStart(0, 2 * mib, 8, mib.toInt()))
    }

    @Test
    fun resumeNearTheEndIsClampedAndNotDuplicated() {
        val startup = StreamPlan.startupPieces(0, mib.toInt(), 1000 * mib, 2 * mib)
        assertTrue(StreamPlan.resumePieces(0, mib.toInt(), 1000 * mib, 1000 * mib - 1, startup).isEmpty())
        assertEquals(999..999, StreamPlan.firstWindow(0, mib.toInt(), 1000 * mib, 120, 1000 * mib - 1))
    }

    @Test
    fun resumeOffsetUsesTheStoredDurationOverTheRuntime() {
        // Runtime 3600 s, real file 3900 s.
        val stored = StreamPlan.resumeDurationMs(3_900_000, 3600)
        assertEquals(3_900_000L, stored)
        assertEquals(300 * mib, StreamPlan.resumeOffset(1300 * mib, 900_000, stored))
    }

    @Test
    fun resumeDurationFallsBackToTheRuntime() {
        assertEquals(3_600_000L, StreamPlan.resumeDurationMs(null, 3600))
        assertEquals(3_600_000L, StreamPlan.resumeDurationMs(-1, 3600))
        assertEquals(null, StreamPlan.resumeDurationMs(-1, null))
        assertEquals(null, StreamPlan.resumeDurationMs(null, 0))
    }

    @Test
    fun readyIgnoresResumePieces() {
        val startup = StreamPlan.startupPieces(0, mib.toInt(), 1000 * mib, 2 * mib)
        val resume = StreamPlan.resumePieces(0, mib.toInt(), 1000 * mib, 459 * mib, startup)
        assertTrue(resume.none { it in startup })
        assertTrue(StreamPlan.isReady(startup) { it !in resume })
    }

    // ---- stuck-piece kick

    @Test
    fun stuckIncompletePieceIsKicked() {
        assertTrue(StreamPlan.shouldKick(241, 241, 242, 2_000, Long.MAX_VALUE))
        assertTrue(StreamPlan.shouldKick(116, 116, 128, 5_000, 3_000)) // 12 missing = 128 / 10
        assertTrue(StreamPlan.shouldKick(12, 12, 16, 5_000, 3_000)) // 4 missing: the floor
    }

    @Test
    fun noKickUnlessStartedAndNearlyComplete() {
        assertFalse(StreamPlan.shouldKick(0, 0, 128, 9_000, Long.MAX_VALUE))
        assertFalse(StreamPlan.shouldKick(0, 0, 4, 9_000, Long.MAX_VALUE))
        assertFalse(StreamPlan.shouldKick(115, 115, 128, 9_000, Long.MAX_VALUE))
        assertFalse(StreamPlan.shouldKick(11, 11, 16, 9_000, Long.MAX_VALUE))
    }

    @Test
    fun noKickWhileProgressingCompleteTooSoonOrRecentlyKicked() {
        assertFalse(StreamPlan.shouldKick(236, 241, 242, 2_000, Long.MAX_VALUE))
        assertFalse(StreamPlan.shouldKick(242, 242, 242, 9_000, Long.MAX_VALUE))
        assertFalse(StreamPlan.shouldKick(241, 241, 242, 1_999, Long.MAX_VALUE))
        assertFalse(StreamPlan.shouldKick(241, 241, 242, 9_000, 2_999))
        assertFalse(StreamPlan.shouldKick(0, 0, 0, 9_000, Long.MAX_VALUE))
    }

    // ---- stall focus

    @Test
    fun kicksAreDisabled() {
        assertFalse(StreamPlan.KICKS_ENABLED)
    }

    @Test
    fun stallTargetIsTheOldestOverdueWaitInTheWindow() {
        val waits = listOf(101 to 2_500L, 103 to 9_000L, 500 to 20_000L, 104 to 1_000L)
        assertEquals(103, StreamPlan.stallTarget(waits, 100..130) { false })
        assertEquals(101, StreamPlan.stallTarget(waits, 100..130) { it == 103 })
    }

    @Test
    fun noStallTargetAtTwoSecondsOrWithoutAWindow() {
        assertEquals(null, StreamPlan.stallTarget(listOf(101 to 2_000L), 100..130) { false })
        assertEquals(null, StreamPlan.stallTarget(listOf(101 to 9_000L), null) { false })
    }

    @Test
    fun stallFocusStaggersTheNextTwoAndDropsDeadlinesOnTheRest() {
        val plan = StreamPlan.stallFocusPlan(10, (10..15).toList(), IntRange.EMPTY, { it == 11 }, { false })
        assertEquals(
            listOf(StreamPlan.PieceDeadline(10, 0), StreamPlan.PieceDeadline(12, 300), StreamPlan.PieceDeadline(13, 600)),
            plan.top
        )
        assertEquals(listOf(14, 15), plan.noDeadline)
    }

    @Test
    fun stallFocusKeepsEarlierWindowPiecesWithoutADeadline() {
        val plan = StreamPlan.stallFocusPlan(12, (10..15).toList(), IntRange.EMPTY, { false }, { false })
        assertEquals(listOf(12, 13, 14), plan.top.map { it.piece })
        assertEquals(listOf(10, 11, 15), plan.noDeadline)
    }

    @Test
    fun stallFocusIgnoresOnlyUntouchedPrefetchPieces() {
        val plan = StreamPlan.stallFocusPlan(
            10, (10..12).toList(), 13..18,
            have = { it == 13 }, hasBlocks = { it == 14 }, keep = setOf(15)
        )
        assertEquals(listOf(16, 17, 18), plan.ignore)
    }

    @Test
    fun stallFocusFollowsStartupOrderWhileBuffering() {
        // Head 0..1, tail 99, then the first window (overlapping the head).
        val wanted = listOf(0, 1, 99) + (0..4)
        val plan = StreamPlan.stallFocusPlan(1, wanted, IntRange.EMPTY, { it == 0 }, { false })
        assertEquals(listOf(1, 99, 2), plan.top.map { it.piece })
        assertEquals(listOf(3, 4), plan.noDeadline)
        assertTrue(plan.ignore.isEmpty())
    }

    @Test
    fun blockDiagLineCapsPeersAtFive() {
        val peers = (1..7).map { "10.0.0.$it:6881" to (if (it == 2) null else it * 1024) }
        assertEquals(
            "Block diag piece 606: none=0 requested=2 writing=1 finished=248 | peers: 10.0.0.1:6881=1KB/s," +
                "10.0.0.2:6881=?,10.0.0.3:6881=3KB/s,10.0.0.4:6881=4KB/s,10.0.0.5:6881=5KB/s",
            StreamPlan.blockDiagLine(606, 0, 2, 1, 248, peers)
        )
        assertTrue(StreamPlan.blockDiagLine(1, 4, 0, 0, 0, emptyList()).endsWith("peers: none"))
    }

    // ---- slow-peer eviction

    private fun held(peer: String, count: Int = 1, piece: Int = 7) = List(count) { StreamPlan.HeldBlock(peer, piece) }

    private fun evict(
        blocks: List<StreamPlan.HeldBlock>,
        rates: Map<String, Long>,
        totalRate: Long = 0,
        peers: Int = 100,
        recent: Int = 0
    ) = StreamPlan.evictionCandidates(blocks, rates, totalRate, peers, recent)

    @Test fun peerKeyAndIpStripSchemePortAndBrackets() {
        assertEquals("1.2.3.4:6881", StreamPlan.peerKey("tcp://1.2.3.4:6881"))
        assertEquals("1.2.3.4", StreamPlan.peerIp("1.2.3.4:6881"))
        assertEquals("2001:db8::1", StreamPlan.peerIp(StreamPlan.peerKey("tcp://[2001:db8::1]:6881")))
    }

    @Test fun slowHolderIsEvictedWithItsBlockCountAndPiece() {
        val result = evict(held("1.1.1.1:1", 3, piece = 7) + held("1.1.1.1:1", 1, piece = 8), mapOf("1.1.1.1:1" to 5_000L))
        assertEquals(listOf(StreamPlan.Eviction("1.1.1.1:1", 5_000L, 3, 7)), result)
    }

    @Test fun thresholdIsTwoPercentOfTotalClampedToSixteenAndFortyEightKb() {
        val blocks = held("1.1.1.1:1", 8)
        assertTrue(evict(blocks, mapOf("1.1.1.1:1" to 16L * 1024)).isEmpty())
        assertEquals(1, evict(blocks, mapOf("1.1.1.1:1" to 16L * 1024 - 1)).size)
        // 2 % of 1.5 MB/s = 30 000 B/s.
        assertEquals(1, evict(blocks, mapOf("1.1.1.1:1" to 29_999L), totalRate = 1_500_000L).size)
        assertTrue(evict(blocks, mapOf("1.1.1.1:1" to 30_000L), totalRate = 1_500_000L).isEmpty())
        // 2 % of 5 MB/s would be 100 KB/s: capped at 48 KB/s.
        assertEquals(1, evict(blocks, mapOf("1.1.1.1:1" to 48L * 1024 - 1), totalRate = 5_000_000L).size)
        assertTrue(evict(blocks, mapOf("1.1.1.1:1" to 48L * 1024), totalRate = 5_000_000L).isEmpty())
    }

    @Test fun fastPeerIsKeptHoweverManyBlocksItHolds() {
        assertTrue(evict(held("1.1.1.1:1", 100), mapOf("1.1.1.1:1" to 1_000_000L)).isEmpty())
    }

    @Test fun normalRulesNeedTwelvePeers() {
        val rates = mapOf("1.1.1.1:1" to 1_000L)
        assertTrue(evict(held("1.1.1.1:1"), rates, peers = 11).isEmpty())
        assertEquals(1, evict(held("1.1.1.1:1"), rates, peers = 12).size)
    }

    @Test fun atMostSixPerWindowSlowestFirst() {
        val peers = (1..8).map { "10.0.0.$it:1" }
        val blocks = peers.flatMap { held(it) }
        val rates = peers.mapIndexed { i, p -> p to (8 - i) * 1_000L }.toMap()
        assertEquals(peers.reversed().take(6), evict(blocks, rates).map { it.peer })
        assertEquals(peers.reversed().take(1), evict(blocks, rates, recent = 5).map { it.peer })
        assertTrue(evict(blocks, rates, recent = 6).isEmpty())
    }

    @Test fun holderAboutToFinishIsKept() {
        // Threshold 40 KB/s (2 % of 2 MB/s). 2 blocks at 30 KB/s arrive in ~1.1 s; 8 blocks take ~4.4 s.
        val rates = mapOf("1.1.1.1:1" to 30_000L, "2.2.2.2:1" to 30_000L)
        val result = evict(held("1.1.1.1:1", 2) + held("2.2.2.2:1", 8), rates, totalRate = 2_000_000L)
        assertEquals(listOf("2.2.2.2:1"), result.map { it.peer })
    }

    @Test fun longestDelayFirst() {
        // 0 B/s never delivers; then 16 blocks at 36 KB/s (~7 s) before 4 blocks at 10 KB/s (~6.5 s).
        val rates = mapOf("1.1.1.1:1" to 36_000L, "2.2.2.2:1" to 10_000L, "3.3.3.3:1" to 0L)
        val result = evict(held("1.1.1.1:1", 16) + held("2.2.2.2:1", 4) + held("3.3.3.3:1"), rates, totalRate = 2_000_000L)
        assertEquals(listOf("3.3.3.3:1", "1.1.1.1:1", "2.2.2.2:1"), result.map { it.peer })
    }

    @Test fun holderWithUnknownRateIsKept() {
        assertTrue(evict(held("1.1.1.1:1"), emptyMap()).isEmpty())
    }

    @Test fun addressWithAFastConnectionIsNeverEvicted() {
        val rates = mapOf("1.1.1.1:1" to 1_000L, "1.1.1.1:2" to 1_000_000L)
        assertTrue(evict(held("1.1.1.1:1"), rates).isEmpty())
    }

    // ---- startup head cap

    @Test fun startupHeadIsCappedForAFilmWithAnOverestimatedBitrate() {
        val size = 2560 * mib
        val piece = 512 * 1024
        val pieces = StreamPlan.startupPieces(0, piece, size, StreamPlan.bytesPerSec(size, 24 * 60))
        val total = (size / piece).toInt()
        assertEquals((0..31).toList() + (total - 4 until total).toList(), pieces)
    }

    @Test fun startupHeadIsAtLeastOnePiece() {
        val pieces = StreamPlan.startupPieces(0, (32 * mib).toInt(), 1000 * 32 * mib, 2 * mib)
        assertEquals(listOf(0, 999), pieces)
    }

    @Test fun runtimeThatImpliesOverTenMibPerSecondIsUnknown() {
        assertEquals(null, StreamPlan.plausibleRuntime(2560 * mib, 200))
        // A 60 GiB, 2 h 4K remux (~8.5 MiB/s) keeps its runtime.
        assertEquals(7200, StreamPlan.plausibleRuntime(60L * 1024 * mib, 7200))
        assertEquals(1280, StreamPlan.plausibleRuntime(2560 * mib, 1280))
        assertEquals(null, StreamPlan.plausibleRuntime(mib, null))
        assertEquals(null, StreamPlan.plausibleRuntime(mib, 0))
    }

    // ---- small-swarm eviction

    private val slow = "1.1.1.1:1"
    private fun swarm(slowRate: Long, otherRate: Long = 200L * 1024) =
        mapOf(slow to slowRate, "9.9.9.9:1" to otherRate)

    private fun evictSmall(rates: Map<String, Long>, blocks: Int = 4, peers: Int = 5, recent: Int = 0) =
        StreamPlan.evictionCandidates(
            List(blocks) { StreamPlan.HeldBlock(slow, 7) }, rates, 400L * 1024, peers, recent
        )

    @Test fun smallSwarmEvictsAVerySlowHolder() {
        assertEquals(listOf(slow), evictSmall(swarm(8L * 1024)).map { it.peer })
        assertEquals(1, evictSmall(swarm(2_000L), peers = 4).size)
    }

    @Test fun smallSwarmKeepsTheHolderUnlessEveryConditionHolds() {
        assertTrue(evictSmall(swarm(8L * 1024 + 1)).isEmpty())
        // 2 blocks at 8 KB/s are exactly 4 s away.
        assertTrue(evictSmall(swarm(8L * 1024), blocks = 2).isEmpty())
        assertTrue(evictSmall(swarm(2_000L, otherRate = 200L * 1024 - 1)).isEmpty())
        assertTrue(evictSmall(swarm(2_000L), peers = 3).isEmpty())
    }

    @Test fun smallSwarmAllowsTwoEvictionsPerWindow() {
        val peers = (1..3).map { "$it.$it.$it.$it:1" }
        val rates = peers.associateWith { 1_000L } + ("9.9.9.9:1" to 300L * 1024)
        val blocks = peers.map { StreamPlan.HeldBlock(it, 1) }
        fun run(recent: Int) = StreamPlan.evictionCandidates(blocks, rates, 300L * 1024, 6, recent).size
        assertEquals(2, run(0))
        assertEquals(1, run(1))
        assertEquals(0, run(2))
    }

    // ---- prefetch gate, playhead, last-block rescue, stall latch

    @Test fun prefetchWaitsForSixtyPercentOfTheWindow() {
        assertFalse(StreamPlan.prefetchAllowed(10..19) { it < 15 })
        assertTrue(StreamPlan.prefetchAllowed(10..19) { it < 16 })
        assertTrue(StreamPlan.prefetchAllowed(10..19) { it >= 14 })
        assertFalse(StreamPlan.prefetchAllowed(IntRange.EMPTY) { true })
    }

    @Test fun downloadedStartupReadOutsideTheWindowKeepsThePlayhead() {
        assertFalse(StreamPlan.movesPlayhead(0..9, 500, setOf(0, 500)) { true })
        assertTrue(StreamPlan.movesPlayhead(0..9, 500, setOf(0, 500)) { false })
        assertTrue(StreamPlan.movesPlayhead(0..9, 5, setOf(5)) { true })
        assertTrue(StreamPlan.movesPlayhead(0..9, 300, setOf(0, 500)) { true })
    }

    @Test fun jumpingBackToTheStartFetchesOnFromTheFirstMissingPiece() {
        val startup = setOf(0, 1, 2, 999)
        assertEquals(3, StreamPlan.jumpTarget(400..409, 0, startup, 10, 999) { it in startup })
        // Played from the start before: the hole is further on.
        assertEquals(7, StreamPlan.jumpTarget(400..409, 1, startup, 10, 999) { it < 7 })
        // All there for now: the reads get there by themselves.
        assertNull(StreamPlan.jumpTarget(400..409, 0, startup, 10, 999) { true })
        // Already being fetched.
        assertNull(StreamPlan.jumpTarget(0..9, 0, startup, 10, 999) { it in startup })
        // Not at the start: an ordinary seek.
        assertNull(StreamPlan.jumpTarget(400..409, 200, startup, 10, 999) { it in startup })
        // The end of the file.
        assertNull(StreamPlan.jumpTarget(400..409, 999, startup, 10, 999) { it in startup })
    }

    private val rescueRates = mapOf("1.1.1.1:1" to 6L * 1024, "2.2.2.2:1" to 500L * 1024)

    private fun rescue(clock: StreamPlan.RescueClock, now: Long, none: Int = 0, peer: String = "1.1.1.1:1") =
        StreamPlan.lastBlockRescue(
            listOf(StreamPlan.UrgentPiece(55, none, listOf(peer))), clock, now, rescueRates, 20, 0
        ).map { it.peer }

    @Test fun slowHolderOfTheLastBlockGoesAfterOneSecond() {
        val clock = StreamPlan.RescueClock()
        assertTrue(rescue(clock, 0).isEmpty())
        assertTrue(rescue(clock, 1_000).isEmpty())
        assertEquals(listOf("1.1.1.1:1"), rescue(clock, 1_001))
    }

    @Test fun noRescueForAFastHolderOrWithUnrequestedBlocks() {
        val fast = StreamPlan.RescueClock()
        rescue(fast, 0, peer = "2.2.2.2:1")
        assertTrue(rescue(fast, 5_000, peer = "2.2.2.2:1").isEmpty())
        val open = StreamPlan.RescueClock()
        rescue(open, 0, none = 3)
        assertTrue(rescue(open, 5_000, none = 3).isEmpty())
    }

    // ---- wait-based rescue

    /** Piece 70 held by [peer] (`blocks` blocks), [availability] peers have it; both holders are 56 KB/s peers. */
    private fun waited(
        clock: StreamPlan.RescueClock,
        now: Long,
        blocks: Int = 1,
        availability: Int = 5,
        peer: String = "3.3.3.3:1",
        peerCount: Int = 20,
        recent: Int = 0,
        rates: Map<String, Long> = mapOf("3.3.3.3:1" to 56L * 1024, "2.2.2.2:1" to 10L * 1024)
    ) = StreamPlan.lastBlockRescue(
        listOf(StreamPlan.UrgentPiece(70, 0, List(blocks) { peer }, availability)), clock, now, rates, peerCount, recent
    )

    @Test fun holderOfTheSameBlocksGoesAfterOnePointFiveSecondsWhateverItsRate() {
        val clock = StreamPlan.RescueClock()
        assertTrue(waited(clock, 0).isEmpty())
        assertTrue(waited(clock, 1_499).isEmpty())
        val out = waited(clock, 1_500)
        assertEquals(listOf("3.3.3.3:1"), out.map { it.peer })
        assertTrue(out.single().waited)
        assertEquals(70, out.single().piece)
    }

    @Test fun waitRescueNeedsAnotherConnectedPeerWithThePiece() {
        // availability counts the holder: 1 = only the holder has it, 2 = one other peer does
        val alone = StreamPlan.RescueClock()
        waited(alone, 0, availability = 1)
        assertTrue(waited(alone, 5_000, availability = 1).isEmpty())
        val unknown = StreamPlan.RescueClock()
        waited(unknown, 0, availability = -1)
        assertTrue(waited(unknown, 5_000, availability = -1).isEmpty())
        val other = StreamPlan.RescueClock()
        waited(other, 0, availability = 2)
        assertEquals(1, waited(other, 5_000, availability = 2).size)
    }

    @Test fun holderingMoreThanOnePieceBlockStillCountsOnlyOneHolderAmongTheHavers() {
        // 2 blocks held by the one peer, 2 peers have the piece in total (holder + one other)
        val clock = StreamPlan.RescueClock()
        waited(clock, 0, blocks = 2, availability = 2)
        assertEquals(1, waited(clock, 2_000, blocks = 2, availability = 2).size)
        val none = StreamPlan.RescueClock()
        waited(none, 0, blocks = 2, availability = 1)
        assertTrue(waited(none, 2_000, blocks = 2, availability = 1).isEmpty())
    }

    @Test fun aHolderThatDeliversAFinishedBlockRestartsItsWait() {
        val clock = StreamPlan.RescueClock()
        waited(clock, 0, blocks = 4)
        assertTrue(waited(clock, 1_400, blocks = 4).isEmpty())
        assertTrue(waited(clock, 1_600, blocks = 3).isEmpty()) // delivered one: the 1.5 s start over
        assertTrue(waited(clock, 3_000, blocks = 3).isEmpty())
        assertEquals(1, waited(clock, 3_100, blocks = 3).size)
    }

    @Test fun waitRescueKeepsTheSwarmSizeAndQuotaLimits() {
        val tiny = StreamPlan.RescueClock()
        waited(tiny, 0, peerCount = 3)
        assertTrue(waited(tiny, 5_000, peerCount = 3).isEmpty())
        val spent = StreamPlan.RescueClock()
        waited(spent, 0, peerCount = 20)
        assertTrue(waited(spent, 5_000, peerCount = 20, recent = StreamPlan.EVICT_MAX_PER_WINDOW).isEmpty())
        val smallSwarm = StreamPlan.RescueClock()
        waited(smallSwarm, 0, peerCount = 8)
        assertTrue(waited(smallSwarm, 5_000, peerCount = 8, recent = StreamPlan.SMALL_SWARM_MAX_PER_WINDOW).isEmpty())
    }

    @Test fun waitRescueIgnoresPiecesWithUnrequestedBlocksAndTooManyHeldBlocks() {
        val open = StreamPlan.RescueClock()
        fun run(c: StreamPlan.RescueClock, none: Int, blocks: Int, now: Long) = StreamPlan.lastBlockRescue(
            listOf(StreamPlan.UrgentPiece(70, none, List(blocks) { "3.3.3.3:1" }, 5)), c, now,
            mapOf("3.3.3.3:1" to 56L * 1024), 20, 0
        )
        run(open, 2, 2, 0)
        assertTrue(run(open, 2, 2, 5_000).isEmpty())
        val many = StreamPlan.RescueClock()
        run(many, 0, StreamPlan.RESCUE_MAX_BLOCKS + 1, 0)
        assertTrue(run(many, 0, StreamPlan.RESCUE_MAX_BLOCKS + 1, 5_000).isEmpty())
    }

    @Test fun waitRescueNeedsTheHolderToBeConnected() {
        val clock = StreamPlan.RescueClock()
        waited(clock, 0)
        assertTrue(waited(clock, 5_000, rates = mapOf("2.2.2.2:1" to 10_000L)).isEmpty())
    }

    @Test fun slowPathStaysTheFasterOne() {
        // 6 KB/s holder with a healthy swarm: gone after ~1 s, long before the 1.5 s wait, and not flagged as waited
        val clock = StreamPlan.RescueClock()
        fun run(now: Long) = StreamPlan.lastBlockRescue(
            listOf(StreamPlan.UrgentPiece(55, 0, listOf("1.1.1.1:1"), 1)), clock, now, rescueRates, 20, 0
        )
        run(0)
        val out = run(1_001)
        assertEquals(listOf("1.1.1.1:1"), out.map { it.peer })
        assertFalse(out.single().waited)
    }

    @Test fun waitRescueEvictsOneHolderPerAddress() {
        val clock = StreamPlan.RescueClock()
        val rates = mapOf("3.3.3.3:1" to 56L * 1024, "3.3.3.3:2" to 40L * 1024, "2.2.2.2:1" to 10L * 1024)
        fun run(now: Long) = StreamPlan.lastBlockRescue(
            listOf(StreamPlan.UrgentPiece(70, 0, listOf("3.3.3.3:1", "3.3.3.3:2"), 6)), clock, now, rates, 20, 0
        )
        run(0)
        assertEquals(listOf("3.3.3.3:2"), run(2_000).map { it.peer })
    }

    @Test fun clearResetsEveryRescueClock() {
        val clock = StreamPlan.RescueClock()
        waited(clock, 0)
        clock.clear()
        assertTrue(clock.fullSince.isEmpty() && clock.heldSince.isEmpty() && clock.holdState.isEmpty())
        assertTrue(waited(clock, 5_000).isEmpty()) // counting from scratch
    }

    @Test fun stalledLatchesOnOneReadUntilItIsServed() {
        fun wait(id: Long, age: Long) = StreamPlan.Wait(id, 105, age)
        assertEquals(null, StreamPlan.stalledWait(null, listOf(wait(1, 999)), 100..110, 1_000))
        assertEquals(1L, StreamPlan.stalledWait(null, listOf(wait(1, 1_000)), 100..110, 1_000))
        assertEquals(1L, StreamPlan.stalledWait(1L, listOf(wait(1, 1_500)), 200..210, 1_000))
        assertEquals(null, StreamPlan.stalledWait(1L, listOf(wait(2, 100)), 100..110, 1_000))
    }
}

