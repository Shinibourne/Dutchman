package com.shinibourne.dutchman.data.torrent

import com.shinibourne.dutchman.data.playback.PackEpisodes
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.data.debrid.DebridFiles
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.debrid.DebridSession
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

object StreamStarter {
    /** Starts [option] from the debrid service when one is set up and has it, else from peers. */
    suspend fun start(option: TorrentOption, startPositionMs: Long?, resumeDurationMs: Long?) {
        val fromPeers = {
            TorrentEngine.start(
                option.infoHash, option.fileIdx, option.trackers, option.runtimeSeconds, startPositionMs, resumeDurationMs,
                option.target
            )
        }
        val provider = runCatching { DebridSession.provider() }.getOrNull()
        currentCoroutineContext().ensureActive()
        if (provider == null || DebridSession.knownUncached(option.infoHash)) {
            fromPeers()
        } else {
            TorrentEngine.startExternal(
                provider.name,
                open = { onCached -> DebridSession.open(provider, option, onCached) },
                onFailure = { DebridSession.failed(provider.name, option.infoHash, it) },
                fallback = fromPeers
            )
        }
    }

    /** [option], which is playing, for the [next] episode, when its torrent has that too; null = pick a source. */
    fun nextInPack(option: TorrentOption, next: NextEpisode): TorrentOption? {
        val torrent = TorrentEngine.playing(option.infoHash)
            ?: DebridSession.known.value[option.infoHash.lowercase()]
                ?.takeIf { it.isNotEmpty() && it != DebridFiles.UNLISTED }
                ?.let { files -> PlayingTorrent(DebridFiles.entries(files), null) }
        return PackEpisodes.next(option, next, torrent).also {
            AppLog.i("NextEpisode", "${next.label}: files=${torrent?.files?.size ?: "unknown"} pack=${option.isPack} same torrent=${it != null}")
        }
    }
}
