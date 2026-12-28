package com.shinibourne.dutchman.data.torrent

import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.data.addon.TorrentOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** What a metadata-only connection learned about one source. */
data class ProbeResult(
    val infoHash: String,
    val fileIdx: Int?,
    val connectedPeers: Int,
    val connectedSeeds: Int,
    /** 0 when [failed]. */
    val pieceLengthBytes: Int,
    val metadataMs: Long,
    val failed: Boolean
)

data class ProbeCounts(val peers: Int, val seeds: Int)

/** Metadata-only torrents. Implemented by [TorrentEngine]; faked in tests. */
interface ProbeSession {
    /** Adds the torrent in upload mode: no piece is ever requested. */
    fun add(infoHash: String, trackers: List<String>)

    /** Piece length once metadata has arrived (every file is then set to don't-download), else null. */
    fun pieceLength(infoHash: String): Int?

    fun counts(infoHash: String): ProbeCounts

    /** Removes the torrent and its probe temp data. */
    fun remove(infoHash: String)

    /** Returns quickly; the slow part runs in the background. */
    fun close()
}

interface ProbeEngine {
    val status: StateFlow<StreamStatus>

    /** Null while a stream is starting or running. */
    fun openProbeSession(root: File): ProbeSession?
}

/** True while probing is not allowed. */
val StreamStatus.isStreaming: Boolean
    get() = state != StreamState.IDLE && state != StreamState.ERROR

/**
 * Connects to the top sources just long enough to learn their piece size and how fast metadata arrives.
 *
 * TODO: hand the fetched torrent_info bytes to the stream start, so it can skip FETCHING_METADATA.
 */
class SourceProbe(
    private val engine: ProbeEngine,
    private val root: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val log: (String) -> Unit = { line -> AppLog.i(TAG, line) }
) {
    /**
     * Probes the first [MAX_OPTIONS] of [options] (already ranked), [MAX_PARALLEL] at a time, for at most
     * [TOTAL_TIMEOUT_MS]. A probe cut off by that cap emits nothing: the source stays "unprobed".
     */
    fun probe(options: List<TorrentOption>): Flow<ProbeResult> = channelFlow {
        val top = options.take(MAX_OPTIONS)
        if (top.isEmpty()) return@channelFlow
        val session = engine.openProbeSession(root) ?: return@channelFlow
        try {
            withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
                val slots = Semaphore(MAX_PARALLEL)
                // One torrent per hash: two files of the same pack share the probe.
                top.groupBy { it.infoHash.lowercase() }.values.forEach { same ->
                    launch {
                        slots.withPermit {
                            val result = probeOne(session, same.first())
                            same.forEach { send(result.copy(infoHash = it.infoHash, fileIdx = it.fileIdx)) }
                        }
                    }
                }
            }
        } finally {
            session.close()
        }
    }.flowOn(dispatcher)

    private suspend fun probeOne(session: ProbeSession, option: TorrentOption): ProbeResult {
        val name = option.site ?: option.source ?: "unknown"
        val hash = option.infoHash
        val startedAt = nowMs()
        fun failure(reason: String): ProbeResult {
            log("probe $name failed reason=$reason")
            return ProbeResult(hash, option.fileIdx, 0, 0, 0, nowMs() - startedAt, failed = true)
        }
        return try {
            session.add(hash, option.trackers)
            val pieceLength = withTimeoutOrNull(METADATA_TIMEOUT_MS) {
                var found = session.pieceLength(hash)
                while (found == null) {
                    delay(POLL_MS)
                    found = session.pieceLength(hash)
                }
                found
            }
            if (pieceLength == null) {
                failure("timeout")
            } else {
                val metadataMs = nowMs() - startedAt
                delay(SAMPLE_AFTER_MS)
                val counts = session.counts(hash)
                // Peer counts of a cold session are far too low: logged only, never ranked or shown.
                log(
                    "probe $name piece=${megabytes(pieceLength)}MB meta=${metadataMs}ms " +
                        "peers=${counts.peers}(cold) seeds=${counts.seeds}(cold)"
                )
                ProbeResult(hash, option.fileIdx, counts.peers, counts.seeds, pieceLength, metadataMs, failed = false)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            failure("error")
        } finally {
            runCatching { session.remove(hash) }
        }
    }

    companion object {
        const val TAG = "SourceProbe"
        const val MAX_OPTIONS = 4
        const val MAX_PARALLEL = 4
        const val METADATA_TIMEOUT_MS = 6_000L
        const val SAMPLE_AFTER_MS = 0L
        const val TOTAL_TIMEOUT_MS = 8_000L
        private const val POLL_MS = 250L

        /** "4", or "0.5" below one megabyte. */
        fun megabytes(bytes: Int): String =
            if (bytes >= 1 shl 20) (bytes shr 20).toString() else "%.1f".format(java.util.Locale.US, bytes / 1048576.0)
    }
}
