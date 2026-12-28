package com.shinibourne.dutchman.data.torrent

/** STALLED: the player is waiting on pieces that haven't arrived yet; it resumes on its own. */
enum class StreamState { IDLE, FETCHING_METADATA, BUFFERING, READY, STALLED, ERROR }

/**
 * @property bufferedPercent BUFFERING: progress of the initial head/tail buffer.
 *   READY/STALLED: how much of the read-ahead window after the playhead is already downloaded.
 * @property streamUrl set once the stream is READY (and while STALLED).
 */
data class StreamStatus(
    val state: StreamState = StreamState.IDLE,
    val peers: Int = 0,
    val downloadSpeedBps: Long = 0,
    val bufferedPercent: Int = 0,
    val streamUrl: String? = null,
    val fileName: String? = null,
    val error: String? = null,
    /** A seek is still waiting for its target piece. */
    val seekPending: Boolean = false,
    /** The debrid service the stream comes from; null when it comes from peers. */
    val debridName: String? = null
) {
    val debrid: Boolean get() = debridName != null
}
