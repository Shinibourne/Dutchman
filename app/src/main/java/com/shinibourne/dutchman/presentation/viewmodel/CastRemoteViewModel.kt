package com.shinibourne.dutchman.presentation.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.cast.CastDevice
import com.shinibourne.dutchman.data.cast.CastNotificationActions
import com.shinibourne.dutchman.data.cast.CastSession
import com.shinibourne.dutchman.data.cast.CastTransportState
import com.shinibourne.dutchman.data.playback.AutoplayPolicy
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.data.settings.SettingsStore
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.ui.player.TransferPill
import com.shinibourne.dutchman.ui.player.TransferPills
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Everything the cast remote and the mini bar draw. */
data class CastRemoteState(
    /** CASTING: the TV is playing. */
    val casting: Boolean = false,
    /** STARTING: the TV is being connected. */
    val connecting: Boolean = false,
    val deviceName: String = "",
    val title: String = "",
    val subtitle: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = -1L,
    val playing: Boolean = false,
    /** The TV is buffering or switching: the play circle shows a spinner. */
    val busy: Boolean = false,
    /** TV volume 0..100; null while unknown. */
    val volume: Int? = null,
    val next: NextEpisode? = null,
    val pill: TransferPill? = null,
    /** The "Up next in 5 s" countdown is running. */
    val countingDown: Boolean = false,
    /** The next episode is being put on the TV. */
    val loadingNext: Boolean = false
) {
    /** 0..1 along the episode, for the mini bar's progress line. */
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Holds no playback of its own: [CastSession] does. This only shapes it for the screens and relays their taps. */
class CastRemoteViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = SettingsStore.get(application)
    private val autoplayCancelled = MutableStateFlow(false)

    private data class Session(
        val phase: CastSession.Phase,
        val device: CastDevice?,
        val playback: com.shinibourne.dutchman.data.cast.CastPlaybackState,
        val media: CastSession.Media?
    )

    private data class Flags(val ended: Boolean, val autoplayOn: Boolean, val cancelled: Boolean, val loadingNext: Boolean)

    private val session = combine(
        CastSession.phase, CastSession.device, CastSession.playback, CastSession.media
    ) { phase, device, playback, media -> Session(phase, device, playback, media) }

    private val flags = combine(
        CastSession.ended, settings.autoplayNext, autoplayCancelled, CastSession.loadingNext
    ) { ended, autoplayOn, cancelled, loading -> Flags(ended, autoplayOn, cancelled, loading) }

    val state: StateFlow<CastRemoteState> = combine(session, flags, TorrentEngine.status) { s, f, engine ->
        val playback = s.playback
        val next = s.media?.next
        CastRemoteState(
            casting = s.phase == CastSession.Phase.CASTING,
            connecting = s.phase == CastSession.Phase.STARTING,
            deviceName = s.device?.friendlyName.orEmpty(),
            title = s.media?.title.orEmpty(),
            subtitle = s.media?.subtitle,
            posterUrl = s.media?.posterUrl,
            backdropUrl = s.media?.backdropUrl,
            positionMs = playback.positionMs,
            durationMs = playback.durationMs,
            playing = playback.state == CastTransportState.PLAYING,
            busy = playback.state == CastTransportState.BUFFERING || f.loadingNext,
            volume = playback.volume,
            next = next,
            pill = TransferPills.of(
                state = engine.state,
                backendBuffering = playback.state == CastTransportState.BUFFERING,
                peers = engine.peers,
                downloadBytesPerSec = engine.downloadSpeedBps,
                debridName = engine.debridName
            ),
            countingDown = AutoplayPolicy.shouldCountDown(
                ended = f.ended,
                hasNext = next != null,
                autoplayOn = f.autoplayOn,
                blocked = f.loadingNext,
                cancelled = f.cancelled
            ),
            loadingNext = f.loadingNext
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CastRemoteState())

    /** One-line messages from the session ("Couldn't play the next episode on the TV."). */
    val notices: SharedFlow<String> = CastSession.notices

    init {
        // A new episode (or a restart) arms the countdown again.
        viewModelScope.launch {
            CastSession.ended.collect { ended -> if (!ended) autoplayCancelled.value = false }
        }
    }

    fun playPause() {
        if (state.value.playing) CastSession.pause() else CastSession.play()
    }

    fun skip(deltaMs: Long) = CastSession.skipBy(deltaMs)

    fun rewind() = skip(-CastNotificationActions.SKIP_MS)

    fun forward() = skip(CastNotificationActions.SKIP_MS)

    fun seekTo(positionMs: Long) = CastSession.seekTo(positionMs)

    /** One volume step: [direction] > 0 louder, < 0 quieter. */
    fun volumeStep(direction: Int) = CastSession.adjustVolume(direction)

    fun setVolume(percent: Int) = CastSession.setVolume(percent)

    fun cancelAutoplay() {
        autoplayCancelled.value = true
    }

    fun switchDevice(context: Context, device: CastDevice) = CastSession.switchDevice(context, device)
}
