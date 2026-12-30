package com.shinibourne.dutchman.data.torrent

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
}
