package com.shinibourne.dutchman.data.debrid

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import java.io.IOException

/** One file of a torrent as a debrid service lists it. [name] is the path inside the torrent. */
data class DebridFile(val id: Int?, val name: String, val shortName: String, val size: Long)

/** A playable link. [url] carries a signature: never log it. */
data class DebridLink(
    val url: String,
    val fileName: String,
    val size: Long,
    /** TorBox: what a new link is asked for. */
    val torrentId: Long = 0,
    val fileId: Int = 0,
    /** Premiumize: the torrent and the path inside it. */
    val hash: String = "",
    val path: String = ""
) {
    override fun toString(): String = "DebridLink(torrentId=$torrentId, fileId=$fileId)"
}

data class DebridAccount(val plan: String, val expiresAt: String?, val email: String?, val usage: String? = null) {
    /** "Connected · Pro · until 2027-01-31" */
    val summary: String
        get() = listOfNotNull("Connected", plan, expiresAt?.takeIf { it.length >= 10 }?.let { "until ${it.take(10)}" }, usage)
            .joinToString(" · ")
}

/**
 * A service error. [code] is the service's error code (or "HTTP_nnn" / "NETWORK"); [message] is safe to show and
 * never holds a key or a URL.
 */
class DebridException(val code: String, message: String, val httpStatus: Int = 200) : IOException(message)

/** A debrid service. Real-Debrid and AllDebrid would implement this too. */
interface DebridProvider {
    val name: String

    /**
     * Only the cached hashes are returned, keyed by lowercase hash, with their files, or [DebridFiles.UNLISTED] when
     * the service doesn't list them.
     */
    suspend fun checkCached(hashes: List<String>): Map<String, List<DebridFile>>

    /** A fresh link for [option]'s file (the episode [target] in a pack). */
    suspend fun resolve(option: TorrentOption, target: EpisodeTarget?): DebridLink

    /** A new URL for the same file, for when [link] has expired. */
    suspend fun refresh(link: DebridLink): DebridLink

    suspend fun account(): DebridAccount
}
