package com.shinibourne.dutchman.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow

/** A player engine behind the shared Compose controls. All members are called on the main thread. */
interface PlaybackBackend {
    val kind: BackendKind

    /** Playback position in ms. */
    val position: StateFlow<Long>

    /** Buffered position in ms; equals [position] when the engine can't report it. */
    val bufferedPosition: StateFlow<Long>

    /** Duration in ms, or -1 while unknown. */
    val duration: StateFlow<Long>
    val isPlaying: StateFlow<Boolean>
    val bufferingState: StateFlow<BufferingState>
    val audioTracks: StateFlow<List<TrackInfo>>
    val textTracks: StateFlow<List<TrackInfo>>

    /** True once [play] was requested and [pause] has not been called since. */
    val playRequested: Boolean

    /** Width of the picture for a height of 1, or null while unknown. */
    val videoRatio: Float?

    /** Called at most once per [prepare]. Never called after [release]. */
    var onFatalError: (PlaybackFailure) -> Unit

    /** Loads [url] without starting playback. Call [play] to start. */
    fun prepare(url: String, startPositionMs: Long)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun selectAudioTrack(id: String)

    /** Anime and Asian titles: asks for the VLC backend, which renders styled ASS subtitles. */
    var onPreferVlc: () -> Unit

    /** `null` turns subtitles off. */
    fun selectTextTrack(id: String?)
    fun setSpeed(speed: Float)
    fun setAspect(mode: AspectMode)

    /** The video surface; wrap in `key(backend)` so a backend swap recreates the view. */
    @Composable
    fun Surface(modifier: Modifier)

    fun release()
}
