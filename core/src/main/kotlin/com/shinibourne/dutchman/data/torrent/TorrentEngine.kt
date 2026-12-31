package com.shinibourne.dutchman.data.torrent

import com.shinibourne.dutchman.AppConfig
import com.shinibourne.dutchman.data.logs.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.libtorrent4j.Address
import org.libtorrent4j.AlertListener
import org.libtorrent4j.BlockInfo
import org.libtorrent4j.Priority
import org.libtorrent4j.SessionManager
import org.libtorrent4j.SessionParams
import org.libtorrent4j.SettingsPack
import com.shinibourne.dutchman.data.sys.FdStats
import org.libtorrent4j.Sha1Hash
import org.libtorrent4j.TorrentFlags
import org.libtorrent4j.TorrentHandle
import org.libtorrent4j.TorrentInfo
import org.libtorrent4j.TorrentStatus
import org.libtorrent4j.alerts.Alert
import org.libtorrent4j.alerts.AlertType
import org.libtorrent4j.alerts.PieceInfoAlert
import org.libtorrent4j.swig.ip_filter
import org.libtorrent4j.swig.settings_pack
import org.libtorrent4j.swig.torrent_flags_t
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Singleton around a libtorrent4j [SessionManager] that streams one file of a torrent.
 *
 * [start] blocks on [lifecycleLock] only for a few field swaps. [stop] does too: the slow part of a shutdown
 * (libtorrent session, HTTP server, file channel, cache deletion) runs on a background coroutine, so a new [start]
 * never waits for the previous run to finish shutting down. Each run has its own save directory for that reason.
 */
object TorrentEngine {
    private const val TAG = "TorrentEngine"
    const val METADATA_TIMEOUT_MS = 60_000L
    const val UPLOAD_LIMIT_BPS = 100 * 1024
    private const val JUMP_SETTLE_MS = 1_000L
    private const val LEFT_BEHIND_MS = 20_000L

    /** A blocked read counts as a stall only after this long, so short waits don't flash the overlay. */
    private const val STALL_AFTER_MS = 1_000L

    /** libtorrent priority 1: the lowest that still downloads (IGNORE is 0). */
    private val LOW_PRIORITY: Priority = Priority.values()[1]
    private const val FILE_PRIORITY_POLL_MS = 50L
    private const val FILE_PRIORITY_WAIT_MS = 5_000L
    private const val STATS_LOG_INTERVAL_MS = 5_000L
    /** A FINISHED self-heal is judged (peer counts after) this long after the resume. */
    private const val HEAL_CHECK_AFTER_MS = 3_000L
    /**
     * libtorrent timeouts in seconds. Defaults are piece 20 / request 50 / peer 120 / inactivity 600: a target
     * piece waiting on its slowest peer cost up to 20 s per seek, so stalled requests are re-issued much sooner.
     */
    private const val PIECE_TIMEOUT_S = 4
    private const val REQUEST_TIMEOUT_S = 6
    /** Peer sockets of the streaming session; plenty for speed (a stream rarely uses over 100). */
    private const val STREAM_CONNECTIONS_LIMIT = 160
    /** Peer sockets of the source-probe session, shared by up to 4 probes. */
    private const val PROBE_CONNECTIONS_LIMIT = 80
    private const val PEER_TIMEOUT_S = 120 // libtorrent default; lower drops idle seeds (remote keep-alives are ~2 min)
    private const val INACTIVITY_TIMEOUT_S = 600 // libtorrent default; lower drops peers during seek focus
    private const val BLOCK_SIZE = 16 * 1024
    /** Seconds of data requested ahead per peer, and its cap in blocks: keeps one peer from hoarding a piece. */
    private const val REQUEST_QUEUE_TIME_S = 1
    private const val MAX_OUT_REQUEST_QUEUE = 250
    private const val DHT_BOOTSTRAP_NODES =
        "dht.libtorrent.org:25401,router.bittorrent.com:6881,router.utorrent.com:6881,dht.transmissionbt.com:6881"

    private fun pieceToPriority(value: Int): Priority = when (value) {
        StreamPlan.PIECE_PRIORITY_IGNORE -> Priority.IGNORE
        StreamPlan.PIECE_PRIORITY_LOW -> LOW_PRIORITY
        StreamPlan.PIECE_PRIORITY_TOP -> Priority.TOP_PRIORITY
        else -> Priority.values()[value]
    }

    /** Debug builds only: one line per request to the local HTTP server (`adb logcat -s TorrentHttp`). */
    private val httpDebugLogger: (String) -> Unit = { line -> AppLog.d("TorrentHttp", line) }

    private val _status = MutableStateFlow(StreamStatus())
    val status: StateFlow<StreamStatus> = _status.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycleLock = Any()

    /**
     * Serialises every native session start/stop (stream runs and the probe session). libtorrent4j sessions
     * created and destroyed at the same time on different threads corrupted the native heap:
     * "Scudo ERROR: invalid chunk state when deallocating" in delete_session (device crash, probe close
     * racing a stream shutdown). Never take [lifecycleLock] while holding this.
     */
    private val nativeSessionLock = Any()

    /**
     * Session params with libtorrent's posix disk I/O instead of the default memory-mapped back-end. Three device
     * crashes (Redmi 15C, Android 16) were the same native heap abort, "Scudo ERROR: invalid chunk state when
     * deallocating", on libtorrent's own threads while writing (buffering, playback) and in delete_session. The mmap
     * back-end is the multi-threaded part that runs there; libtorrent4j documents posix disk I/O for Android devices
     * where mmap misbehaves. Streaming writes 1-4 MB/s, well within what the single-threaded posix back-end handles.
     */
    private fun sessionParams(settings: SettingsPack) = SessionParams(settings).apply { setPosixDiskIO() }
    private var current: Run? = null // guarded by lifecycleLock

    /** One blocked read; [piece] is the first piece it is still missing. */
    private class ActiveWait(val id: Long, val offset: Long, @Volatile var piece: Int, val startedAtNanos: Long) {
        fun ageMs(): Long = (System.nanoTime() - startedAtNanos) / 1_000_000
    }

    /**
     * What the next [PieceInfoAlert] is for: [diagPieces] to log (debug builds), [urgentPieces] whose holders are
     * judged, and each connected peer's download rate (bytes/s) by [StreamPlan.peerKey].
     */
    private class BlockRequest(
        val diagPieces: List<Int>,
        val urgentPieces: Set<Int>,
        val peerRates: Map<String, Long>,
        val totalRate: Long,
        val rescuePieces: Set<Int>,
        /** Connected peers (holders included) that have a piece; negative when unknown. */
        val availability: (Int) -> Int
    )

    /** Held blocks of urgent pieces, handed from the alert thread to the engine loop. */
    private class EvictionInput(
        val blocks: List<StreamPlan.HeldBlock>,
        val rates: Map<String, Long>,
        val totalRate: Long,
        val urgent: List<StreamPlan.UrgentPiece>
    )

    /** Block progress of one pending piece, for [StreamPlan.shouldKick]. */
    private class PieceProgress(var finished: Int, var changedAtMs: Long) {
        var kickedAtMs: Long? = null
    }

    private class Jump(val offset: Long, val atNanos: Long = System.nanoTime())

    private class Run(
        val runId: String,
        val saveDir: File,
        val freeBytesAtStart: Long,
        val runtimeSeconds: Int?,
        val startPositionMs: Long?,
        val resumeDurationMs: Long?
    ) {
        /** Engine-loop only: pending startup/seek pieces being watched for a stuck last block. */
        val progress = HashMap<Int, PieceProgress>()
        @Volatile var stopped = false
        @Volatile var playhead = 0L
        @Volatile var peers = 0
        /** Reads currently blocked on missing pieces, by wait id. */
        val waits = ConcurrentHashMap<Long, ActiveWait>()
        val nextWaitId = AtomicLong()
        /** Engine-loop only: the read keeping the state STALLED ([StreamPlan.stalledWait]). */
        var stalledWaitId: Long? = null
        /** Window pieces raised to TOP and not lowered on purpose since; guarded by [planLock]. */
        val topped = HashSet<Int>()
        /** Callers already logged for lowering a window piece; guarded by [planLock]. */
        val loweredBy = HashSet<String>()
        /** Engine-loop only. */
        val rescueClock = StreamPlan.RescueClock()
        var lastTailLogMs = 0L
        var lastRescueMs = 0L
        /** Engine-loop only: when the current STALLED stretch began (0 = none) and its waits were last logged. */
        var stalledSinceMs = 0L
        var lastStallLogMs = 0L
        val cacheCapBytes = StorageGuard.DEFAULT_CACHE_CAP_BYTES
        /** Guards [window], [prefetch], [playhead] updates and the seek state: the engine loop and HTTP reads both plan. */
        val planLock = Any()
        /**
         * Bumped under [planLock] whenever a planner re-plans on its own (seek, stall focus start/end, seek target
         * ready). A plan computed from data read before the lock is only committed, and its libtorrent calls only
         * made, while the epoch it started from is still current.
         */
        @Volatile var planEpoch = 0
        /** One [scheduleAhead] at a time; a second caller skips instead of waiting (the engine tick catches up). */
        val scheduleLock = java.util.concurrent.locks.ReentrantLock()
        var window: IntRange? = null
        /** Background-fill region (LOW priority) after the window; guarded by [planLock]. */
        var prefetch: IntRange = IntRange.EMPTY
        /** Seek in flight: the target piece (-1 = none) and when it began. Prefetch is paused meanwhile. Guarded by [planLock]. */
        var seekPiece = -1
        /** Head + tail pieces of the start condition (set once metadata is known). */
        @Volatile var startupSet: Set<Int> = emptySet()
        var seekStartedNanos = 0L
        /** The viewer's latest jump, until the engine has looked at it. */
        @Volatile var jump: Jump? = null
        /** After a jump to the start: the pieces the player is expected at. See [moveTo]. Guarded by [planLock]. */
        var expected: IntRange? = null
        var expectedSinceNanos = 0L
        /** Resume target pieces, kept TOP while the player reads header/index, until its first seek. Guarded by [planLock]. */
        var resumePieces: List<Int> = emptyList()
        /** Engine-loop only: FINISHED self-heal in progress (0 = none): when it resumed and the counts before it. */
        var healAtMs = 0L
        var healPeersBefore = 0
        var healSeedsBefore = 0
        /** Cache mode of the latest engine tick; [completeSeekIfReady] uses it to restore the window outside the loop. */
        @Volatile var lastMode: StorageGuard.Mode = StorageGuard.Mode.NORMAL
        /** Engine-loop only: when the debug piece diagnostics were last logged. */
        var lastDiagMs = 0L
        /** Startup condition met. */
        @Volatile var ready = false
        var bufferingSinceNanos = 0L
        /** Stall focus: the waiting piece (-1 = off) and when it began. Guarded by [planLock]. */
        var stallPiece = -1
        var stallStartedNanos = 0L
        /** Set when stall focus ends: the next [scheduleAhead] re-applies LOW to the whole prefetch. */
        var restorePrefetch = false
        /** The block data request awaiting its alert, and when debug diagnostics were last asked for. */
        @Volatile var blockRequest: BlockRequest? = null
        var lastBlockDiagMs = 0L
        /** Slow-peer eviction. Written by the alert thread, consumed by the engine loop. */
        @Volatile var evictionInput: EvictionInput? = null
        /** Engine-loop only: when each urgent piece became urgent, the last check, recent evictions, and bans. */
        val urgentSince = HashMap<Int, Long>()
        var lastEvictCheckMs = 0L
        val evictionTimes = ArrayDeque<Long>()
        val bannedUntil = HashMap<String, Long>()
        /** Cache at 100 % of its limit: no new window pieces are requested. */
        @Volatile var cacheFull = false
        var job: Job? = null
        var manager: SessionManager? = null
        var handle: TorrentHandle? = null
        var info: TorrentInfo? = null
        var server: TorrentHttpServer? = null
        /** Set for a debrid run, which has no libtorrent session. */
        var external: ExternalStream? = null
        var channel: FileChannel? = null
        @Volatile var infoHash = ""
        /** The torrent's files, once they are known. */
        @Volatile var files: List<TorrentFileEntry> = emptyList()
        @Volatile var fileIndex = -1
        var fileName = ""
        var filePath = ""
        var fileSize = 0L
        var fileStartInTorrent = 0L
        var pieceLength = 1
        var windowPieces = StreamPlan.MIN_WINDOW_PIECES
        var bytesPerSec = StreamPlan.DEFAULT_BYTES_PER_SEC
        var lastPiece = 0
        var released = false
        val channelLock = Any()
        /** Engine-loop only: last state written to the log, and when stats were last logged. */
        var loggedState: StreamState? = null
        var lastStatsLogMs = 0L
    }

    // ---------------------------------------------------------------- probe

    private var probeSession: EngineProbeSession? = null // guarded by lifecycleLock

    /**
     * Metadata-only access for [SourceProbe]. Stream sessions live only as long as their run, so probing has its
     * own short-lived session, which exists only while no run does.
     */
    internal val probeEngine: ProbeEngine = object : ProbeEngine {
        override val status: StateFlow<StreamStatus> get() = this@TorrentEngine.status

        override fun openProbeSession(root: File): ProbeSession? {
            val session = synchronized(lifecycleLock) {
                if (_status.value.isStreaming || current?.stopped == false) return null
                closeProbeSessionLocked()
                EngineProbeSession(File(root, RunStorage.newRunId())).also { probeSession = it }
            }
            // Left behind by a killed process.
            root.listFiles()?.filter { it != session.dir }?.forEach { it.deleteRecursively() }
            session.open()
            return session
        }
    }

    private fun closeProbeSessionLocked() {
        probeSession?.close()
        probeSession = null
    }

    private class EngineProbeSession(val dir: File) : ProbeSession {
        private val lock = Any()
        @Volatile private var closed = false
        private var manager: SessionManager? = null // guarded by lock

        fun open() = synchronized(lock) {
            if (closed) return@synchronized
            val settings = SettingsPack()
            configureSession(settings, PROBE_CONNECTIONS_LIMIT)
            manager = SessionManager().also { m -> synchronized(nativeSessionLock) { m.start(sessionParams(settings)) } }
        }

        override fun add(infoHash: String, trackers: List<String>) {
            synchronized(lock) {
                val m = manager?.takeUnless { closed } ?: throw IOException("Probe session closed")
                val saveDir = File(dir, infoHash.lowercase()).apply { mkdirs() }
                m.download(MagnetUri.build(infoHash, trackers), saveDir, TorrentFlags.UPLOAD_MODE)
            }
        }

        override fun pieceLength(infoHash: String): Int? = synchronized(lock) {
            val handle = find(infoHash) ?: return null
            val info = handle.torrentFile() ?: return null
            handle.prioritizeFiles(Array(info.numFiles()) { Priority.IGNORE })
            info.pieceLength()
        }

        override fun counts(infoHash: String): ProbeCounts = synchronized(lock) {
            val status = find(infoHash)?.status() ?: throw IOException("Probe torrent gone")
            ProbeCounts(status.numPeers(), status.numSeeds())
        }

        override fun remove(infoHash: String) {
            synchronized(lock) {
                find(infoHash)?.let { manager?.remove(it) }
                File(dir, infoHash.lowercase()).deleteRecursively()
            }
        }

        override fun close() {
            if (closed) return
            closed = true
            scope.launch {
                synchronized(lock) {
                    runCatching { manager?.let { m -> synchronized(nativeSessionLock) { m.stop() } } }
                    manager = null
                    dir.deleteRecursively()
                }
            }
        }

        /** Null once closed. */
        private fun find(infoHash: String): TorrentHandle? =
            manager?.takeUnless { closed }?.find(Sha1Hash.parseHex(infoHash.lowercase()))?.takeIf { it.isValid }
    }

    /** Synchronous reset so UI can't observe a stale READY/ERROR from a previous run. */
    /**
     * Set by [markStarting] until [start] installs the new run (or [stop]/[fail] ends the attempt). While set, the
     * still-current previous run may not publish its state: "Next episode" on a pack starts a new run without stopping
     * the old one, and the old run's READY (with its stream URL) reached the UI first, so the player opened the old
     * URL and failed with "Source error" once that run's server shut down (device log, PR #48).
     */
    @Volatile private var awaitingStart = false

    fun markStarting() {
        synchronized(lifecycleLock) {
            awaitingStart = true
            _status.value = StreamStatus(state = StreamState.FETCHING_METADATA)
        }
    }

    fun fail(message: String) {
        synchronized(lifecycleLock) {
            awaitingStart = false
            _status.value = StreamStatus(state = StreamState.ERROR, error = message)
        }
    }

    fun start(
        infoHash: String,
        fileIdx: Int?,
        trackers: List<String>,
        runtimeSeconds: Int? = null,
        startPositionMs: Long? = null,
        resumeDurationMs: Long? = null,
        target: EpisodeTarget? = null
    ) {
        val cacheDir = AppConfig.cacheDir
        val storageRoot = File(cacheDir, "torrents")
        val runId = RunStorage.newRunId()
        val freeBytes = if (cacheDir.exists()) cacheDir.usableSpace else Long.MAX_VALUE
        val (previous, stale) = synchronized(lifecycleLock) {
            closeProbeSessionLocked() // never probe during playback
            val detached = detachCurrentLocked()
            val staleEntries = RunStorage.staleEntries(storageRoot, runId)
            val run = Run(runId, RunStorage.runDir(storageRoot, runId), freeBytes, runtimeSeconds, startPositionMs, resumeDurationMs)
            run.infoHash = infoHash
            current = run
            awaitingStart = false
            _status.value = StreamStatus(state = StreamState.FETCHING_METADATA)
            run.job = scope.launch {
                try {
                    execute(run, infoHash, fileIdx, trackers, target)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    // Closing removes the torrent while a tick may still be asking about it.
                    if (run.stopped) AppLog.i(TAG, "Closed in the middle of a tick: ${e.message}")
                    else AppLog.e(TAG, "Engine failure", e)
                    failRun(run, e.message ?: e.javaClass.simpleName)
                } finally {
                    // Cancelled while execute() was still creating the session: nothing else would stop it.
                    if (run.stopped) release(run)
                }
            }
            detached to staleEntries
        }
        previous?.let { shutdownInBackground(it) }
        // Old run directories (and anything left by a killed process) go in the background too.
        scope.launch {
            val removed = RunStorage.deleteAll(stale)
            if (removed > 0) AppLog.i(TAG, "Removed $removed stale cache entr${if (removed == 1) "y" else "ies"}")
        }
    }

    /**
     * A run that serves an [ExternalStream] instead of a torrent, over the same local server and with the same status.
     * [open] returns null when it has nothing to play (it calls its argument once it knows it has): [fallback] then
     * runs. A failure goes to [onFailure] first. Neither runs if this run was stopped or replaced meanwhile.
     */
    fun startExternal(
        service: String,
        open: suspend (onFound: () -> Unit) -> ExternalStream?,
        onFailure: (Throwable) -> Unit,
        fallback: () -> Unit
    ) {
        val storageRoot = File(AppConfig.cacheDir, "torrents")
        val runId = RunStorage.newRunId()
        val previous = synchronized(lifecycleLock) {
            closeProbeSessionLocked()
            val detached = detachCurrentLocked()
            val run = Run(runId, RunStorage.runDir(storageRoot, runId), 0L, null, null, null)
            current = run
            awaitingStart = false
            _status.value = StreamStatus(state = StreamState.FETCHING_METADATA)
            run.job = scope.launch {
                try {
                    val stream = open {
                        publishState(run, StreamStatus(state = StreamState.FETCHING_METADATA, debridName = service))
                    }
                    if (stream == null) ifCurrent(run, fallback) else serveExternal(run, stream, service)
                } catch (e: Throwable) {
                    if (e is CancellationException && run.stopped) throw e
                    ifCurrent(run) {
                        onFailure(e)
                        fallback()
                    }
                } finally {
                    if (run.stopped) release(run)
                }
            }
            detached
        }
        previous?.let { shutdownInBackground(it) }
    }

    /** [block] under the lock, only while [run] is still the run to show. */
    private fun ifCurrent(run: Run, block: () -> Unit) {
        synchronized(lifecycleLock) {
            if (current === run && !run.stopped && !awaitingStart) block()
        }
    }

    private suspend fun serveExternal(run: Run, stream: ExternalStream, service: String) {
        val server = TorrentHttpServer(stream, logger = if (AppConfig.debug) httpDebugLogger else null)
        synchronized(run) {
            if (run.released) {
                stream.close()
                throw CancellationException("Run stopped before the server started")
            }
            run.external = stream
            run.server = server
            run.fileName = stream.fileName
        }
        server.castEnabled = castMode
        val url = "http://127.0.0.1:${server.start()}${server.streamPath}"
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!isCurrent(run)) return
            val state = if (stream.stalled) StreamState.STALLED else StreamState.READY
            publishState(
                run,
                StreamStatus(
                    state,
                    downloadSpeedBps = stream.downloadSpeedBps(),
                    streamUrl = url,
                    fileName = run.fileName,
                    debridName = service
                )
            )
            delay(500)
        }
    }

    /**
     * Marks the current run stopped and drops it from [current]; returns quickly. libtorrent, the HTTP server and
     * the cache directory are shut down on a background coroutine.
     */
    fun stop() {
        val run = synchronized(lifecycleLock) {
            val detached = detachCurrentLocked()
            awaitingStart = false
            _status.value = StreamStatus()
            detached
        }
        run?.let { shutdownInBackground(it) }
    }

    fun stopAsync() = stop()

    /** Cast mode: while true the stream server also answers peers on the Wi-Fi (they still need the token). */
    @Volatile private var castMode = false

    /** The viewer went to [positionMs]; the reads that follow don't always tell (see [StreamPlan.jumpTarget]). */
    fun jumpedTo(positionMs: Long, durationMs: Long) {
        val run = synchronized(lifecycleLock) { current } ?: return
        synchronized(run.planLock) { run.expected = null }
        run.jump = if (positionMs <= 0) Jump(0L)
        else StreamPlan.resumeOffset(run.fileSize, positionMs, durationMs)?.let { Jump(it) }
    }

    /** A moment later, when the player has stopped reading where it was. */
    private fun followJump(run: Run, handle: TorrentHandle) {
        val jump = run.jump ?: return
        if ((System.nanoTime() - jump.atNanos) / 1_000_000 < JUMP_SETTLE_MS) return
        run.jump = null
        val window = synchronized(run.planLock) { run.window }
        val target = StreamPlan.jumpTarget(
            window, pieceOf(run, jump.offset), run.startupSet, run.windowPieces, run.lastPiece
        ) { handle.havePiece(it) } ?: return
        AppLog.i(TAG, "Back at the start: fetching on from piece $target")
        val offset = (target.toLong() * run.pieceLength - run.fileStartInTorrent).coerceIn(0L, run.fileSize - 1)
        synchronized(run.planLock) {
            run.expected = pieceOf(run, jump.offset)..target + run.windowPieces
            run.expectedSinceNanos = System.nanoTime()
        }
        moveTo(run, handle, offset, target, fromPlayer = false)
    }

    /**
     * A player that waits for data when the viewer jumps finishes that read first, and connects again for it when it is
     * cut off. Such a read is served, but must not take the window back. Call under planLock.
     */
    private fun leftBehind(run: Run, first: Int): Boolean {
        val expected = run.expected ?: return false
        val over = first in expected || (System.nanoTime() - run.expectedSinceNanos) / 1_000_000 > LEFT_BEHIND_MS
        if (over) run.expected = null
        return !over && first !in run.startupSet
    }

    /** Where a TV can fetch the current run's stream. [host] is this phone's Wi-Fi address. */
    class CastSource(val url: String, val fileName: String)

    /**
     * Turns cast mode on or off. Returns the stream a TV can fetch on [host] when turning it on, or null when there is
     * no running stream. The URL holds the access token: never log it.
     */
    fun setCastMode(enabled: Boolean, host: String? = null): CastSource? {
        castMode = enabled
        val run = synchronized(lifecycleLock) { current } ?: return null
        val server = synchronized(run) { run.server } ?: return null
        server.castEnabled = enabled
        if (!enabled || host == null) return null
        val port = server.port
        if (port <= 0) return null
        return CastSource("http://$host:$port${server.streamPath}", run.fileName)
    }

    /** Swaps [current] to null, marks the run stopped and cancels its job. No blocking work. */
    private fun detachCurrentLocked(): Run? {
        val run = current ?: return null
        current = null
        run.stopped = true
        run.job?.cancel()
        return run
    }

    private fun shutdownInBackground(run: Run) {
        scope.launch {
            val t0 = System.nanoTime()
            release(run)
            AppLog.i(TAG, "Run ${run.runId.take(8)} shut down in ${(System.nanoTime() - t0) / 1_000_000} ms")
        }
    }

    /** Blocking and idempotent; never call under [lifecycleLock] or on the main thread. */
    private fun release(run: Run) {
        run.stopped = true
        val taken = synchronized(run) {
            run.released = true
            val resources = Triple(run.server, run.channel, run.manager)
            run.server = null
            run.channel = null
            run.manager = null
            resources
        }
        val external = synchronized(run) { run.external.also { run.external = null } }
        val (server, channel, manager) = taken
        val handle = run.handle
        runCatching { server?.stop() }
        runCatching { external?.close() }
        runCatching { channel?.close() }
        if (manager != null) {
            runCatching { handle?.let { h -> if (h.isValid) manager.remove(h) } }
            runCatching { synchronized(nativeSessionLock) { manager.stop() } } // no seeding after playback
        }
        runCatching { run.saveDir.deleteRecursively() }
    }

    private fun failRun(run: Run, message: String) {
        synchronized(lifecycleLock) {
            if (current !== run) return
            _status.value = StreamStatus(state = StreamState.ERROR, error = message)
        }
        AppLog.i(TAG, "State ERROR: $message")
        shutdownInBackground(run)
    }

    /** What [infoHash] holds and which file of it plays; null when it isn't the torrent playing, or not known yet. */
    fun playing(infoHash: String): PlayingTorrent? = synchronized(lifecycleLock) { current }
        ?.takeIf { it.infoHash.equals(infoHash, ignoreCase = true) && it.fileIndex >= 0 }
        ?.let { PlayingTorrent(it.files, it.fileIndex) }

    private fun isCurrent(run: Run) = !run.stopped && current === run

    // ---------------------------------------------------------------- run

    private suspend fun execute(
        run: Run,
        infoHash: String,
        fileIdx: Int?,
        trackers: List<String>,
        target: EpisodeTarget?
    ) {
        if (!MagnetUri.isValidInfoHash(infoHash)) throw IOException("Invalid info hash")
        if (!StorageGuard.hasEnoughToStart(run.freeBytesAtStart)) {
            throw IOException(StorageGuard.ERROR_NOT_ENOUGH_STORAGE)
        }
        val magnet = MagnetUri.build(infoHash, trackers)
        AppLog.i(TAG, "State FETCHING_METADATA")

        // Fresh per-run directory: nothing to clear.
        run.saveDir.mkdirs()

        val settings = SettingsPack()
        configureSession(settings, STREAM_CONNECTIONS_LIMIT)
        val manager = SessionManager()
        synchronized(run) {
            // stop() may have run while this coroutine was starting; then the session must not be created.
            if (run.released) throw CancellationException("Run stopped before the session started")
            run.manager = manager
        }
        manager.addListener(blockDataListener(run))
        synchronized(nativeSessionLock) { manager.start(sessionParams(settings)) }

        // Empty flags: not auto-managed (libtorrent4j clears AUTO_MANAGED), so it is never queued or paused.
        manager.download(magnet, run.saveDir, torrent_flags_t())
        val hash = Sha1Hash.parseHex(infoHash.lowercase())

        // Wait for handle + metadata (single 60 s budget).
        val metaDeadline = System.nanoTime() + METADATA_TIMEOUT_MS * 1_000_000
        var handle: TorrentHandle? = null
        var info: TorrentInfo? = null
        while (info == null) {
            currentCoroutineContext().ensureActive()
            if (handle == null) handle = manager.find(hash)
            info = handle?.torrentFile()
            if (info != null) break
            if (System.nanoTime() > metaDeadline) throw IOException("Timed out fetching metadata (60 s)")
            publishProgress(handle, StreamState.FETCHING_METADATA, 0)
            delay(250)
        }
        val h: TorrentHandle = handle!!
        val ti: TorrentInfo = info!!
        run.handle = h
        run.info = ti
        // Slow-peer eviction relies on the session's IP filter applying to this torrent.
        h.swig().set_flags(TorrentFlags.APPLY_IP_FILTER)
        forceAnnounce(h, "metadata received", runCatching { h.status().numPeers() }.getOrDefault(0))

        // File selection.
        val fs = ti.files()
        val entries = (0 until ti.numFiles()).map { TorrentFileEntry(it, FileSelector.torrentPath(fs.filePath(it)), fs.fileSize(it)) }
        val selection = FileSelector.explain(entries, fileIdx, target)
        logSelection(entries, fileIdx, target, selection)
        val idx = selection.index ?: throw IOException(
            if (target != null) "Episode ${target.episode} not found in this torrent" else "No video file in torrent"
        )
        val entry = entries[idx]
        run.files = entries
        run.fileIndex = idx
        run.filePath = entry.path
        run.fileName = entry.path.substringAfterLast('/')
        run.fileSize = entry.size
        run.fileStartInTorrent = fs.fileOffset(idx)
        run.pieceLength = ti.pieceLength()
        run.lastPiece = pieceOf(run, entry.size - 1)
        val runtimeSeconds = StreamPlan.plausibleRuntime(entry.size, run.runtimeSeconds)
        run.bytesPerSec = StreamPlan.bytesPerSec(entry.size, runtimeSeconds)
        run.windowPieces = StreamPlan.windowPieces(run.bytesPerSec, run.pieceLength)

        AppLog.i(
            TAG,
            "Metadata received: file=\"${run.fileName}\" size=${entry.size} pieceLength=${run.pieceLength} " +
                "pieces=${ti.numPieces()} files=${entries.size}"
        )

        // Never IGNORE the selected file: libtorrent 2.x applies file-priority updates asynchronously and an
        // all-IGNORE file state would overwrite piece priorities set in between (torrent then counts as finished).
        // Other files IGNORE, selected file LOW; wait until that is visible before touching pieces.
        val filePrios = Array(entries.size) { if (it == idx) LOW_PRIORITY else Priority.IGNORE }
        h.prioritizeFiles(filePrios)
        val filesApplied = awaitFilePriorities(h, filePrios)
        if (!filesApplied) AppLog.w(TAG, "File priorities not confirmed within ${FILE_PRIORITY_WAIT_MS} ms; continuing")

        // Start condition: ~10 s of video at the head plus the last ~2 MB (index/cues). The resume target is
        // requested too, but not waited for.
        val resumeOffset = StreamPlan.resumeOffset(
            entry.size, run.startPositionMs, StreamPlan.resumeDurationMs(run.resumeDurationMs, runtimeSeconds)
        )?.let { StreamPlan.resumeStart(it, run.bytesPerSec, run.windowPieces, run.pieceLength) }
        val startupPieces = StreamPlan.startupPieces(
            run.fileStartInTorrent, run.pieceLength, entry.size, run.bytesPerSec
        )
        val resumePieces = StreamPlan.resumePieces(
            run.fileStartInTorrent, run.pieceLength, entry.size, resumeOffset, startupPieces
        )
        val requestedAtStart = startupPieces + resumePieces
        if (resumeOffset != null) {
            // Keeps the first engine ticks from sliding the window back to the head.
            run.playhead = resumeOffset
            AppLog.i(TAG, "Resume at ${run.startPositionMs} ms: loading from piece ${pieceOf(run, resumeOffset)}")
        }
        run.startupSet = startupPieces.toHashSet()
        val filePieces = StreamPlan.pieceRange(run.fileStartInTorrent, run.pieceLength, 0, entry.size - 1)
        // ONE call for all piece priorities: startup + first read-ahead window TOP, so the torrent does not count as
        // finished as soon as the startup pieces are in. scheduleAhead() adds the LOW prefetch region once READY and
        // keeps priorities in line with the playhead.
        val firstWindow = StreamPlan.firstWindow(
            run.fileStartInTorrent, run.pieceLength, entry.size, run.windowPieces, resumeOffset ?: 0L
        )
        // No prefetch until READY: scheduleAhead() adds it then.
        val initial = StreamPlan.initialPiecePriorities(ti.numPieces(), filePieces, requestedAtStart, firstWindow)
        h.prioritizePieces(Array(initial.size) { pieceToPriority(initial[it]) })
        synchronized(run.planLock) {
            run.window = firstWindow
            run.prefetch = IntRange.EMPTY
            run.resumePieces = resumePieces
        }
        requestedAtStart.forEachIndexed { order, p -> h.setPieceDeadline(p, StreamPlan.startupDeadlineMs(order)) }
        AppLog.i(
            TAG,
            "Priorities applied: filesConfirmed=$filesApplied file=$idx filePieces=${filePieces.first}..${filePieces.last} " +
                "startupPieces=${startupPieces.size} window=${firstWindow.first}..${firstWindow.last} " +
                "prefetch=after READY"
        )

        val server = TorrentHttpServer(
            object : StreamSource {
                override val fileName: String get() = run.fileName
                override val length: Long get() = run.fileSize
                override fun readAt(offset: Long, len: Int, isCancelled: () -> Boolean): ByteArray =
                    readFrom(run, offset, len, isCancelled)

                override fun readInto(offset: Long, dest: ByteArray, len: Int, isCancelled: () -> Boolean): Int =
                    readIntoBuffer(run, offset, dest, len, isCancelled)
            },
            logger = if (AppConfig.debug) httpDebugLogger else null
        )
        server.castEnabled = castMode
        synchronized(run) {
            if (run.released) throw CancellationException("Run stopped before the server started")
            run.server = server
        }
        val port = server.start()
        val url = "http://127.0.0.1:$port${server.streamPath}"

        run.bufferingSinceNanos = System.nanoTime()
        publishState(run, StreamStatus(StreamState.BUFFERING, fileName = run.fileName))
        logTransition(run, StreamState.BUFFERING)

        // Buffering → READY (⇄ STALLED) → keep stats + deadlines rolling until cancelled.
        var ready = false
        var zeroPeersSinceMs = -1L
        while (true) {
            currentCoroutineContext().ensureActive()
            if (!isCurrent(run)) return
            val st = h.status()
            val peers = st.numPeers()
            run.peers = peers
            val speed = st.downloadPayloadRate().toLong()

            // Temporary cache limit, measured on bytes actually downloaded (not sparse file length).
            // Playback keeps going from downloaded pieces; it only fails when a read needs a piece we may no longer fetch.
            val mode = StorageGuard.mode(st.totalDone(), run.freeBytesAtStart, run.cacheCapBytes)
            run.cacheFull = mode == StorageGuard.Mode.FULL
            run.lastMode = mode
            if (run.cacheFull) {
                // Only the active reader counts: a read a seek left behind must not fail the run.
                val window = synchronized(run.planLock) { run.window }
                val blocked = window != null && run.waits.values.any {
                    val p = it.piece
                    p in window && !h.havePiece(p) && h.piecePriority(p) == Priority.IGNORE
                }
                if (blocked) throw IOException(StorageGuard.ERROR_CACHE_FULL)
            }

            // Waiting on data with nobody to get it from: fail only after 120 s.
            val needsData = !ready || run.waits.isNotEmpty()
            val nowMs = System.nanoTime() / 1_000_000
            if (peers == 0 && needsData) {
                if (zeroPeersSinceMs < 0) zeroPeersSinceMs = nowMs
                if (StreamPlan.noPeerTimedOut(nowMs - zeroPeersSinceMs)) {
                    throw IOException("No peers for ${StreamPlan.NO_PEER_TIMEOUT_MS / 1000} s")
                }
            } else {
                zeroPeersSinceMs = -1L
            }

            val finished = st.state().let { it == TorrentStatus.State.FINISHED || it == TorrentStatus.State.SEEDING }

            if (!ready) {
                val pct = StreamPlan.startupProgress(startupPieces) { h.havePiece(it) }
                if (StreamPlan.isReady(startupPieces) { h.havePiece(it) }) {
                    ready = true
                    clearStallFocus(run, h)
                    synchronized(run.planLock) { run.ready = true }
                    publishState(run, StreamStatus(StreamState.READY, peers, speed, 0, url, run.fileName))
                    logTransition(run, StreamState.READY)
                } else {
                    // Self-healing: re-assert TOP + deadline on any missing startup piece that lost its priority.
                    if (finished) resumeAfterFinished(run, h, st, "startup pieces")
                    val fixed = reassertStartup(h, startupPieces)
                    if (fixed > 0) AppLog.i(TAG, "Re-asserted TOP on $fixed startup piece(s)")
                    updateStallFocus(run, h)
                    publishState(
                        run,
                        StreamStatus(StreamState.BUFFERING, peers, speed, pct, null, run.fileName)
                    )
                    logStats(run, StreamState.BUFFERING, st, speed, pct, windowFill(run, h))
                }
            } else {
                if (finished && mode != StorageGuard.Mode.FULL && windowMissing(run, h)) {
                    resumeAfterFinished(run, h, st, "window pieces")
                }
                followJump(run, h)
                scheduleAhead(run, h, mode)
                updateStallFocus(run, h)
                val window = synchronized(run.planLock) { run.window }
                run.stalledWaitId = StreamPlan.stalledWait(
                    run.stalledWaitId,
                    run.waits.values.map { StreamPlan.Wait(it.id, it.piece, it.ageMs()) },
                    window,
                    STALL_AFTER_MS
                )
                val stalled = run.stalledWaitId != null
                if (AppConfig.debug) logStalledWaits(run, h, stalled)
                val state = if (stalled) StreamState.STALLED else StreamState.READY
                val windowPct = windowFill(run, h)
                val seekPending = synchronized(run.planLock) { run.seekPiece >= 0 }
                publishState(
                    run,
                    StreamStatus(state, peers, speed, windowPct, url, run.fileName, seekPending = seekPending)
                )
                logTransition(run, state)
                logStats(
                    run, state, st, speed,
                    StreamPlan.startupProgress(startupPieces) { h.havePiece(it) }, windowPct
                )
            }
            if (StreamPlan.KICKS_ENABLED) kickStuckPieces(run, h, startupPieces, ready)
            evictSlowPeers(run)
            expireBans(run)
            requestBlockData(run, h, st, startupPieces, ready)
            if (AppConfig.debug) logPendingPieces(run, h, startupPieces, ready)
            checkHealOutcome(run, st)
            delay(500)
        }
    }

    /**
     * Session settings for streaming:
     * - close_redundant_connections off: once the wanted pieces are done libtorrent would otherwise drop every seed.
     * - piece/request/peer/inactivity timeouts shortened so a slow peer cannot hold the target piece for 20 s, and
     *   strict_end_game_mode off so the last blocks of a piece are requested from several peers.
     * - Last blocks of an urgent piece: no setting changed (strict_end_game_mode=false, piece_timeout=4,
     *   request_timeout=6 stay). Both timeouts restart whenever the peer delivers anything, so a 6 KB/s holder never
     *   trips them. Deadline pieces do get duplicate ("busy") requests, but only after about one average piece
     *   download time, and libtorrent has no setting for that. So [StreamPlan.lastBlockRescue] drops the slow holder
     *   through the IP filter, which frees its blocks for the time-critical picker. Stall focus resets deadlines
     *   piece by piece so the waiting piece keeps its request timing.
     * - DHT, LSD, UPnP and NAT-PMP on (peer discovery); ut_pex comes with the session's default extensions
     *   (SessionParams(settings) installs ut_metadata, ut_pex and smart_ban) and is not disabled per torrent.
     */
    private fun configureSession(settings: SettingsPack, connectionsLimit: Int) {
        settings.uploadRateLimit(UPLOAD_LIMIT_BPS)
        val sp = settings.swig()
        // Every peer is a socket. LibVLC aborts the app at descriptor 1024 (select/FD_SET), so the stream session and
        // the probe session together stay far below it.
        sp.set_int(settings_pack.int_types.connections_limit.swigValue(), connectionsLimit)
        sp.set_bool(settings_pack.bool_types.close_redundant_connections.swigValue(), false)
        sp.set_int(settings_pack.int_types.piece_timeout.swigValue(), PIECE_TIMEOUT_S)
        sp.set_int(settings_pack.int_types.request_timeout.swigValue(), REQUEST_TIMEOUT_S)
        sp.set_int(settings_pack.int_types.peer_timeout.swigValue(), PEER_TIMEOUT_S)
        sp.set_int(settings_pack.int_types.inactivity_timeout.swigValue(), INACTIVITY_TIMEOUT_S)
        sp.set_bool(settings_pack.bool_types.strict_end_game_mode.swigValue(), false)
        sp.set_int(settings_pack.int_types.request_queue_time.swigValue(), REQUEST_QUEUE_TIME_S)
        sp.set_int(settings_pack.int_types.max_out_request_queue.swigValue(), MAX_OUT_REQUEST_QUEUE)
        sp.set_bool(settings_pack.bool_types.enable_dht.swigValue(), true)
        sp.set_bool(settings_pack.bool_types.enable_lsd.swigValue(), true)
        sp.set_bool(settings_pack.bool_types.enable_upnp.swigValue(), true)
        sp.set_bool(settings_pack.bool_types.enable_natpmp.swigValue(), true)
        sp.set_str(settings_pack.string_types.dht_bootstrap_nodes.swigValue(), DHT_BOOTSTRAP_NODES)
    }

    /** Tracker + DHT re-announce; never throws. */
    private fun forceAnnounce(handle: TorrentHandle, why: String, peers: Int) {
        AppLog.i(TAG, "Force re-announce ($why) peers=$peers")
        runCatching { handle.forceReannounce() }
        runCatching { handle.forceDHTAnnounce() }
    }

    private fun publishProgress(handle: TorrentHandle?, state: StreamState, pct: Int) {
        val st = handle?.status()
        val peers = st?.numPeers() ?: 0
        val speed = st?.downloadPayloadRate()?.toLong() ?: 0L
        val cur = _status.value
        if (cur.state == state && !awaitingStart) _status.value = cur.copy(peers = peers, downloadSpeedBps = speed, bufferedPercent = pct)
    }

    private fun publishState(run: Run, status: StreamStatus) {
        synchronized(lifecycleLock) {
            if (current === run && !awaitingStart) _status.value = status
        }
    }

    // ---------------------------------------------------------------- pieces

    private fun pieceOf(run: Run, offsetInFile: Long): Int =
        ((run.fileStartInTorrent + offsetInFile.coerceAtLeast(0)) / run.pieceLength).toInt()

    /**
     * Keeps priorities in line with the playhead:
     * - window (~60 s): TOP with increasing deadlines; not raised any more once the cache is FULL. While a seek
     *   waits for its target piece only the target and the next piece are raised ([StreamPlan.windowRaises]); the
     *   rest of the window stays IGNORE until [completeSeekIfReady] releases it
     * - prefetch region (end of window .. ~10 min ahead): LOW, only while the cache mode is NORMAL and no seek is
     *   waiting for its target piece
     * - everything else: IGNORE (pieces leaving a region drop to IGNORE unless already downloaded)
     */
    private fun scheduleAhead(run: Run, handle: TorrentHandle, mode: StorageGuard.Mode) {
        // One planner at a time. A caller that finds it busy (an HTTP read releasing a seek) does not wait: the
        // engine tick, at most 500 ms away, picks up what it skipped.
        if (!run.scheduleLock.tryLock()) return
        try {
            completeSeekIfReady(run, handle, release = false) // this call restores the window itself
            // 1. State, read under planLock for an instant.
            val snap = synchronized(run.planLock) {
                if (run.stallPiece >= 0) return // stall focus owns the priorities until it clears
                ScheduleSnapshot(
                    run.planEpoch, run.seekPiece, run.playhead, run.window, run.prefetch,
                    run.restorePrefetch, run.resumePieces
                )
            }
            // 2. Everything that asks libtorrent, with no lock held: the player's reads never wait behind it.
            val seeking = snap.seekPiece >= 0
            val first = pieceOf(run, snap.playhead)
            val end = minOf(first + run.windowPieces - 1, run.lastPiece)
            val newWindow = first..end
            val cache = HaveCache(handle)
            val newPrefetch = if (mode == StorageGuard.Mode.NORMAL && !seeking &&
                StreamPlan.prefetchAllowed(newWindow, cache::have)
            ) {
                StreamPlan.prefetchRange(first, run.windowPieces, run.lastPiece, run.bytesPerSec, run.pieceLength)
            } else {
                IntRange.EMPTY
            }
            val oldWindow = snap.window
            val oldPrefetch = snap.prefetch
            val changed = oldWindow != newWindow || oldPrefetch != newPrefetch || snap.restore
            val ops = ArrayList<PieceOp>()
            val lowered = ArrayList<Pair<Int, String>>()
            if (changed) {
                oldWindow?.let { old ->
                    for (p in old) {
                        if (p !in newWindow && p !in snap.resumePieces && !cache.have(p)) {
                            ops.add(PieceOp(p, if (p in newPrefetch) LOW_PRIORITY else Priority.IGNORE))
                        }
                    }
                }
                for (p in oldPrefetch) {
                    if (p !in newPrefetch && p !in newWindow && p !in snap.resumePieces && !cache.have(p)) {
                        ops.add(PieceOp(p, Priority.IGNORE))
                        lowered.add(p to "prefetch off")
                    }
                }
                for (p in newPrefetch) {
                    if ((snap.restore || p !in oldPrefetch) && !cache.have(p)) {
                        ops.add(PieceOp(p, LOW_PRIORITY))
                        lowered.add(p to "prefetch")
                    }
                }
            }
            // Runs every tick, even when the window didn't move: any window piece that lost TOP gets it back.
            val raises = if (mode == StorageGuard.Mode.FULL) {
                emptyList()
            } else {
                StreamPlan.windowRaises(first, end, snap.seekPiece, run.lastPiece)
            }
            val lostTop = HashMap<Int, Boolean>()
            for (d in raises) {
                if (!cache.have(d.piece)) lostTop[d.piece] = handle.piecePriority(d.piece) != Priority.TOP_PRIORITY
            }
            // 3. The plan: committed to the shared state under planLock, from the data gathered above.
            val epoch = snap.epoch
            val committed = synchronized(run.planLock) {
                if (run.planEpoch != epoch) return@synchronized false // a seek / stall focus re-planned meanwhile
                run.restorePrefetch = false
                if (changed) {
                    for ((p, caller) in lowered) noteLowered(run, p, caller)
                    run.window = newWindow
                    run.prefetch = newPrefetch
                    run.topped.retainAll { it in newWindow }
                }
                var raised = 0
                for (d in raises) {
                    val p = d.piece
                    val toTop = lostTop[p]
                    if (toTop != null) {
                        if (toTop) {
                            ops.add(PieceOp(p, Priority.TOP_PRIORITY, d.deadlineMs))
                            // Pieces just entering the window are not a re-assert.
                            if (p in run.topped) {
                                noteLowered(run, p, "libtorrent (not lowered by the planner)")
                                raised++
                            }
                        } else {
                            ops.add(PieceOp(p, null, d.deadlineMs))
                        }
                        run.topped.add(p)
                    }
                }
                if (raised > 0) AppLog.i(TAG, "Re-asserted TOP on $raised window piece(s)")
                true
            }
            if (!committed) return
            // 4. The libtorrent calls, again with no lock held.
            applyOps(run, handle, epoch, ops)
        } finally {
            run.scheduleLock.unlock()
        }
    }

    /** What [scheduleAhead] reads from the run under planLock. */
    private class ScheduleSnapshot(
        val epoch: Int,
        val seekPiece: Int,
        val playhead: Long,
        val window: IntRange?,
        val prefetch: IntRange,
        val restore: Boolean,
        val resumePieces: List<Int>
    )

    /** One libtorrent call decided under planLock and made outside it: a priority and/or a deadline (-1 = none). */
    private class PieceOp(val piece: Int, val priority: Priority?, val deadlineMs: Int = -1)

    /** havePiece answers memoised for one planning round, so the plan is computed from data read before the lock. */
    private class HaveCache(private val handle: TorrentHandle) {
        private val known = HashMap<Int, Boolean>()
        fun have(piece: Int): Boolean = known.getOrPut(piece) { handle.havePiece(piece) }
    }

    /**
     * Makes the planned libtorrent calls without planLock. Stops at once when another planner has re-planned since
     * ([Run.planEpoch] moved on): its own calls then supersede these. At most one stale call can slip through that
     * check; the next tick re-asserts the window, so it heals. False when stopped early.
     */
    private fun applyOps(run: Run, handle: TorrentHandle, epoch: Int, ops: List<PieceOp>): Boolean {
        for (op in ops) {
            if (run.planEpoch != epoch || run.stopped) return false
            op.priority?.let { handle.piecePriority(op.piece, it) }
            if (op.deadlineMs >= 0) handle.setPieceDeadline(op.piece, op.deadlineMs)
        }
        return true
    }

    /** Lowers a piece on purpose; logs the first time each [caller] lowers a window piece. Call under planLock. */
    private fun lower(run: Run, handle: TorrentHandle, piece: Int, priority: Priority, caller: String) {
        noteLowered(run, piece, caller)
        handle.piecePriority(piece, priority)
    }

    private fun noteLowered(run: Run, piece: Int, caller: String) {
        run.topped.remove(piece)
        if (run.window?.contains(piece) == true && run.loweredBy.add(caller)) {
            AppLog.i(TAG, "Window piece $piece lowered by $caller")
        }
    }

    /**
     * Ends the seek once its target piece is present: logs the time, then (when [release]) raises the deferred
     * window pieces with the normal ramp and restores the prefetch right away via [scheduleAhead], instead of
     * waiting for the next 500 ms engine tick. [scheduleAhead] passes `release = false`: it restores them itself.
     */
    private fun completeSeekIfReady(run: Run, handle: TorrentHandle, release: Boolean = true) {
        val target = synchronized(run.planLock) { run.seekPiece }
        if (target < 0 || !handle.havePiece(target)) return // the libtorrent call is made without planLock
        val done = synchronized(run.planLock) {
            if (run.seekPiece != target) return@synchronized false
            run.seekPiece = -1
            run.planEpoch++
            AppLog.i(TAG, "Seek target ready in ${(System.nanoTime() - run.seekStartedNanos) / 1_000_000} ms")
            true
        }
        if (done && release) scheduleAhead(run, handle, run.lastMode)
    }

    /**
     * Moves the playhead to [offset] and, if its piece lies outside the current window and prefetch (and is not a
     * downloaded startup piece), re-plans for a seek:
     * stale deadlines cleared, old window + prefetch (not downloaded) IGNORE, target TOP with deadline 0, the next
     * piece TOP with deadline 300 ms, the rest of the new window IGNORE (deferred) and prefetch paused until the
     * target is present.
     */
    private fun moveTo(run: Run, handle: TorrentHandle, offset: Long, first: Int, fromPlayer: Boolean = true) {
        val seeked = synchronized(run.planLock) {
            if (fromPlayer && leftBehind(run, first)) return@synchronized false
            val oldWindow = run.window
            val have = { p: Int -> handle.havePiece(p) }
            if (!StreamPlan.movesPlayhead(oldWindow, first, run.startupSet, have)) return@synchronized false
            run.playhead = offset
            val seek = StreamPlan.isSeek(oldWindow, first, run.prefetch, run.startupSet, have)
            if (!seek) return@synchronized false // scheduleAhead slides the window to the new playhead
            run.planEpoch++ // a scheduleAhead in flight must not commit or apply its plan over this one
            endStallFocus(run) // the seek re-plans everything below
            // The player's own target replaces the estimate: drop the resume pieces it does not cover.
            for (p in run.resumePieces) if (!handle.havePiece(p)) lower(run, handle, p, Priority.IGNORE, "seek")
            run.resumePieces = emptyList()
            runCatching { handle.clearPieceDeadlines() }
            val plan = StreamPlan.seekPlan(oldWindow, run.prefetch, first, run.windowPieces, run.lastPiece) {
                handle.havePiece(it)
            }
            run.topped.clear() // clearPieceDeadlines() lowered every deadline piece
            for (p in plan.ignore) lower(run, handle, p, Priority.IGNORE, "seek")
            for (p in plan.deferred) lower(run, handle, p, Priority.IGNORE, "seek deferred")
            if (!run.cacheFull) {
                for (d in plan.top) {
                    handle.piecePriority(d.piece, Priority.TOP_PRIORITY)
                    handle.setPieceDeadline(d.piece, d.deadlineMs)
                }
            }
            run.window = plan.window
            run.prefetch = IntRange.EMPTY
            run.seekPiece = first
            run.seekStartedNanos = System.nanoTime()
            AppLog.i(
                TAG,
                "Seek to piece $first (window=${plan.window.first}..${plan.window.last} ignored=${plan.ignore.size} " +
                    "raised=${plan.top.size} deferred=${plan.deferred.size} peers=${run.peers})"
            )
            if (run.peers < StreamPlan.MIN_PEERS_BEFORE_REANNOUNCE) forceAnnounce(handle, "seek", run.peers)
            true
        }
        // Outside planLock: it asks libtorrent and may release the window right away.
        if (seeked) completeSeekIfReady(run, handle)
    }

    /**
     * Enters stall focus ([StreamPlan.stallFocusPlan]) when a read in the window, or while buffering the startup
     * buffer, has waited too long; leaves it once the wait is over. Not used while a seek is pending (that already
     * requests only the target and the next piece) or with a full cache.
     */
    private fun updateStallFocus(run: Run, handle: TorrentHandle) {
        completeStallFocusIfDone(run, handle)
        val snap = synchronized(run.planLock) {
            if (run.stallPiece >= 0 || run.cacheFull || run.seekPiece >= 0) return
            val window = run.window ?: return
            StallSnapshot(run.planEpoch, window, run.prefetch, run.resumePieces)
        }
        // Everything that asks libtorrent happens here, without planLock.
        val window = snap.window
        val cache = HaveCache(handle)
        val have = cache::have
        val target: Int
        val wanted: List<Int>
        if (run.ready) {
            target = StreamPlan.stallTarget(run.waits.values.map { it.piece to it.ageMs() }, window, have) ?: return
            wanted = window.toList()
        } else {
            // No reads before READY (no URL yet): the wait is the startup buffer itself.
            val bufferingMs = (System.nanoTime() - run.bufferingSinceNanos) / 1_000_000
            if (bufferingMs <= StreamPlan.STALL_FOCUS_AFTER_MS) return
            target = run.startupSet.let { set -> set.sorted().firstOrNull { !have(it) } } ?: return
            wanted = run.startupSet.sorted() + snap.resumePieces + window.toList()
        }
        // Without the queue we can't tell which prefetch pieces are partial: ignore none of them.
        val queue = runCatching { handle.downloadQueue.associateBy { it.pieceIndex() } }.getOrNull()
        val plan = StreamPlan.stallFocusPlan(
            target, wanted, snap.prefetch, have,
            hasBlocks = { p ->
                queue == null || queue[p]?.let { it.finished() + it.writing() + it.requested() > 0 } == true
            },
            keep = run.waits.values.map { it.piece }.toSet()
        )
        var epoch = 0
        val started = synchronized(run.planLock) {
            if (run.planEpoch != snap.epoch || run.stallPiece >= 0 || run.cacheFull || run.seekPiece >= 0) {
                return@synchronized false
            }
            run.stallPiece = target
            run.stallStartedNanos = System.nanoTime()
            for (p in plan.ignore) noteLowered(run, p, "stall focus")
            run.topped.clear()
            run.planEpoch++
            epoch = run.planEpoch
            true
        }
        if (!started) return
        AppLog.i(TAG, "Stall focus on piece $target")
        // The calls, without planLock, stopping if a seek re-plans meanwhile.
        val ignore = plan.ignore.map { PieceOp(it, Priority.IGNORE) }
        if (!applyOps(run, handle, epoch, ignore)) return
        // One clear instead of per-piece resets: the per-piece reset_piece_deadline churn coincided with a native
        // heap crash (Scudo "invalid chunk state") on a libtorrent thread. Clearing lowers the deadline pieces to
        // LOW; plan.noDeadline / plan.top raise the wanted ones again below.
        runCatching { handle.clearPieceDeadlines() }
        val ops = ArrayList<PieceOp>(ignore)
        for (p in plan.noDeadline) ops.add(PieceOp(p, Priority.TOP_PRIORITY))
        for (d in plan.top) ops.add(PieceOp(d.piece, Priority.TOP_PRIORITY, d.deadlineMs))
        applyOps(run, handle, epoch, ops)
    }

    /** What [updateStallFocus] reads from the run under planLock. */
    private class StallSnapshot(val epoch: Int, val window: IntRange, val prefetch: IntRange, val resumePieces: List<Int>)

    /** Ends stall focus once its piece arrived, nobody waits for it any more, or the cache is full. */
    private fun completeStallFocusIfDone(run: Run, handle: TorrentHandle) {
        val target = synchronized(run.planLock) { run.stallPiece }
        if (target < 0) return
        val done = run.cacheFull || (run.ready && run.waits.values.none { it.piece == target }) ||
            handle.havePiece(target) // asked without planLock
        if (done) clearStallFocus(run, handle, only = target)
    }

    /**
     * Restores the normal plan: [scheduleAhead] once READY, else the startup and resume deadlines. With [only] set,
     * only that stall piece is cleared (a newer stall focus is left alone). The libtorrent calls run without planLock.
     */
    private fun clearStallFocus(run: Run, handle: TorrentHandle, only: Int = -1) {
        val (ready, resume) = synchronized(run.planLock) {
            if (only >= 0 && run.stallPiece != only) return
            if (!endStallFocus(run)) return
            run.ready to run.resumePieces
        }
        if (ready) {
            scheduleAhead(run, handle, run.lastMode)
        } else {
            (run.startupSet.sorted() + resume).forEachIndexed { order, p ->
                if (!handle.havePiece(p)) handle.setPieceDeadline(p, StreamPlan.startupDeadlineMs(order))
            }
        }
    }

    /** Leaves stall focus without touching priorities. False when it was not active. Call under planLock. */
    private fun endStallFocus(run: Run): Boolean {
        if (run.stallPiece < 0) return false
        run.stallPiece = -1
        run.planEpoch++
        run.restorePrefetch = true
        AppLog.i(TAG, "Stall focus cleared after ${(System.nanoTime() - run.stallStartedNanos) / 1_000_000} ms")
        return true
    }

    // ---------------------------------------------------------------- block data: eviction and diagnostics

    /**
     * Asks libtorrent for the download queue with its block states (the Java PartialPieceInfo has no blocks; they
     * come with [PieceInfoAlert]). One request serves both uses:
     * - every [StreamPlan.EVICT_CHECK_INTERVAL_MS], pieces urgent for longer than [StreamPlan.EVICT_URGENT_AFTER_MS]
     *   (startup pieces before READY, the seek target, the stall-focus piece), for [evictSlowPeers];
     * - debug builds, every [StreamPlan.DIAG_INTERVAL_MS], pieces waited on longer than
     *   [StreamPlan.BLOCK_DIAG_AFTER_MS], for [logBlockDiag].
     */
    private fun requestBlockData(
        run: Run,
        handle: TorrentHandle,
        st: TorrentStatus,
        startupPieces: List<Int>,
        ready: Boolean
    ) {
        val nowMs = System.nanoTime() / 1_000_000
        val urgent = LinkedHashSet<Int>()
        synchronized(run.planLock) {
            if (!ready) urgent.addAll(startupPieces)
            if (run.seekPiece >= 0) urgent.add(run.seekPiece)
            if (run.stallPiece >= 0) urgent.add(run.stallPiece)
        }
        urgent.removeAll { handle.havePiece(it) }
        // Rescue also covers a read that waits but has not reached stall focus yet.
        // Throttled like eviction: a download-queue request every engine tick is needless native traffic.
        val rescue = LinkedHashSet<Int>()
        if (nowMs - run.lastRescueMs >= StreamPlan.RESCUE_CHECK_INTERVAL_MS) {
            rescue.addAll(urgent)
            for (w in run.waits.values) if (w.ageMs() >= StreamPlan.RESCUE_AFTER_MS) rescue.add(w.piece)
            rescue.removeAll { handle.havePiece(it) }
            if (rescue.isNotEmpty()) run.lastRescueMs = nowMs
        }
        run.urgentSince.keys.retainAll(urgent)
        for (p in urgent) run.urgentSince.getOrPut(p) { nowMs }

        var overdue = emptySet<Int>()
        if (nowMs - run.lastEvictCheckMs >= StreamPlan.EVICT_CHECK_INTERVAL_MS) {
            overdue = run.urgentSince.filterValues { nowMs - it > StreamPlan.EVICT_URGENT_AFTER_MS }.keys.toSet()
        }

        val diag = LinkedHashSet<Int>()
        if (AppConfig.debug && nowMs - run.lastBlockDiagMs >= StreamPlan.DIAG_INTERVAL_MS) {
            for (w in run.waits.values) if (w.ageMs() > StreamPlan.BLOCK_DIAG_AFTER_MS) diag.add(w.piece)
            if (!ready && (System.nanoTime() - run.bufferingSinceNanos) / 1_000_000 > StreamPlan.BLOCK_DIAG_AFTER_MS) {
                diag.addAll(startupPieces.filter { !handle.havePiece(it) }.take(StreamPlan.DIAG_MAX_PIECES))
            }
            diag.removeAll { handle.havePiece(it) }
        }
        if (!ready && nowMs - run.lastTailLogMs >= StreamPlan.STARTUP_TAIL_LOG_MS &&
            StreamPlan.startupProgress(startupPieces) { handle.havePiece(it) } >= StreamPlan.STARTUP_TAIL_PERCENT
        ) {
            val missing = startupPieces.filter { !handle.havePiece(it) }
            if (missing.isNotEmpty()) {
                run.lastTailLogMs = nowMs
                AppLog.i(TAG, "Startup tail: missing pieces ${missing.joinToString()}")
                diag.addAll(missing)
            }
        }
        if (rescue.isEmpty() && nowMs - run.lastRescueMs >= StreamPlan.RESCUE_CHECK_INTERVAL_MS) {
            run.rescueClock.clear()
        }
        if (overdue.isEmpty() && diag.isEmpty() && rescue.isEmpty()) return
        if (overdue.isNotEmpty()) run.lastEvictCheckMs = nowMs
        if (diag.isNotEmpty() && AppConfig.debug) run.lastBlockDiagMs = nowMs
        runCatching {
            val rates = handle.peerInfo().associate { StreamPlan.peerKey(it.ip()) to it.downSpeed().toLong() }
            // Peers that have each urgent piece: the wait-based rescue only evicts when somebody else can take over.
            val availability = if (rescue.isEmpty()) null else runCatching { handle.pieceAvailability() }.getOrNull()
            run.blockRequest = BlockRequest(
                diag.toList(), overdue, rates, st.downloadPayloadRate().toLong(), rescue
            ) { p -> availability?.getOrNull(p) ?: -1 }
            handle.swig().post_download_queue()
        }
    }

    private fun blockDataListener(run: Run) = object : AlertListener {
        override fun types(): IntArray = intArrayOf(AlertType.PIECE_INFO.swig())

        // The alert's data is only valid during this call.
        override fun alert(alert: Alert<*>) {
            if (alert is PieceInfoAlert) readBlockData(run, alert)
        }
    }

    private fun readBlockData(run: Run, alert: PieceInfoAlert) {
        val request = run.blockRequest ?: return
        run.blockRequest = null
        val queue = alert.pieceInfo
        val blocks = alert.blockData
        // libtorrent stores the blocks as one equal-sized slot per queued piece, in queue order.
        val slot = if (queue.isEmpty()) 0 else blocks.size / queue.size
        fun blocksOf(i: Int): List<BlockInfo> =
            if (i < 0) emptyList() else blocks.subList(i * slot, i * slot + minOf(queue[i].blocksInPiece(), slot))

        val held = ArrayList<StreamPlan.HeldBlock>()
        for (p in request.urgentPieces) {
            for (block in blocksOf(queue.indexOfFirst { it.pieceIndex() == p })) {
                if (block.state() != BlockInfo.BlockState.REQUESTED) continue
                held.add(StreamPlan.HeldBlock(StreamPlan.peerKey(block.peer().toString()), p))
            }
        }
        val tails = request.rescuePieces.mapNotNull { p ->
            val i = queue.indexOfFirst { it.pieceIndex() == p }
            if (i < 0) return@mapNotNull null
            val own = blocksOf(i)
            val holders = own.filter { it.state() == BlockInfo.BlockState.REQUESTED }
                .map { StreamPlan.peerKey(it.peer().toString()) }
            val done = own.count {
                it.state() == BlockInfo.BlockState.WRITING || it.state() == BlockInfo.BlockState.FINISHED
            }
            StreamPlan.UrgentPiece(
                p, queue[i].blocksInPiece() - holders.size - done, holders, request.availability(p)
            )
        }
        if (held.isNotEmpty() || tails.isNotEmpty()) {
            run.evictionInput = EvictionInput(held, request.peerRates, request.totalRate, tails)
        }
        for (p in request.diagPieces) {
            val i = queue.indexOfFirst { it.pieceIndex() == p }
            logBlockDiag(run, p, if (i >= 0) queue[i].blocksInPiece() else null, blocksOf(i), request.peerRates)
        }
    }

    private fun logBlockDiag(run: Run, piece: Int, queued: Int?, own: List<BlockInfo>, rates: Map<String, Long>) {
        val total = queued ?: run.info?.let { (it.pieceSize(piece) + BLOCK_SIZE - 1) / BLOCK_SIZE } ?: 0
        val requested = own.filter { it.state() == BlockInfo.BlockState.REQUESTED }
        val writing = own.count { it.state() == BlockInfo.BlockState.WRITING }
        val finished = own.count { it.state() == BlockInfo.BlockState.FINISHED }
        val peers = requested.map { StreamPlan.peerKey(it.peer().toString()) }.distinct()
            .map { it to rates[it]?.toInt() }
        AppLog.d(
            TAG,
            StreamPlan.blockDiagLine(
                piece, total - requested.size - writing - finished, requested.size, writing, finished, peers
            )
        )
    }

    /** Blocks the addresses [StreamPlan.evictionCandidates] picks; libtorrent drops them and re-requests their blocks. */
    private fun evictSlowPeers(run: Run) {
        val input = run.evictionInput ?: return
        run.evictionInput = null
        val nowMs = System.nanoTime() / 1_000_000
        while (run.evictionTimes.firstOrNull()?.let { nowMs - it >= StreamPlan.EVICT_WINDOW_MS } == true) {
            run.evictionTimes.removeFirst()
        }
        val rescued = StreamPlan.lastBlockRescue(
            input.urgent, run.rescueClock, nowMs, input.rates, run.peers, run.evictionTimes.size
        ).filter { StreamPlan.peerIp(it.peer) !in run.bannedUntil }
        val taken = rescued.map { StreamPlan.peerIp(it.peer) }.toSet()
        val picked = rescued + StreamPlan.evictionCandidates(
            input.blocks.filter { StreamPlan.peerIp(it.peer).let { ip -> ip !in run.bannedUntil && ip !in taken } },
            input.rates, input.totalRate, run.peers, run.evictionTimes.size + rescued.size
        )
        if (picked.isEmpty()) return
        for (e in picked) {
            val ip = StreamPlan.peerIp(e.peer)
            if (runCatching { Address.parseIp(ip) }.isFailure) continue
            run.bannedUntil[ip] = nowMs + StreamPlan.EVICT_BAN_MS
            run.evictionTimes.addLast(nowMs)
            AppLog.i(
                TAG,
                "Evicted peer ${e.peer} (rate ${e.rateBps / 1024} KB/s, held ${e.blocks} blocks of piece ${e.piece}" +
                    (if (e.waited) ", unchanged for ${StreamPlan.RESCUE_WAIT_MS} ms" else "") + ")"
            )
        }
        applyIpFilter(run)
    }

    private fun expireBans(run: Run) {
        val nowMs = System.nanoTime() / 1_000_000
        val expired = run.bannedUntil.filterValues { it <= nowMs }.keys.toList()
        if (expired.isEmpty()) return
        for (ip in expired) {
            run.bannedUntil.remove(ip)
            if (AppConfig.debug) AppLog.d(TAG, "Unbanned $ip")
        }
        applyIpFilter(run)
    }

    /** Replaces the session's IP filter with the current bans (nothing else uses it). */
    private fun applyIpFilter(run: Run) {
        runCatching {
            val filter = ip_filter()
            val blocked = ip_filter.access_flags.blocked.swigValue().toLong()
            for (ip in run.bannedUntil.keys) {
                val address = Address.parseIp(ip).swig()
                filter.add_rule(address, address, blocked)
            }
            // release() marks the run under this lock before it stops the session.
            synchronized(run) {
                if (!run.released) run.manager?.swig()?.set_ip_filter(filter)
            }
        }.onFailure { AppLog.w(TAG, "Could not update the IP filter", it) }
    }

    /** FINISHED safety net: resume, log at WARN with the peer counts before; [checkHealOutcome] logs the counts after. */
    private fun resumeAfterFinished(run: Run, handle: TorrentHandle, st: TorrentStatus, missing: String) {
        if (run.healAtMs == 0L) {
            run.healAtMs = System.nanoTime() / 1_000_000
            run.healPeersBefore = st.numPeers()
            run.healSeedsBefore = st.numSeeds()
            AppLog.w(
                TAG,
                "Torrent reports ${st.state()} with $missing missing; resuming " +
                    "(peers=${run.healPeersBefore} seeds=${run.healSeedsBefore})"
            )
        }
        runCatching { handle.resume() }
    }

    private fun checkHealOutcome(run: Run, st: TorrentStatus) {
        if (run.healAtMs == 0L) return
        if (System.nanoTime() / 1_000_000 - run.healAtMs < HEAL_CHECK_AFTER_MS) return
        AppLog.w(
            TAG,
            "Self-heal result ${HEAL_CHECK_AFTER_MS / 1000} s after resume: peers ${run.healPeersBefore} -> ${st.numPeers()}, " +
                "seeds ${run.healSeedsBefore} -> ${st.numSeeds()}"
        )
        run.healAtMs = 0L
    }

    /**
     * Pending seek (target + next) or startup pieces whose finished-block count stopped moving are set to IGNORE and
     * straight back to TOP with deadline 0 ([StreamPlan.shouldKick]). Only pieces in the download queue are watched:
     * the others have no outstanding requests.
     */
    private fun kickStuckPieces(run: Run, handle: TorrentHandle, startupPieces: List<Int>, ready: Boolean) {
        // Under planLock: a blocked read must never see the momentary IGNORE and abandon itself.
        synchronized(run.planLock) {
            val target = run.seekPiece
            val pending = when {
                run.cacheFull -> emptyList()
                target >= 0 -> StreamPlan.seekFocus(target, run.lastPiece).map { it.piece }
                !ready -> startupPieces
                else -> emptyList()
            }.filter { !handle.havePiece(it) }
            run.progress.keys.retainAll(pending.toSet())
            if (pending.isEmpty()) return
            val queue = runCatching { handle.downloadQueue.associateBy { it.pieceIndex() } }.getOrNull() ?: return
            val nowMs = System.nanoTime() / 1_000_000
            for (p in pending) {
                val q = queue[p] ?: continue
                val finished = q.finished()
                val total = q.blocksInPiece()
                val seen = run.progress.getOrPut(p) { PieceProgress(finished, nowMs) }
                val prev = seen.finished
                if (finished != prev) {
                    seen.finished = finished
                    seen.changedAtMs = nowMs
                }
                val stuckMs = nowMs - seen.changedAtMs
                val sinceKickMs = seen.kickedAtMs?.let { nowMs - it } ?: Long.MAX_VALUE
                if (!StreamPlan.shouldKick(prev, finished, total, stuckMs, sinceKickMs)) continue
                handle.piecePriority(p, Priority.IGNORE)
                handle.piecePriority(p, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(p, 0)
                seen.kickedAtMs = nowMs
                AppLog.i(TAG, "Kicked piece $p (finished=$finished/$total, stuck $stuckMs)")
            }
        }
    }

    /**
     * Debug builds only, every [StreamPlan.DIAG_INTERVAL_MS]: for each pending seek piece (target + next) or, before
     * READY, the first missing startup pieces: blocks finished/requested/total and how many connected peers have it.
     */
    private fun logPendingPieces(run: Run, handle: TorrentHandle, startupPieces: List<Int>, ready: Boolean) {
        val seekTarget = synchronized(run.planLock) { run.seekPiece }
        val kind: String
        val pending: List<Int>
        if (seekTarget >= 0) {
            kind = "seek"
            pending = StreamPlan.seekFocus(seekTarget, run.lastPiece).map { it.piece }.filter { !handle.havePiece(it) }
        } else if (!ready) {
            kind = "startup"
            pending = startupPieces.filter { !handle.havePiece(it) }.take(StreamPlan.DIAG_MAX_PIECES)
        } else {
            return
        }
        if (pending.isEmpty()) return
        val nowMs = System.nanoTime() / 1_000_000
        if (nowMs - run.lastDiagMs < StreamPlan.DIAG_INTERVAL_MS) return
        run.lastDiagMs = nowMs
        val queue = runCatching { handle.downloadQueue.associateBy { it.pieceIndex() } }.getOrNull()
        val availability = runCatching { handle.pieceAvailability() }.getOrNull()
        for (p in pending) {
            val q = queue?.get(p)
            val total = q?.blocksInPiece()
                ?: run.info?.let { (it.pieceSize(p) + BLOCK_SIZE - 1) / BLOCK_SIZE } ?: 0
            val peers = availability?.getOrNull(p) ?: -1
            AppLog.d(
                TAG,
                StreamPlan.pendingPieceLine(kind, p, q?.finished() ?: 0, q?.requested() ?: 0, total, peers)
            )
        }
    }

    private fun windowMissing(run: Run, handle: TorrentHandle): Boolean {
        val first = pieceOf(run, run.playhead)
        val end = minOf(first + run.windowPieces - 1, run.lastPiece)
        for (p in first..end) if (!handle.havePiece(p)) return true
        return false
    }

    /** Re-raises startup pieces that are missing and no longer TOP. Returns how many were fixed. */
    private fun reassertStartup(handle: TorrentHandle, startupPieces: List<Int>): Int {
        var fixed = 0
        startupPieces.forEachIndexed { order, p ->
            if (!handle.havePiece(p) && handle.piecePriority(p) != Priority.TOP_PRIORITY) {
                handle.piecePriority(p, Priority.TOP_PRIORITY)
                handle.setPieceDeadline(p, StreamPlan.startupDeadlineMs(order))
                fixed++
            }
        }
        return fixed
    }

    /** Polls [TorrentHandle.filePriorities] every 50 ms (max 5 s) until it equals [expected]. */
    private suspend fun awaitFilePriorities(handle: TorrentHandle, expected: Array<Priority>): Boolean {
        val deadline = System.nanoTime() + FILE_PRIORITY_WAIT_MS * 1_000_000
        while (true) {
            currentCoroutineContext().ensureActive()
            val actual = handle.filePriorities()
            if (actual.size == expected.size && actual.indices.all { actual[it] == expected[it] }) return true
            if (System.nanoTime() > deadline) return false
            delay(FILE_PRIORITY_POLL_MS)
        }
    }

    // ---------------------------------------------------------------- logging (never magnet URIs or trackers)

    private fun logSelection(
        entries: List<TorrentFileEntry>,
        fileIdx: Int?,
        target: EpisodeTarget?,
        selection: FileSelection
    ) {
        val wanted = target?.let { "S${it.season ?: "?"}E${it.episode}" } ?: "none"
        val videos = entries.count { !FileSelector.isPadFile(it.path) && FileSelector.isVideo(it.path) }
        val name = selection.index?.let { entries[it].path.substringAfterLast('/') } ?: "none"
        AppLog.i(
            "FileSelect",
            "requested fileIdx=${fileIdx ?: "null"} target=$wanted videos=$videos " +
                "chosen=${selection.index ?: "null"} name=$name via=${selection.via.label}"
        )
    }

    private fun logTransition(run: Run, state: StreamState) {
        if (run.loggedState == state) return
        run.loggedState = state
        AppLog.i(TAG, "State $state")
    }

    /** One line every 5 s: connected peers (seeds among them) and peers known but not connected. */
    private fun logStats(run: Run, state: StreamState, st: TorrentStatus, speedBps: Long, startupPct: Int, windowPct: Int) {
        val nowMs = System.nanoTime() / 1_000_000
        if (nowMs - run.lastStatsLogMs < STATS_LOG_INTERVAL_MS) return
        run.lastStatsLogMs = nowMs
        val peers = st.numPeers()
        val known = runCatching { st.swig().getList_peers() }.getOrDefault(peers)
        AppLog.i(
            TAG,
            "$state peers=$peers seeds=${st.numSeeds()} known-not-connected=${(known - peers).coerceAtLeast(0)} " +
                "rate=${speedBps / 1024} KB/s startup=$startupPct% window=$windowPct% ${FdStats.summary()}"
        )
    }

    /** Once a stall has lasted 5 s, lists every active wait, once every 5 s. */
    private fun logStalledWaits(run: Run, handle: TorrentHandle, stalled: Boolean) {
        if (!stalled) {
            run.stalledSinceMs = 0L
            run.lastStallLogMs = 0L
            return
        }
        val nowMs = System.nanoTime() / 1_000_000
        if (run.stalledSinceMs == 0L) run.stalledSinceMs = nowMs
        if (nowMs - run.stalledSinceMs <= STATS_LOG_INTERVAL_MS) return
        if (nowMs - run.lastStallLogMs < STATS_LOG_INTERVAL_MS) return
        run.lastStallLogMs = nowMs
        for (w in run.waits.values) {
            val p = w.piece
            AppLog.d(TAG, "Stalled wait id=${w.id} offset=${w.offset} piece=$p priority=${handle.piecePriority(p)} age=${w.ageMs()} ms")
        }
    }

    private fun windowFill(run: Run, handle: TorrentHandle): Int {
        val first = pieceOf(run, run.playhead)
        var n = 0
        while (n < run.windowPieces && first + n <= run.lastPiece && handle.havePiece(first + n)) n++
        val possible = minOf(run.windowPieces, run.lastPiece - first + 1).coerceAtLeast(1)
        return n * 100 / possible
    }

    // ---------------------------------------------------------------- reads

    /**
     * Blocks until all pieces covering [offset, offset+len) exist, then reads them. There is no general read
     * timeout (the engine loop fails the run if no peers show up for 120 s), but a read gives up when its client
     * is gone ([isCancelled]) or [StreamPlan.abandonReason] says a seek left it behind.
     */
    private fun readFrom(run: Run, offset: Long, len: Int, isCancelled: () -> Boolean): ByteArray {
        if (offset < 0 || offset >= run.fileSize || len <= 0) return ByteArray(0)
        val out = ByteArray(minOf(len.toLong(), run.fileSize - offset).toInt())
        readIntoBuffer(run, offset, out, out.size, isCancelled)
        return out
    }

    /**
     * [readFrom] into the caller's [dest] (from index 0), so the HTTP server can reuse one buffer per connection
     * instead of a new array per read. Returns the bytes read; 0 when [offset] / [len] are outside the file.
     */
    private fun readIntoBuffer(run: Run, offset: Long, dest: ByteArray, len: Int, isCancelled: () -> Boolean): Int {
        val handle = run.handle ?: throw IOException("Engine not ready")
        if (offset < 0 || offset >= run.fileSize || len <= 0) return 0
        val n = minOf(len.toLong(), run.fileSize - offset, dest.size.toLong()).toInt()

        val first = pieceOf(run, offset)
        val last = pieceOf(run, offset + n - 1)
        // A dead connection must not move the playhead back.
        if (isCancelled()) throw IOException("Client closed")
        moveTo(run, handle, offset, first)

        var requested = false
        var wait: ActiveWait? = null
        try {
            while (true) {
                if (run.stopped) throw IOException("Stream stopped")
                completeSeekIfReady(run, handle) // exact "Seek target ready" timing, not the 500 ms engine tick
                completeStallFocusIfDone(run, handle)
                var missing = -1
                for (p in first..last) {
                    if (!handle.havePiece(p)) { missing = p; break }
                }
                if (missing < 0) break
                val w = wait ?: ActiveWait(run.nextWaitId.incrementAndGet(), offset, missing, System.nanoTime())
                    .also { wait = it; run.waits[it.id] = it }
                w.piece = missing
                if (isCancelled()) abandon(w, "client-closed", "Client closed")
                if (!requested && !run.cacheFull) {
                    requested = true
                    for (p in missing..last) {
                        if (!handle.havePiece(p)) {
                            handle.piecePriority(p, Priority.TOP_PRIORITY)
                            handle.setPieceDeadline(p, 1)
                        }
                    }
                }
                // After the request above, so a fresh read is never judged before its pieces were raised.
                val ignored = handle.piecePriority(missing) == Priority.IGNORE // libtorrent call: not under planLock
                val reason = synchronized(run.planLock) {
                    StreamPlan.abandonReason(missing, run.window, run.prefetch, ignored, w.ageMs())
                }
                if (reason != null && !handle.havePiece(missing)) abandon(w, reason, "superseded")
                sleepQuietly(40)
            }
        } finally {
            wait?.let {
                run.waits.remove(it.id)
                if (!run.stopped) runCatching { completeStallFocusIfDone(run, handle) }
            }
        }

        val ch = openChannel(run)
        val buf = ByteBuffer.wrap(dest, 0, n)
        var pos = offset
        while (buf.hasRemaining()) {
            val c = ch.read(buf, pos)
            if (c < 0) throw IOException("Unexpected end of file at $pos")
            pos += c
        }
        return n
    }

    private fun abandon(wait: ActiveWait, reason: String, message: String): Nothing {
        AppLog.i(TAG, "Abandoned read id=${wait.id} piece=${wait.piece} reason=$reason")
        throw IOException(message)
    }

    private fun openChannel(run: Run): FileChannel {
        synchronized(run.channelLock) {
            run.channel?.let { if (it.isOpen) return it }
            val file = File(run.saveDir, run.filePath)
            while (!file.exists()) {
                if (run.stopped) throw IOException("Stream stopped")
                sleepQuietly(40)
            }
            if (run.stopped) throw IOException("Stream stopped") // don't reopen a channel release() already closed
            // RandomAccessFile works on API 24; FileChannel.open(Path) needs API 26.
            val ch = RandomAccessFile(file, "r").channel
            run.channel = ch
            return ch
        }
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted")
        }
    }
}
