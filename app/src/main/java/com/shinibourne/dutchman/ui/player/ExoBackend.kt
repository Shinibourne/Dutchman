@file:OptIn(UnstableApi::class)

package com.shinibourne.dutchman.ui.player

import com.shinibourne.dutchman.data.torrent.TorrentEngine
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.shinibourne.dutchman.data.anime.AnimeTrackPolicy
import com.shinibourne.dutchman.data.playback.TrackDefaults
import com.shinibourne.dutchman.ui.screens.PlaybackErrors
import com.shinibourne.dutchman.ui.screens.PlayerPolicy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** ExoPlayer with the app's torrent-friendly buffering and data source settings. */
class ExoBackend(
    context: Context,
    /** The audio and subtitle tracks to select when the video opens (see [TrackDefaults]). */
    private val trackDefaults: TrackDefaults? = null
) : PlaybackBackend {
    override val kind = BackendKind.EXO

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _position = MutableStateFlow(0L)
    private val _bufferedPosition = MutableStateFlow(0L)
    private val _duration = MutableStateFlow(-1L)
    private val _isPlaying = MutableStateFlow(false)
    private val _bufferingState = MutableStateFlow(BufferingState.IDLE)
    private val _audioTracks = MutableStateFlow<List<TrackInfo>>(emptyList())
    private val _textTracks = MutableStateFlow<List<TrackInfo>>(emptyList())
    private val _aspect = MutableStateFlow(AspectMode.FIT)

    override val position: StateFlow<Long> = _position
    override val bufferedPosition: StateFlow<Long> = _bufferedPosition
    override val duration: StateFlow<Long> = _duration
    override val isPlaying: StateFlow<Boolean> = _isPlaying
    override val bufferingState: StateFlow<BufferingState> = _bufferingState
    override val audioTracks: StateFlow<List<TrackInfo>> = _audioTracks
    override val textTracks: StateFlow<List<TrackInfo>> = _textTracks

    override var onFatalError: (PlaybackFailure) -> Unit = {}
    override var onPreferVlc: () -> Unit = {}

    private var released = false
    private var failureReported = false

    // The default subtitle choice is made once per backend, so later manual choices stick.
    private var subtitleDefaultApplied = false

    private val exo: ExoPlayer = buildPlayer(context)

    override val playRequested: Boolean get() = !released && exo.playWhenReady
    override val videoRatio: Float?
        get() = if (released) null else exo.videoSize.let {
            if (it.width > 0 && it.height > 0) it.width * it.pixelWidthHeightRatio / it.height else null
        }

    init {
        exo.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (released || failureReported) return
                failureReported = true
                onFatalError(
                    PlaybackFailure(
                        PlaybackErrors.classify(error.errorCode, error.cause),
                        error.localizedMessage ?: "Playback error occurred"
                    )
                )
            }

            override fun onPlaybackStateChanged(state: Int) {
                _bufferingState.value = when (state) {
                    Player.STATE_BUFFERING -> BufferingState.BUFFERING
                    Player.STATE_READY -> BufferingState.READY
                    Player.STATE_ENDED -> BufferingState.ENDED
                    else -> BufferingState.IDLE
                }
                publishProgress()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _isPlaying.value = isPlaying
            }

            override fun onTracksChanged(tracks: Tracks) {
                publishTracks(tracks)
                val defaults = trackDefaults
                if (defaults != null) applyPreferredTracks(tracks, defaults) else applyDefaultSubtitles(tracks)
            }
        })
        scope.launch {
            while (isActive) {
                publishProgress()
                delay(PROGRESS_INTERVAL_MS)
            }
        }
    }

    override fun prepare(url: String, startPositionMs: Long) {
        if (released) return
        failureReported = false
        exo.setMediaItem(MediaItem.fromUri(url), startPositionMs.coerceAtLeast(0L))
        exo.prepare()
        _bufferingState.value = when (exo.playbackState) {
            Player.STATE_BUFFERING -> BufferingState.BUFFERING
            Player.STATE_READY -> BufferingState.READY
            else -> BufferingState.IDLE
        }
        publishProgress()
    }

    override fun play() {
        if (!released) exo.playWhenReady = true
    }

    override fun pause() {
        if (!released) exo.playWhenReady = false
    }

    override fun seekTo(positionMs: Long) {
        if (released) return
        TorrentEngine.jumpedTo(positionMs, _duration.value)
        exo.seekTo(positionMs.coerceAtLeast(0L))
        publishProgress()
    }

    override fun selectAudioTrack(id: String) {
        if (released) return
        val (groupIndex, trackIndex) = parseId(id) ?: return
        val group = exo.currentTracks.groups.getOrNull(groupIndex) ?: return
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
            .build()
    }

    override fun selectTextTrack(id: String?) {
        if (released) return
        val builder = exo.trackSelectionParameters.buildUpon()
        if (id == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        } else {
            val (groupIndex, trackIndex) = parseId(id) ?: return
            val group = exo.currentTracks.groups.getOrNull(groupIndex) ?: return
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, trackIndex))
        }
        exo.trackSelectionParameters = builder.build()
    }

    override fun setSpeed(speed: Float) {
        if (!released) exo.setPlaybackSpeed(speed)
    }

    override fun setAspect(mode: AspectMode) {
        _aspect.value = mode
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        val aspect by _aspect.collectAsState()
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exo
                    useController = false
                    setBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            update = { view -> view.resizeMode = resizeModeFor(aspect) },
            onRelease = { view -> view.player = null },
            modifier = modifier
        )
    }

    override fun release() {
        if (released) return
        released = true
        scope.cancel()
        exo.release()
    }

    private fun publishProgress() {
        if (released) return
        _position.value = exo.currentPosition.coerceAtLeast(0L)
        _bufferedPosition.value = exo.bufferedPosition.coerceAtLeast(0L)
        _duration.value = exo.duration.takeIf { it != C.TIME_UNSET } ?: -1L
    }

    private fun publishTracks(tracks: Tracks) {
        val audio = mutableListOf<TrackInfo>()
        val text = mutableListOf<TrackInfo>()
        tracks.groups.forEachIndexed { groupIndex, group ->
            val target = when (group.type) {
                C.TRACK_TYPE_AUDIO -> audio
                C.TRACK_TYPE_TEXT -> text
                else -> return@forEachIndexed
            }
            for (trackIndex in 0 until group.length) {
                if (!group.isTrackSupported(trackIndex)) continue
                val format = group.getTrackFormat(trackIndex)
                target += TrackInfo(
                    id = "$groupIndex:$trackIndex",
                    label = TrackLabels.label(format.label, format.language, target.size),
                    language = format.language,
                    selected = group.isTrackSelected(trackIndex),
                    forced = format.selectionFlags and C.SELECTION_FLAG_FORCED != 0
                )
            }
        }
        _audioTracks.value = audio
        _textTracks.value = text
    }

    private fun applyDefaultSubtitles(tracks: Tracks) {
        if (subtitleDefaultApplied) return
        val audio = tracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO && it.isSelected } ?: return
        subtitleDefaultApplied = true
        val audioIndex = (0 until audio.length).firstOrNull { audio.isTrackSelected(it) }
        val audioLanguage = audioIndex?.let { audio.getTrackFormat(it).language }
        if (!PlayerPolicy.shouldDefaultToEnglishSubs(audioLanguage)) return
        val hasEnglishText = tracks.groups.any { group ->
            group.type == C.TRACK_TYPE_TEXT &&
                (0 until group.length).any { PlayerPolicy.isEnglish(group.getTrackFormat(it).language) }
        }
        if (hasEnglishText) {
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setPreferredTextLanguage("en")
                .build()
        }
    }

    private fun applyPreferredTracks(tracks: Tracks, defaults: TrackDefaults) {
        if (subtitleDefaultApplied || tracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }) return
        subtitleDefaultApplied = true
        val picked = defaults.audio(_audioTracks.value)
        picked?.let { selectAudioTrack(it.id) }
        val subtitle = defaults.subtitle(_textTracks.value, picked ?: _audioTracks.value.firstOrNull { it.selected })
        if (subtitle == null) {
            if (defaults.subtitlesOffOtherwise) selectTextTrack(null)
            return
        }
        selectTextTrack(subtitle.id)
        val (groupIndex, trackIndex) = parseId(subtitle.id) ?: return
        val format = tracks.groups[groupIndex].getTrackFormat(trackIndex)
        if (AnimeTrackPolicy.isAss(format.sampleMimeType, format.codecs)) onPreferVlc()
    }

    private fun parseId(id: String): Pair<Int, Int>? {
        val parts = id.split(':')
        if (parts.size != 2) return null
        val group = parts[0].toIntOrNull() ?: return null
        val track = parts[1].toIntOrNull() ?: return null
        return group to track
    }

    private fun resizeModeFor(mode: AspectMode): Int = when (mode) {
        AspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        AspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        AspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    }

    private companion object {
        fun buildPlayer(context: Context): ExoPlayer {
            // A read can block for a long time while pieces download; don't let the player time out first.
            val dataSourceFactory = DefaultHttpDataSource.Factory()
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(STALL_READ_TIMEOUT_MS)
            val loadControl = DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    MIN_BUFFER_MS,
                    MAX_BUFFER_MS,
                    BUFFER_FOR_PLAYBACK_MS,
                    BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS
                )
                .setTargetBufferBytes(ExoBuffer.bytes(Runtime.getRuntime().maxMemory()))
                .build()
            return ExoPlayer.Builder(context, DefaultMediaSourceFactory(dataSourceFactory))
                .setLoadControl(loadControl)
                .build()
        }

        const val PROGRESS_INTERVAL_MS = 250L
        const val STALL_READ_TIMEOUT_MS = 150_000

        // Torrent streams fill in bursts, so keep a deep buffer and wait longer before restarting after a rebuffer.
        // ExoBuffer caps it: what is further ahead waits on disk, not in memory.
        const val MIN_BUFFER_MS = 30_000
        const val MAX_BUFFER_MS = 120_000
        const val BUFFER_FOR_PLAYBACK_MS = 2_500
        const val BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS = 5_000
    }
}
