package com.shinibourne.dutchman.data.torrent

/** Pure helpers for time-based buffering: bitrate estimate, read-ahead window, start condition. */
object StreamPlan {
    const val DEFAULT_BYTES_PER_SEC = 2L * 1024 * 1024
    const val START_SECONDS = 10
    /** Upper bound of the startup head, whatever the bitrate estimate says. */
    const val MAX_HEAD_BYTES = 16L * 1024 * 1024
    const val WINDOW_SECONDS = 60
    const val TAIL_BYTES = 2L * 1024 * 1024
    const val MIN_WINDOW_PIECES = 8
    const val MAX_WINDOW_PIECES = 256
    const val PREFETCH_SECONDS = 600
    const val NO_PEER_TIMEOUT_MS = 120_000L

    /** fileSize / runtime; [DEFAULT_BYTES_PER_SEC] when the runtime or size is unknown. */
    fun bytesPerSec(fileSize: Long, runtimeSeconds: Int?): Long {
        if (runtimeSeconds == null || runtimeSeconds <= 0 || fileSize <= 0) return DEFAULT_BYTES_PER_SEC
        return maxOf(1L, fileSize / runtimeSeconds)
    }

    /** Above this average bitrate the runtime is assumed wrong (4K remuxes run ~6–9 MiB/s). */
    const val MAX_PLAUSIBLE_BYTES_PER_SEC = 10L * 1024 * 1024
    /**
     * [runtimeSeconds], or null (unknown) when the file would then need more than [MAX_PLAUSIBLE_BYTES_PER_SEC]: the
     * runtime likely belongs to something shorter (an episode runtime on a film-length file).
     */
    fun plausibleRuntime(fileSize: Long, runtimeSeconds: Int?): Int? =
        runtimeSeconds?.takeIf { it > 0 && fileSize / it <= MAX_PLAUSIBLE_BYTES_PER_SEC }

    /** ~[WINDOW_SECONDS] of video in pieces, clamped to [MIN_WINDOW_PIECES]..[MAX_WINDOW_PIECES]. */
    fun windowPieces(bytesPerSec: Long, pieceLength: Int): Int {
        if (pieceLength <= 0) return MIN_WINDOW_PIECES
        val pieces = (bytesPerSec * WINDOW_SECONDS + pieceLength - 1) / pieceLength
        return pieces.coerceIn(MIN_WINDOW_PIECES.toLong(), MAX_WINDOW_PIECES.toLong()).toInt()
    }

    /**
     * Background-fill region: from the end of the read-ahead window up to ~[PREFETCH_SECONDS] of video
     * ahead of [firstPiece] (the playhead's piece), clamped to [lastPiece]. Empty when there is none.
     */
    fun prefetchRange(
        firstPiece: Int,
        windowPieces: Int,
        lastPiece: Int,
        bytesPerSec: Long,
        pieceLength: Int
    ): IntRange {
        if (pieceLength <= 0) return IntRange.EMPTY
        val horizon = ((bytesPerSec * PREFETCH_SECONDS + pieceLength - 1) / pieceLength)
            .coerceAtMost(Int.MAX_VALUE.toLong() / 2).toInt()
        val start = firstPiece + windowPieces
        val end = minOf(lastPiece.toLong(), firstPiece.toLong() + horizon).toInt()
        return if (start > end) IntRange.EMPTY else start..end
    }

    /** Prefetch stays off until this share of the window is downloaded, so it never competes with the window. */
    const val PREFETCH_MIN_WINDOW_PERCENT = 60

    /** Whether at least [PREFETCH_MIN_WINDOW_PERCENT] % of the [window]'s pieces (anywhere in it) are present. */
    fun prefetchAllowed(window: IntRange, have: (Int) -> Boolean): Boolean =
        !window.isEmpty() &&
            window.count(have) * 100L >= (window.last - window.first + 1L) * PREFETCH_MIN_WINDOW_PERCENT

    /**
     * False for a read of a downloaded [startupPieces] piece outside the [window] (the player reading the header or
     * the index at the tail): sliding the window there would drop the real window to IGNORE until the next read.
     */
    fun movesPlayhead(window: IntRange?, first: Int, startupPieces: Set<Int>, have: (Int) -> Boolean): Boolean =
        window == null || window.isEmpty() || first in window || first !in startupPieces || !have(first)

    /**
     * Where to go on fetching after the viewer jumped to piece [first] of the start of the file: the first missing
     * piece after it. Only that start is downloaded when playback began elsewhere, and reading it moves nothing (see
     * [movesPlayhead]), so without this the next piece is asked for when the player has run dry.
     * Null when the reads themselves take care of it.
     */
    fun jumpTarget(
        window: IntRange?, first: Int, startupPieces: Set<Int>, windowPieces: Int, lastPiece: Int, have: (Int) -> Boolean
    ): Int? {
        if (movesPlayhead(window, first, startupPieces, have)) return null
        val end = minOf(first.toLong() + windowPieces, lastPiece.toLong()).toInt()
        return (first..end).firstOrNull { !have(it) }?.takeIf { window == null || it !in window }
    }

    /** Torrent piece indices covering file bytes [startOffset, endOffset] (inclusive). */
    fun pieceRange(fileStartInTorrent: Long, pieceLength: Int, startOffset: Long, endOffset: Long): IntRange {
        val first = ((fileStartInTorrent + startOffset.coerceAtLeast(0)) / pieceLength).toInt()
        val last = ((fileStartInTorrent + endOffset.coerceAtLeast(0)) / pieceLength).toInt()
        return first..maxOf(first, last)
    }

    /**
     * Estimated file offset of [startPositionMs], assuming a constant bitrate over [durationMs]. Null when there is
     * no resume position or the duration or size is unknown.
     */
    fun resumeOffset(fileSize: Long, startPositionMs: Long?, durationMs: Long?): Long? {
        if (fileSize <= 0 || startPositionMs == null || startPositionMs <= 0) return null
        if (durationMs == null || durationMs <= 0) return null
        return (fileSize.toDouble() * startPositionMs / durationMs).toLong().coerceIn(0L, fileSize - 1)
    }

    /**
     * Where loading starts for a resume estimated at [offset]: a little before it. The estimate is often too far in
     * (quiet opening scenes take less than their share of the file) and the player starts at a key frame before the
     * position; anything ahead of the window's start is a slow seek. At most a third of the way back, and a quarter
     * of the window, so the estimated spot stays well inside it.
     */
    fun resumeStart(offset: Long, bytesPerSec: Long, windowPieces: Int, pieceLength: Int): Long =
        offset - minOf(bytesPerSec * RESUME_LEAD_SECONDS, offset / 3, windowPieces.toLong() * pieceLength / 4)

    private const val RESUME_LEAD_SECONDS = 30L

    /** The stored playback duration; the TMDB runtime (often shorter than the file) only when there is none. */
    fun resumeDurationMs(storedDurationMs: Long?, runtimeSeconds: Int?): Long? =
        storedDurationMs?.takeIf { it > 0 } ?: runtimeSeconds?.takeIf { it > 0 }?.let { it * 1000L }

    /**
     * The start condition: head pieces (~[START_SECONDS] of video, at most [MAX_HEAD_BYTES]) in order, then tail pieces (last [TAIL_BYTES]).
     * No duplicates.
     */
    fun startupPieces(fileStartInTorrent: Long, pieceLength: Int, fileSize: Long, bytesPerSec: Long): List<Int> {
        if (fileSize <= 0) return emptyList()
        val headBytes = (bytesPerSec * START_SECONDS).coerceAtMost(MAX_HEAD_BYTES).coerceIn(1L, fileSize)
        val head = pieceRange(fileStartInTorrent, pieceLength, 0, headBytes - 1)
        val tailStart = maxOf(0L, fileSize - TAIL_BYTES)
        val tail = pieceRange(fileStartInTorrent, pieceLength, tailStart, fileSize - 1)
        return (head.toList() + tail.toList()).distinct()
    }

    /**
     * The piece at [resumeOffset] and the one after it, minus those already in [startupPieces]. Requested at start,
     * but not part of the start condition: the player reads the header and index before it seeks there.
     */
    fun resumePieces(
        fileStartInTorrent: Long,
        pieceLength: Int,
        fileSize: Long,
        resumeOffset: Long?,
        startupPieces: List<Int>
    ): List<Int> {
        if (fileSize <= 0 || resumeOffset == null) return emptyList()
        val target = pieceRange(fileStartInTorrent, pieceLength, resumeOffset, resumeOffset).first
        val last = pieceRange(fileStartInTorrent, pieceLength, fileSize - 1, fileSize - 1).first
        return listOf(target, target + 1).filter { it <= last && it !in startupPieces }
    }

    /** libtorrent piece priority values (IGNORE = 0, LOW = 1, TOP = 7). */
    const val PIECE_PRIORITY_IGNORE = 0
    const val PIECE_PRIORITY_LOW = 1
    const val PIECE_PRIORITY_TOP = 7

    /** Deadline spacing between consecutive window pieces right after a seek. */
    const val SEEK_STAGGER_MS = 300
    /** Below this many connected peers a seek (and metadata arrival) forces a tracker + DHT re-announce. */
    const val MIN_PEERS_BEFORE_REANNOUNCE = 5

    /**
     * The read-ahead window as it stands when playback starts: [windowPieces] pieces from the piece at
     * [startOffset] (0 unless resuming), clamped to the file's last piece.
     */
    fun firstWindow(fileStartInTorrent: Long, pieceLength: Int, fileSize: Long, windowPieces: Int, startOffset: Long = 0): IntRange {
        if (fileSize <= 0 || pieceLength <= 0) return IntRange.EMPTY
        val file = pieceRange(fileStartInTorrent, pieceLength, 0, fileSize - 1)
        val start = pieceRange(fileStartInTorrent, pieceLength, startOffset, startOffset).first.coerceIn(file.first, file.last)
        val end = minOf(start.toLong() + windowPieces.coerceAtLeast(1) - 1, file.last.toLong()).toInt()
        return start..end
    }

    /**
     * Piece priorities to apply in ONE `prioritizePieces` call once metadata is known. Nothing the player will
     * need soon is IGNORE, so the torrent cannot count as "finished" (and shed its seeds) while it streams:
     * - [startupPieces] and the [firstWindow]: TOP
     * - [prefetch]: LOW
     * - everything else (other files, the rest of the selected file): IGNORE
     * Everything is clamped to [filePieceRange] and to the torrent's pieces. TOP wins over LOW.
     */
    fun initialPiecePriorities(
        numPieces: Int,
        filePieceRange: IntRange,
        startupPieces: List<Int>,
        firstWindow: IntRange = IntRange.EMPTY,
        prefetch: IntRange = IntRange.EMPTY
    ): IntArray {
        val out = IntArray(maxOf(numPieces, 0)) { PIECE_PRIORITY_IGNORE }
        for (p in prefetch) {
            if (p in out.indices && p in filePieceRange) out[p] = PIECE_PRIORITY_LOW
        }
        for (p in firstWindow) {
            if (p in out.indices && p in filePieceRange) out[p] = PIECE_PRIORITY_TOP
        }
        for (p in startupPieces) {
            if (p in out.indices && p in filePieceRange) out[p] = PIECE_PRIORITY_TOP
        }
        return out
    }

    /** Deadline (ms) of the [indexInWindow]-th window piece: staggered right after a seek, the usual ramp otherwise. */
    fun windowDeadlineMs(indexInWindow: Int, seeking: Boolean): Int =
        if (seeking) indexInWindow * SEEK_STAGGER_MS else 200 + indexInWindow * 150

    /**
     * A read at [first] is a seek (full re-plan) only when a window exists and the piece lies outside it, except:
     * - a downloaded piece inside the [prefetch] region: the window just slides there (a missing one is a seek,
     *   or it would stay at LOW priority while the player waits for it)
     * - a downloaded [startupPieces] piece (head/tail): players read the index/cues at the tail and then jump back
     *   to the start while buffering; that must not drop the first window and prefetch.
     */
    fun isSeek(
        window: IntRange?,
        first: Int,
        prefetch: IntRange = IntRange.EMPTY,
        startupPieces: Set<Int> = emptySet(),
        have: (Int) -> Boolean = { false }
    ): Boolean {
        if (window == null || window.isEmpty() || first in window) return false
        if ((first in prefetch || first in startupPieces) && have(first)) return false
        return true
    }

    /** A piece to raise to TOP with its deadline in ms. */
    data class PieceDeadline(val piece: Int, val deadlineMs: Int)

    /**
     * Re-plan after a seek to [target]. Only the target piece (TOP, deadline 0) and the one after it (TOP,
     * deadline [SEEK_STAGGER_MS]) are requested, so every peer slot works on the piece the player is blocked on.
     * - [ignore]: pieces of the old window and old prefetch region that are not downloaded and not in the new window.
     * - [top]: the missing focus pieces with their deadlines.
     * - [deferred]: the rest of the new window (not downloaded): IGNORE until the target arrives, then
     *   [windowRaises] raises them with the normal ramp. No prefetch is planned meanwhile either.
     */
    data class SeekPlan(
        val window: IntRange,
        val ignore: List<Int>,
        val top: List<PieceDeadline>,
        val deferred: List<Int>
    )

    fun seekPlan(
        oldWindow: IntRange?,
        oldPrefetch: IntRange,
        target: Int,
        windowPieces: Int,
        lastPiece: Int,
        have: (Int) -> Boolean
    ): SeekPlan {
        val end = minOf(target.toLong() + windowPieces.coerceAtLeast(1) - 1, lastPiece.toLong()).toInt()
        val window = target..maxOf(target, end)
        val ignore = LinkedHashSet<Int>()
        oldWindow?.let { for (p in it) if (p !in window && !have(p)) ignore.add(p) }
        for (p in oldPrefetch) if (p !in window && !have(p)) ignore.add(p)
        val focus = seekFocus(target, minOf(lastPiece, window.last))
        val focusPieces = focus.map { it.piece }.toSet()
        val top = focus.filter { !have(it.piece) }
        val deferred = window.filter { it !in focusPieces && !have(it) }
        return SeekPlan(window, ignore.toList(), top, deferred)
    }

    /** The two pieces a seek to [target] requests first: target at 0 ms, the next at [SEEK_STAGGER_MS]. */
    fun seekFocus(target: Int, lastPiece: Int): List<PieceDeadline> {
        if (target < 0 || target > lastPiece) return emptyList()
        val out = arrayListOf(PieceDeadline(target, 0))
        if (target + 1 <= lastPiece) out.add(PieceDeadline(target + 1, SEEK_STAGGER_MS))
        return out
    }

    /**
     * Window pieces the engine keeps TOP + deadline on each tick. While a seek is pending ([seekTarget] >= 0)
     * only [seekFocus]; once it is over (-1) the whole window [first]..[end] with the normal deadline ramp.
     */
    fun windowRaises(first: Int, end: Int, seekTarget: Int, lastPiece: Int): List<PieceDeadline> {
        if (seekTarget >= 0) return seekFocus(seekTarget, lastPiece)
        if (end < first) return emptyList()
        return (first..end).mapIndexed { i, p -> PieceDeadline(p, windowDeadlineMs(i, seeking = false)) }
    }

    /** Startup deadline (ms): the head piece first (0), the rest [STARTUP_STAGGER_MS] apart in list order. */
    fun startupDeadlineMs(order: Int): Int = order.coerceAtLeast(0) * STARTUP_STAGGER_MS
    const val STARTUP_STAGGER_MS = 100

    /** Debug diagnostics for a pending seek/startup piece are logged this often. */
    const val DIAG_INTERVAL_MS = 2_000L
    /** At most this many pending startup pieces are listed per diagnostics round. */
    const val DIAG_MAX_PIECES = 3

    /** One diagnostics line: [kind] is "seek" or "startup"; [peers] = connected peers that have the piece. */
    fun pendingPieceLine(kind: String, piece: Int, finished: Int, requested: Int, total: Int, peers: Int): String =
        "Pending $kind piece $piece: blocks finished=$finished requested=$requested total=$total peers=$peers"

    /** A read (or the startup buffer) waiting longer than this puts the engine into stall focus. */
    const val STALL_FOCUS_AFTER_MS = 2_000L
    /** Pieces after the waiting one that keep a deadline during stall focus. */
    const val STALL_FOCUS_NEXT_PIECES = 2

    /**
     * The piece to focus on: that of the oldest wait (piece to age in ms) inside the [window] that is older than
     * [STALL_FOCUS_AFTER_MS] and still missing. Null when there is none.
     */
    fun stallTarget(waits: Collection<Pair<Int, Long>>, window: IntRange?, have: (Int) -> Boolean): Int? {
        if (window == null) return null
        return waits
            .filter { (piece, ageMs) -> piece in window && ageMs > STALL_FOCUS_AFTER_MS && !have(piece) }
            .maxByOrNull { it.second }
            ?.first
    }

    /**
     * - [ignore]: prefetch pieces with nothing downloaded or requested (partial ones stay LOW).
     * - [top]: the waiting piece (deadline 0) and the next [STALL_FOCUS_NEXT_PIECES] missing ones, staggered.
     * - [noDeadline]: the other missing wanted pieces: TOP without a deadline.
     */
    data class StallFocusPlan(val ignore: List<Int>, val top: List<PieceDeadline>, val noDeadline: List<Int>)

    /**
     * @param wanted pieces wanted at TOP, in the order they are needed (the window; while buffering the startup
     *   pieces, resume pieces and first window).
     * @param hasBlocks whether any block of the piece is downloaded or requested.
     * @param keep pieces another read is waiting on: never ignored.
     */
    fun stallFocusPlan(
        waiting: Int,
        wanted: List<Int>,
        prefetch: IntRange,
        have: (Int) -> Boolean,
        hasBlocks: (Int) -> Boolean,
        keep: Set<Int> = emptySet()
    ): StallFocusPlan {
        val order = wanted.distinct()
        val next = order.drop(order.indexOf(waiting) + 1)
            .filter { it != waiting && !have(it) }
            .take(STALL_FOCUS_NEXT_PIECES)
        val focus = (listOf(waiting) + next).mapIndexed { i, p -> PieceDeadline(p, i * SEEK_STAGGER_MS) }
        val focused = focus.map { it.piece }.toSet()
        val noDeadline = order.filter { it !in focused && !have(it) }
        val ignore = prefetch.filter {
            it !in focused && it !in order && it !in keep && !have(it) && !hasBlocks(it)
        }
        return StallFocusPlan(ignore, focus, noDeadline)
    }

    /** Debug block diagnostics cover pieces waited on longer than this. */
    const val BLOCK_DIAG_AFTER_MS = 3_000L
    /** At most this many peers are listed per block diagnostics line. */
    const val BLOCK_DIAG_MAX_PEERS = 5

    /** [peers]: "ip:port" to our download rate from it in bytes/s (null when it is no longer connected). */
    fun blockDiagLine(
        piece: Int,
        none: Int,
        requested: Int,
        writing: Int,
        finished: Int,
        peers: List<Pair<String, Int?>>
    ): String {
        val list = peers.take(BLOCK_DIAG_MAX_PEERS).joinToString(",") { (ip, rate) ->
            "$ip=" + (rate?.let { "${it / 1024}KB/s" } ?: "?")
        }
        return "Block diag piece $piece: none=$none requested=$requested writing=$writing finished=$finished" +
            " | peers: " + list.ifEmpty { "none" }
    }

    /** The map key for a peer, from libtorrent's "tcp://ip:port" (PeerInfo.ip() and BlockInfo.peer() alike). */
    fun peerKey(endpoint: String): String = endpoint.removePrefix("tcp://")

    /** The address of a [peerKey], without port or IPv6 brackets. */
    fun peerIp(key: String): String = key.substringBeforeLast(':').removeSurrounding("[", "]")

    /** How often the block data of urgent pieces is checked for slow holders. */
    const val EVICT_CHECK_INTERVAL_MS = 1_000L
    /** A piece must have been urgent for longer than this before its holders are judged. */
    const val EVICT_URGENT_AFTER_MS = 2_000L
    /**
     * A holder is slow below [EVICT_RATE_PERCENT] % of the torrent's download rate, clamped to
     * [EVICT_MIN_RATE_BPS]..[EVICT_MAX_RATE_BPS]. With 100+ peers the average peer gives ~1 % of the total, so a
     * higher percentage (or no cap) would evict healthy peers.
     */
    const val EVICT_MIN_RATE_BPS = 16L * 1024
    const val EVICT_MAX_RATE_BPS = 48L * 1024
    const val EVICT_RATE_PERCENT = 2
    /** The normal rules apply from this many connected peers. */
    const val EVICT_MIN_PEERS = 12
    /**
     * Small swarm ([SMALL_SWARM_MIN_PEERS] until [EVICT_MIN_PEERS]): only a holder at or below
     * [SMALL_SWARM_MAX_RATE_BPS], further than [SMALL_SWARM_MIN_DELAY_MS] from delivering, while the other peers
     * together give at least [SMALL_SWARM_MIN_OTHERS_BPS].
     */
    const val SMALL_SWARM_MIN_PEERS = 4
    const val SMALL_SWARM_MAX_RATE_BPS = 8L * 1024
    const val SMALL_SWARM_MIN_DELAY_MS = 4_000L
    const val SMALL_SWARM_MIN_OTHERS_BPS = 200L * 1024
    const val SMALL_SWARM_MAX_PER_WINDOW = 2
    /** At most [EVICT_MAX_PER_WINDOW] evictions per [EVICT_WINDOW_MS]. */
    const val EVICT_MAX_PER_WINDOW = 6
    const val EVICT_WINDOW_MS = 10_000L
    /**
     * A slow holder is only evicted if its held blocks would take longer than this at its current rate: a peer that
     * finishes its 2 blocks in a second is not the problem, and evicting it spends the [EVICT_MAX_PER_WINDOW] quota.
     */
    const val EVICT_MIN_DELAY_MS = 2_000L
    private const val EVICT_BLOCK_BYTES = 16L * 1024
    /** How long an evicted address stays blocked. */
    const val EVICT_BAN_MS = 90_000L

    /** A REQUESTED block of an urgent [piece], held by [peer] (a [peerKey]). */
    data class HeldBlock(val peer: String, val piece: Int)

    /**
     * [blocks]: how many it holds of [piece], the piece it holds most urgent blocks of. [waited]: picked because it
     * sat on the same blocks for [RESCUE_WAIT_MS] ([lastBlockRescue]), not because of its rate.
     */
    data class Eviction(val peer: String, val rateBps: Long, val blocks: Int, val piece: Int, val waited: Boolean = false)

    /**
     * Slow holders of urgent blocks to evict, longest estimated delay first, one per address. Holders whose blocks
     * would arrive within [EVICT_MIN_DELAY_MS] are kept.
     * - [rates]: connected peers' download rate in bytes/s by [peerKey]; a holder without one is left alone.
     * - an address with any connection at or above the threshold is never evicted (the block is by address).
     * - [recentEvictions]: evictions within the last [EVICT_WINDOW_MS].
     */
    fun evictionCandidates(
        blocks: List<HeldBlock>,
        rates: Map<String, Long>,
        totalRate: Long,
        peerCount: Int,
        recentEvictions: Int
    ): List<Eviction> {
        val small = peerCount < EVICT_MIN_PEERS
        val quota = (if (small) SMALL_SWARM_MAX_PER_WINDOW else EVICT_MAX_PER_WINDOW) - recentEvictions
        if (peerCount < SMALL_SWARM_MIN_PEERS || quota <= 0) return emptyList()
        val minDelayMs = if (small) SMALL_SWARM_MIN_DELAY_MS else EVICT_MIN_DELAY_MS
        fun othersRate(ip: String): Long = rates.entries.sumOf { if (peerIp(it.key) == ip) 0L else it.value }
        val threshold = (totalRate * EVICT_RATE_PERCENT / 100).coerceIn(EVICT_MIN_RATE_BPS, EVICT_MAX_RATE_BPS)
        val fast = rates.filterValues { it >= threshold }.keys.map(::peerIp).toSet()
        // Slowest to deliver first: estimated time for all its held blocks at its current rate.
        fun delayMs(rate: Long, blocks: Int): Long =
            if (rate <= 0) Long.MAX_VALUE else blocks * EVICT_BLOCK_BYTES * 1000 / rate
        return blocks.groupBy { it.peer }
            .mapNotNull { (peer, held) ->
                val rate = rates[peer] ?: return@mapNotNull null
                if (small) {
                    if (rate > SMALL_SWARM_MAX_RATE_BPS || peerIp(peer) in fast) return@mapNotNull null
                    if (othersRate(peerIp(peer)) < SMALL_SWARM_MIN_OTHERS_BPS) return@mapNotNull null
                } else if (rate >= threshold || peerIp(peer) in fast) {
                    return@mapNotNull null
                }
                val delay = delayMs(rate, held.size)
                if (delay <= minDelayMs) return@mapNotNull null
                val (piece, count) = held.groupingBy { it.piece }.eachCount().maxByOrNull { it.value }
                    ?: return@mapNotNull null
                Eviction(peer, rate, count, piece) to delay
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .distinctBy { peerIp(it.peer) }
            .take(quota)
    }

    /** An urgent piece with every missing block requested (none=0) for this long is rescued... */
    const val RESCUE_AFTER_MS = 700L
    /** ...from a holder that has had one of its blocks for longer than this... */
    const val RESCUE_HELD_MS = 1_000L
    /** ...while downloading below this rate. */
    const val RESCUE_MAX_RATE_BPS = 20L * 1024
    /** Only the tail of a piece is rescued: at most this many blocks still requested. */
    const val RESCUE_MAX_BLOCKS = 4

    /**
     * The same missing blocks of an urgent piece held by the same peer for this long: the holder is evicted whatever
     * its rate. A peer that is busy with other requests queues our block behind them, so even a decent overall rate
     * (56-87 KB/s seen) can leave one block waiting for seconds.
     */
    const val RESCUE_WAIT_MS = 1_500L
    /** The wait-based rescue needs at least this many other connected peers that have the piece. */
    const val RESCUE_MIN_OTHER_HAVERS = 1
    /** How often the urgent pieces' block data is sampled for [lastBlockRescue]. */
    const val RESCUE_CHECK_INTERVAL_MS = 500L

    /**
     * An urgent piece in the download queue: [none] unrequested blocks, [holders] one [peerKey] per requested block,
     * [availability] connected peers (holders included) that have the piece; negative or unknown = no wait-based rescue.
     */
    data class UrgentPiece(val piece: Int, val none: Int, val holders: List<String>, val availability: Int = -1)

    /** What a peer held of a piece: [blocks] it held when last seen changing, and since when it has been so. */
    data class HoldState(val blocks: Int, val sinceMs: Long)

    /**
     * Engine state of [lastBlockRescue]: since when each piece is fully requested and each peer holds a block of it,
     * and since when each peer has held the same number of blocks of a piece.
     */
    class RescueClock {
        val fullSince = HashMap<Int, Long>()
        val heldSince = HashMap<Pair<String, Int>, Long>()
        val holdState = HashMap<Pair<String, Int>, HoldState>()

        fun clear() {
            fullSince.clear()
            heldSince.clear()
            holdState.clear()
        }
    }

    /**
     * Holders of the last blocks of urgent pieces to evict, slowest first, one per address. Same quota as
     * [evictionCandidates] and at least [SMALL_SWARM_MIN_PEERS] connected peers. A holder goes when either:
     * - slow: below [RESCUE_MAX_RATE_BPS] (no connection of its address at or above it), the piece fully requested for
     *   [RESCUE_AFTER_MS], the block held for over [RESCUE_HELD_MS], and the other peers give [SMALL_SWARM_MIN_OTHERS_BPS];
     * - waited: it held the same number of blocks of the piece for [RESCUE_WAIT_MS] (nothing delivered), whatever its
     *   rate, while at least [RESCUE_MIN_OTHER_HAVERS] other connected peers have the piece ([UrgentPiece.availability]
     *   minus the piece's distinct holders).
     */
    fun lastBlockRescue(
        pieces: List<UrgentPiece>,
        clock: RescueClock,
        nowMs: Long,
        rates: Map<String, Long>,
        peerCount: Int,
        recentEvictions: Int
    ): List<Eviction> {
        val tails = pieces.filter { it.none <= 0 && it.holders.size in 1..RESCUE_MAX_BLOCKS }
        val held = tails.flatMap { p -> p.holders.map { it to p.piece } }
        val heldCounts = held.groupingBy { it }.eachCount()
        clock.fullSince.keys.retainAll(tails.map { it.piece }.toSet())
        clock.heldSince.keys.retainAll(held.toSet())
        clock.holdState.keys.retainAll(heldCounts.keys)
        for (p in tails) clock.fullSince.getOrPut(p.piece) { nowMs }
        for (h in held) clock.heldSince.getOrPut(h) { nowMs }
        for ((key, count) in heldCounts) {
            if (clock.holdState[key]?.blocks != count) clock.holdState[key] = HoldState(count, nowMs)
        }

        val quota = (if (peerCount < EVICT_MIN_PEERS) SMALL_SWARM_MAX_PER_WINDOW else EVICT_MAX_PER_WINDOW) -
            recentEvictions
        if (peerCount < SMALL_SWARM_MIN_PEERS || quota <= 0) return emptyList()
        val fast = rates.filterValues { it >= RESCUE_MAX_RATE_BPS }.keys.map(::peerIp).toSet()
        val tailOf = tails.associateBy { it.piece }
        return heldCounts.mapNotNull { (key, blocks) ->
            val (peer, piece) = key
            val rate = rates[peer] ?: return@mapNotNull null
            val ip = peerIp(peer)
            val others = rates.entries.sumOf { if (peerIp(it.key) == ip) 0L else it.value }
            val slow = ip !in fast &&
                nowMs - clock.fullSince.getValue(piece) >= RESCUE_AFTER_MS &&
                nowMs - clock.heldSince.getValue(key) > RESCUE_HELD_MS &&
                others >= SMALL_SWARM_MIN_OTHERS_BPS
            val tail = tailOf.getValue(piece)
            val otherHavers = tail.availability - tail.holders.distinct().size
            val waited = nowMs - clock.holdState.getValue(key).sinceMs >= RESCUE_WAIT_MS &&
                tail.availability >= 0 && otherHavers >= RESCUE_MIN_OTHER_HAVERS
            if (!slow && !waited) null else Eviction(peer, rate, blocks, piece, waited = !slow)
        }.sortedBy { it.rateBps }.distinctBy { peerIp(it.peer) }.take(quota)
    }

    /** Off: toggling a piece to IGNORE and back cancels its in-flight requests. */
    const val KICKS_ENABLED = false

    /** A pending piece with no new finished block for this long is kicked... */
    const val KICK_STUCK_MS = 2_000L
    /** ...but not more often than this. */
    const val KICK_INTERVAL_MS = 3_000L

    /** Only a nearly complete piece is kicked: at most max(this, total / 10) blocks missing. */
    const val KICK_MIN_MISSING_BLOCKS = 4

    /**
     * Whether to drop and re-request an incomplete piece so libtorrent re-picks peers for its outstanding blocks.
     * [stuckMs]: time since the finished-block count last changed. [sinceLastKickMs]: [Long.MAX_VALUE] if never.
     */
    fun shouldKick(prevFinished: Int, finished: Int, total: Int, stuckMs: Long, sinceLastKickMs: Long): Boolean =
        finished > 0 && finished < total && total - finished <= maxOf(KICK_MIN_MISSING_BLOCKS, total / 10) &&
            finished <= prevFinished &&
            stuckMs >= KICK_STUCK_MS && sinceLastKickMs >= KICK_INTERVAL_MS

    /** 0..100 progress of the start condition. */
    fun startupProgress(needed: List<Int>, have: (Int) -> Boolean): Int =
        if (needed.isEmpty()) 100 else needed.count(have) * 100 / needed.size

    /** READY once every head and tail piece is present. */
    fun isReady(needed: List<Int>, have: (Int) -> Boolean): Boolean = needed.all(have)

    /** A wait on an IGNOREd piece is given up after this long, wherever the piece is. */
    const val IGNORED_WAIT_TIMEOUT_MS = 45_000L

    /**
     * Why a blocked read should be aborted, or null to keep waiting. Only an IGNOREd [piece] is ever abandoned:
     * "superseded" when it is outside both [window] and [prefetch] (a seek moved away from it), "ignored-timeout"
     * when the read has waited longer than [IGNORED_WAIT_TIMEOUT_MS].
     */
    fun abandonReason(piece: Int, window: IntRange?, prefetch: IntRange, ignored: Boolean, ageMs: Long): String? = when {
        !ignored -> null
        window != null && piece !in window && piece !in prefetch -> "superseded"
        ageMs > IGNORED_WAIT_TIMEOUT_MS -> "ignored-timeout"
        else -> null
    }

    /** STALLED only for [waits] (piece to age in ms) inside the [window] that are at least [stallAfterMs] old. */
    fun isStalled(waits: Collection<Pair<Int, Long>>, window: IntRange?, stallAfterMs: Long): Boolean =
        window != null && waits.any { (piece, ageMs) -> piece in window && ageMs >= stallAfterMs }

    /** A blocked read: its id, first missing piece and age. */
    data class Wait(val id: Long, val piece: Int, val ageMs: Long)

    /**
     * The read that keeps the stream STALLED, or null for READY. [current] stays until it is served (gone from
     * [waits]); a new one needs a wait inside the [window] at least [stallAfterMs] old.
     */
    fun stalledWait(current: Long?, waits: Collection<Wait>, window: IntRange?, stallAfterMs: Long): Long? {
        if (current != null && waits.any { it.id == current }) return current
        if (window == null) return null
        return waits.filter { it.piece in window && it.ageMs >= stallAfterMs }.maxByOrNull { it.ageMs }?.id
    }

    /** From this startup progress on, the missing startup pieces are logged every [STARTUP_TAIL_LOG_MS]. */
    const val STARTUP_TAIL_PERCENT = 75
    const val STARTUP_TAIL_LOG_MS = 1_000L

    fun noPeerTimedOut(zeroPeerMs: Long): Boolean = zeroPeerMs >= NO_PEER_TIMEOUT_MS
}
