package com.shinibourne.dutchman.data.torrent

import java.net.URLEncoder

object MagnetUri {
    /** Popular public trackers added to every magnet (after the source's own trackers, deduped). */
    val DEFAULT_TRACKERS: List<String> = listOf(
        "udp://tracker.opentrackr.org:1337/announce",
        "udp://open.stealth.si:80/announce",
        "udp://tracker.torrent.eu.org:451/announce",
        "udp://exodus.desync.com:6969/announce"
    )

    private val HEX_HASH = Regex("^[0-9a-fA-F]{40}$")

    fun isValidInfoHash(infoHash: String): Boolean = HEX_HASH.matches(infoHash)

    /** [trackers] then [DEFAULT_TRACKERS], trimmed, blanks dropped, duplicates removed (case-insensitive, trailing `/` ignored). */
    fun mergeTrackers(trackers: List<String>): List<String> {
        val seen = HashSet<String>()
        return (trackers + DEFAULT_TRACKERS).map { it.trim() }.filter { it.isNotEmpty() }
            .filter { seen.add(it.lowercase().trimEnd('/')) }
    }

    /**
     * Builds `magnet:?xt=urn:btih:<hash>&tr=<tracker>...` with the source's trackers plus [DEFAULT_TRACKERS].
     * Blank and duplicate trackers are dropped.
     */
    fun build(infoHash: String, trackers: List<String>): String {
        require(isValidInfoHash(infoHash)) { "Invalid info hash" }
        val sb = StringBuilder("magnet:?xt=urn:btih:").append(infoHash.lowercase())
        mergeTrackers(trackers).forEach {
            sb.append("&tr=").append(URLEncoder.encode(it, "UTF-8"))
        }
        return sb.toString()
    }

    /** 40-char hex info hash to its 20 raw bytes. */
    fun hexToBytes(infoHash: String): ByteArray {
        require(isValidInfoHash(infoHash)) { "Invalid info hash" }
        return ByteArray(20) { infoHash.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}
