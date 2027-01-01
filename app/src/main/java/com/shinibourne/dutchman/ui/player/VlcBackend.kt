package com.shinibourne.dutchman.ui.player

import com.shinibourne.dutchman.data.torrent.TorrentEngine
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.shinibourne.dutchman.data.playback.TrackDefaults
import com.shinibourne.dutchman.ui.screens.PlayerPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout

/**
 * LibVLC fallback for media the device's MediaCodec decoders can't handle. Reads the same local HTTP URL as
 * ExoPlayer; seeking works through Range requests served by the torrent HTTP server.
 *
 * Calls use explicit getX()/setX() methods on purpose: several LibVLC setters return a value (Boolean/Long), so
 * Kotlin synthetic property access doesn't apply to them.
 */
class VlcBackend(
    context: Context,
    /** True while the stream is still downloading what a seek needs; the seek fallback waits meanwhile. */
    private val isFetching: () -> Boolean = { false },
    /** The audio and subtitle tracks to select when the video opens (see [TrackDefaults]). */
    private val trackDefaults: TrackDefaults? = null,
    /** True for anime, whose subtitles are known to be ASS. */
    rendersAss: Boolean = false
) : PlaybackBackend {
    override val kind = BackendKind.VLC

    private val _position = MutableStateFlow(0L)
    private val _duration = MutableStateFlow(-1L)
    private val _isPlaying = MutableStateFlow(false)
    private val _bufferingState = MutableStateFlow(BufferingState.IDLE)
    private val _audioTracks = MutableStateFlow<List<TrackInfo>>(emptyList())
    private val _textTracks = MutableStateFlow<List<TrackInfo>>(emptyList())
    private val _aspect = MutableStateFlow(AspectMode.FIT)

    override val position: StateFlow<Long> = _position

    // LibVLC doesn't expose how far the input cache reaches, so the seek bar shows no buffered segment.
    override val bufferedPosition: StateFlow<Long> = _position
    override val duration: StateFlow<Long> = _duration
    override val isPlaying: StateFlow<Boolean> = _isPlaying
    override val bufferingState: StateFlow<BufferingState> = _bufferingState
    override val audioTracks: StateFlow<List<TrackInfo>> = _audioTracks
    override val textTracks: StateFlow<List<TrackInfo>> = _textTracks

    override var onFatalError: (PlaybackFailure) -> Unit = {}
    override var onPreferVlc: () -> Unit = {}

    private var released = false
    private var failureReported = false
    private var playWanted = false
    private var lastBufferPercent = -1f
    private var pendingStartMs = 0L
    private var subtitleDefaultApplied = false
    private val defaultsApplier = trackDefaults?.let(::TrackDefaultsApplier)
    private var currentMedia: Media? = null
    private var currentUrl: String? = null
    private var videoLayout: VLCVideoLayout? = null
    private var viewsAttached = false

    /** The surface the open input drew on is gone; [play] opens the stream again on the new one. */
    private var surfaceLost = false
    private var layoutListener: View.OnLayoutChangeListener? = null

    // Seek watchdog: a seek must produce a TimeChanged near its target, see VlcSeekPolicy.
    private val mainHandler = Handler(Looper.getMainLooper())
    private var seekTargetMs = -1L
    private var seekStartedAtMs = 0L
    private var seekFetchingAtMs = 0L
    private var seekCheck: Runnable? = null

    // Track choices carried over a re-open; applied once the new input lists its tracks.
    private var restoreAudioId: Int? = null
    private var restoreSpuId: Int? = null

    // App-wide instance: never released here, so its font state survives between plays.
    private val libVlc: LibVLC? = VlcRuntime.get(context)

    private val mediaPlayer: MediaPlayer? = libVlc?.let { vlc ->
        try {
            MediaPlayer(vlc)
        } catch (t: Throwable) {
            null
        }
    }

    override val playRequested: Boolean get() = !released && playWanted
    override val videoRatio: Float?
        get() = if (released) null else mediaPlayer?.currentVideoTrack?.let {
            val dots = if (it.sarNum > 0 && it.sarDen > 0) it.sarNum.toFloat() / it.sarDen else 1f
            if (it.width > 0 && it.height > 0) it.width * dots / it.height else null
        }

    init {
        VlcWarmUp.onPlayerStarting(rendersAss)
        mediaPlayer?.setEventListener(MediaPlayer.EventListener { event -> onEvent(event) })
    }

    override fun prepare(url: String, startPositionMs: Long) {
        if (released) return
        val vlc = libVlc
        val player = mediaPlayer
        if (vlc == null || player == null) {
            fail("LibVLC failed to initialise")
            return
        }
        failureReported = false
        currentUrl = url
        cancelSeekWatch()
        restoreAudioId = null
        restoreSpuId = null
        surfaceLost = false
        openMedia(vlc, player, url, startPositionMs.coerceAtLeast(0L))
    }

    /** Loads [url] into [player], starting at [startMs] via `:start-time`. Shared by [prepare] and the seek fallback. */
    private fun openMedia(vlc: LibVLC, player: MediaPlayer, url: String, startMs: Long) {
        lastBufferPercent = -1f
        pendingStartMs = startMs
        try {
            player.stop()
            val media = Media(vlc, Uri.parse(url))
            // Hardware decoding on; the second argument (force) stays false so LibVLC falls back to software.
            media.setHWDecoderEnabled(true, false)
            media.addOption(":network-caching=$CACHING_MS")
            media.addOption(":file-caching=$CACHING_MS")
            // Re-connect (with a Range request) when the local HTTP connection drops, e.g. after a seek.
            media.addOption(":http-reconnect")
            if (startMs > 0) media.addOption(":start-time=${VlcSeekPolicy.startTimeSeconds(startMs)}")
            player.setMedia(media)
            currentMedia?.release()
            currentMedia = media
            _bufferingState.value = BufferingState.BUFFERING
            _position.value = startMs
        } catch (t: Throwable) {
            fail(t.message ?: "LibVLC failed to open the media")
        }
    }

    override fun play() {
        if (released) return
        playWanted = true
        if (surfaceLost) {
            surfaceLost = false
            reopenAt(_position.value, "back from the background") // plays: playWanted is set
            return
        }
        mediaPlayer?.play()
    }

    override fun pause() {
        if (released) return
        playWanted = false
        mediaPlayer?.pause()
    }

    override fun seekTo(positionMs: Long) {
        if (released) return
        val player = mediaPlayer ?: return
        val target = positionMs.coerceAtLeast(0L)
        _position.value = target
        TorrentEngine.jumpedTo(target, _duration.value)
        if (surfaceLost) return // play() opens the stream there
        val seekable = isSeekableNow(player)
        when (VlcSeekPolicy.evaluate(seekable, target, lastTimeMs = null, elapsedMs = 0L)) {
            VlcSeekPolicy.Decision.REOPEN -> reopenAt(target, "not seekable")
            else -> {
                player.setTime(target)
                armSeekWatch(target)
            }
        }
    }

    private fun isSeekableNow(player: MediaPlayer): Boolean = try {
        player.isSeekable()
    } catch (_: Throwable) {
        true // unknown: try the native seek, the watchdog catches it if it doesn't work
    }

    private fun armSeekWatch(targetMs: Long) {
        cancelSeekWatch()
        seekTargetMs = targetMs
        seekStartedAtMs = SystemClock.elapsedRealtime()
        seekFetchingAtMs = seekStartedAtMs
        scheduleSeekCheck()
    }

    private fun scheduleSeekCheck() {
        val check = Runnable { checkSeek() }
        seekCheck = check
        mainHandler.postDelayed(check, VlcSeekPolicy.POLL_MS)
    }

    private fun cancelSeekWatch() {
        seekCheck?.let { mainHandler.removeCallbacks(it) }
        seekCheck = null
        seekTargetMs = -1L
    }

    private fun checkSeek() {
        seekCheck = null
        val target = seekTargetMs
        if (released || target < 0) return
        val player = mediaPlayer ?: return
        val now = SystemClock.elapsedRealtime()
        if (isFetching()) seekFetchingAtMs = now
        val elapsed = now - seekStartedAtMs
        val idle = now - seekFetchingAtMs
        // A near TimeChanged would have cleared the watch in onEvent, so none arrived.
        when (VlcSeekPolicy.evaluate(isSeekableNow(player), target, lastTimeMs = null, elapsedMs = elapsed, idleMs = idle)) {
            VlcSeekPolicy.Decision.REOPEN ->
                reopenAt(target, "no TimeChanged near target after $elapsed ms ($idle ms since last fetch)")
            else -> scheduleSeekCheck()
        }
    }

    /**
     * Opens the same URL again with `:start-time` at [targetMs]: the fallback when LibVLC can't seek the input, and the
     * way to get the picture back after the surface was lost.
     * Keeps the play/pause state, the selected audio track and the subtitle choice.
     */
    private fun reopenAt(targetMs: Long, reason: String) {
        val vlc = libVlc ?: return
        val player = mediaPlayer ?: return
        val url = currentUrl ?: return
        Log.w(TAG, "Re-opening at ${targetMs} ms ($reason)")
        cancelSeekWatch()
        try {
            restoreAudioId = player.getAudioTrack().takeIf { it >= 0 }
            restoreSpuId = player.getSpuTrack()
        } catch (_: Throwable) {
            restoreAudioId = null
            restoreSpuId = null
        }
        // The default-subtitle heuristic must not override the choice carried over.
        subtitleDefaultApplied = true
        defaultsApplier?.stop()
        val wasWanted = playWanted
        openMedia(vlc, player, url, targetMs)
        if (wasWanted && !released) player.play()
    }

    override fun selectAudioTrack(id: String) {
        defaultsApplier?.stop() // the viewer's pick
        setAudio(id)
    }

    private fun setAudio(id: String) {
        val trackId = id.toIntOrNull() ?: return
        mediaPlayer?.setAudioTrack(trackId)
        refreshTracks()
    }

    override fun selectTextTrack(id: String?) {
        defaultsApplier?.stop() // the viewer's pick
        setText(id)
    }

    private fun setText(id: String?) {
        mediaPlayer?.setSpuTrack(id?.toIntOrNull() ?: NO_TRACK)
        refreshTracks()
    }

    override fun setSpeed(speed: Float) {
        mediaPlayer?.setRate(speed)
    }

    override fun setAspect(mode: AspectMode) {
        _aspect.value = mode
        applyAspect()
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        // Android destroys the surface when the app goes to the background. An open input never draws on a new one,
        // even with the views attached again: only its sound comes back. So the next play() opens the stream again.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> videoLayout?.let(::attachWhenSized)
                    Lifecycle.Event.ON_STOP -> onBackground()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        AndroidView(
            factory = { ctx ->
                VLCVideoLayout(ctx).also { layout ->
                    videoLayout = layout
                    attachWhenSized(layout)
                }
            },
            onRelease = { detachViews() },
            modifier = modifier
        )
    }

    /**
     * Attaches the video views only once [layout] has a non-zero size; attaching earlier makes LibVLC log
     * "Invalid surface size" and create a 0x0 surface.
     */
    private fun attachWhenSized(layout: VLCVideoLayout) {
        if (released || viewsAttached || layoutListener != null) return
        if (layout.width > 0 && layout.height > 0) {
            attachNow(layout)
            return
        }
        val listener = object : View.OnLayoutChangeListener {
            override fun onLayoutChange(
                v: View, left: Int, top: Int, right: Int, bottom: Int,
                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int
            ) {
                if (v.width <= 0 || v.height <= 0) return
                v.removeOnLayoutChangeListener(this)
                layoutListener = null
                if (!released && videoLayout === v) attachNow(layout)
            }
        }
        layoutListener = listener
        layout.addOnLayoutChangeListener(listener)
    }

    private fun attachNow(layout: VLCVideoLayout) {
        if (released || viewsAttached) return
        // Second argument: no DisplayManager. Third: render subtitles. Fourth: SurfaceView.
        mediaPlayer?.attachViews(layout, null, true, false)
        viewsAttached = true
        applyAspect()
    }

    override fun release() {
        if (released) return
        released = true
        playWanted = false
        cancelSeekWatch()
        val player = mediaPlayer
        player?.setEventListener(null)
        detachViews()
        val media = currentMedia
        currentMedia = null
        // stop() and release() can block while the network input shuts down; keep that off the main thread.
        Thread {
            try {
                player?.stop()
                media?.release()
                player?.release()
            } catch (_: Throwable) {
            }
        }.start()
    }

    private fun detachViews() {
        detachFromPlayer()
        videoLayout = null
    }

    private fun onBackground() {
        // Nothing to bring back before the stream was opened or after it ended.
        if (viewsAttached && currentMedia != null && _bufferingState.value != BufferingState.ENDED) {
            surfaceLost = true
            cancelSeekWatch() // a seek still under way: [position] already holds its target
        }
        detachFromPlayer()
    }

    /** Lets go of the views but keeps the layout, so [attachWhenSized] can attach it again. */
    private fun detachFromPlayer() {
        layoutListener?.let { videoLayout?.removeOnLayoutChangeListener(it) }
        layoutListener = null
        if (viewsAttached) {
            try {
                mediaPlayer?.detachViews()
            } catch (_: Throwable) {
            }
            viewsAttached = false
        }
    }

    private fun onEvent(event: MediaPlayer.Event) {
        if (released) return
        when (event.type) {
            MediaPlayer.Event.Opening -> {
                lastBufferPercent = -1f
                _bufferingState.value = BufferingState.BUFFERING
            }
            MediaPlayer.Event.Buffering -> {
                lastBufferPercent = event.buffering
                _bufferingState.value =
                    if (event.buffering >= 100f) BufferingState.READY else BufferingState.BUFFERING
            }
            MediaPlayer.Event.Playing -> {
                _isPlaying.value = true
                Log.d(TAG, "Playing: isSeekable=${mediaPlayer?.let { isSeekableNow(it) }} ${com.shinibourne.dutchman.data.sys.FdStats.summary()}")
                // Buffering events may still be running; they flip the state to READY at 100%.
                if (lastBufferPercent < 0f || lastBufferPercent >= 100f) _bufferingState.value = BufferingState.READY
                updateDuration()
                refreshTracks()
            }
            MediaPlayer.Event.Paused -> _isPlaying.value = false
            MediaPlayer.Event.Stopped -> {
                _isPlaying.value = false
                // LibVLC sends a stop right after the end; keep ENDED so autoplay sees it.
                if (_bufferingState.value != BufferingState.ENDED) _bufferingState.value = BufferingState.IDLE
            }
            MediaPlayer.Event.EndReached -> {
                _isPlaying.value = false
                _bufferingState.value = BufferingState.ENDED
            }
            MediaPlayer.Event.LengthChanged -> _duration.value = event.lengthChanged.takeIf { it > 0 } ?: -1L
            MediaPlayer.Event.TimeChanged -> {
                val time = event.timeChanged
                if (surfaceLost) return
                _position.value = time
                if (seekTargetMs >= 0 &&
                    VlcSeekPolicy.evaluate(true, seekTargetMs, time, 0L) == VlcSeekPolicy.Decision.CONFIRMED
                ) {
                    cancelSeekWatch()
                }
                if (pendingStartMs > 0) {
                    // ":start-time" is best effort; if the input ignored it, seek explicitly once.
                    val wanted = pendingStartMs
                    pendingStartMs = 0L
                    if (time < wanted - START_TOLERANCE_MS) mediaPlayer?.setTime(wanted)
                }
                maybeApplyDefaultSubtitles(time)
            }
            MediaPlayer.Event.ESAdded, MediaPlayer.Event.ESDeleted, MediaPlayer.Event.ESSelected -> refreshTracks()
            MediaPlayer.Event.Vout -> {
                Log.i(TAG, "Video outputs: ${event.voutCount}")
                applyAspect()
            }
            // LibVLC gives no error detail, so a failure is treated as "can't play this format".
            MediaPlayer.Event.EncounteredError -> fail("LibVLC could not play this media", FailureReason.FORMAT)
        }
    }

    private fun updateDuration() {
        val length = mediaPlayer?.getLength() ?: return
        if (length > 0) _duration.value = length
    }

    private fun fail(message: String, reason: FailureReason = FailureReason.FORMAT) {
        if (released || failureReported) return
        failureReported = true
        _isPlaying.value = false
        onFatalError(PlaybackFailure(reason, message))
    }

    private fun applyAspect() {
        val player = mediaPlayer ?: return
        if (released || !viewsAttached) return
        try {
            player.setVideoScale(
                when (_aspect.value) {
                    AspectMode.FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
                    AspectMode.FILL -> MediaPlayer.ScaleType.SURFACE_FILL
                    AspectMode.ZOOM -> MediaPlayer.ScaleType.SURFACE_FIT_SCREEN
                }
            )
        } catch (_: Throwable) {
            // The video output may not exist yet; the Vout event applies it again.
        }
    }

    /** Maps VLC track descriptions to [TrackInfo]. The "Disable" entry (id -1) is dropped. */
    private fun refreshTracks() {
        val player = mediaPlayer ?: return
        if (released) return
        try {
            val audioDescriptions = player.getAudioTracks()?.toList().orEmpty().filter { it.id >= 0 }
            val textDescriptions = player.getSpuTracks()?.toList().orEmpty().filter { it.id >= 0 }
            val selectedAudio = player.getAudioTrack()
            val selectedText = player.getSpuTrack()
            val audioLanguages = languagesFor(IMedia.Track.Type.Audio, audioDescriptions.size)
            val textLanguages = languagesFor(IMedia.Track.Type.Text, textDescriptions.size)

            _audioTracks.value = audioDescriptions.mapIndexed { index, d ->
                val language = audioLanguages.getOrNull(index) ?: TrackLabels.languageFromVlcName(d.name)
                TrackInfo(d.id.toString(), TrackLabels.label(d.name, language, index), language, d.id == selectedAudio)
            }
            _textTracks.value = textDescriptions.mapIndexed { index, d ->
                val language = textLanguages.getOrNull(index) ?: TrackLabels.languageFromVlcName(d.name)
                TrackInfo(d.id.toString(), TrackLabels.label(d.name, language, index), language, d.id == selectedText)
            }
            applyRestoredTracks(player, audioDescriptions.map { it.id }, textDescriptions.map { it.id })
        } catch (_: Throwable) {
            // Track lists are only available once the input is open; the next ES event retries.
        }
    }

    /** After a re-open: re-select the audio/subtitle track that was active before, once the new input lists it. */
    private fun applyRestoredTracks(player: MediaPlayer, audioIds: List<Int>, textIds: List<Int>) {
        restoreAudioId?.let { id ->
            if (id in audioIds) {
                restoreAudioId = null
                player.setAudioTrack(id)
            }
        }
        restoreSpuId?.let { id ->
            // -1 = subtitles were off; only applicable once the text tracks exist at all.
            if (id in textIds || (id == NO_TRACK && textIds.isNotEmpty())) {
                restoreSpuId = null
                player.setSpuTrack(id)
            }
        }
    }

    /**
     * Language codes from the parsed media, matched to the track descriptions by order. Only used when the counts
     * agree, since description ids and media track ids are not guaranteed to line up.
     */
    private fun languagesFor(type: Int, expectedCount: Int): List<String?> {
        val media = currentMedia ?: return emptyList()
        val languages = (0 until media.getTrackCount())
            .mapNotNull { media.getTrack(it) }
            .filter { it.type == type }
            .map { TrackLabels.cleanLanguage(it.language) }
        return if (languages.size == expectedCount) languages else emptyList()
    }

    /** Prefer English subtitles when the audio isn't English, like [ExoBackend]. Tried until the first seconds pass. */
    private fun maybeApplyDefaultSubtitles(positionMs: Long) {
        if (subtitleDefaultApplied) return
        val audio = _audioTracks.value
        val text = _textTracks.value
        val applier = defaultsApplier
        if (applier != null) {
            val change = applier.next(audio, text, SystemClock.elapsedRealtime()) ?: return
            Log.i(
                TAG,
                "Default tracks: audio=${change.audioId ?: "keep"} " +
                    "text=${if (change.changeSubtitle) change.subtitleId ?: "off" else "keep"} " +
                    "(${audio.size} audio, ${text.size} text listed)"
            )
            change.audioId?.let(::setAudio)
            if (change.changeSubtitle) setText(change.subtitleId)
            return
        }
        val audioLanguage = audio.firstOrNull { it.selected }?.language
        if (audio.isNotEmpty() && audioLanguage != null) {
            if (!PlayerPolicy.shouldDefaultToEnglishSubs(audioLanguage)) {
                subtitleDefaultApplied = true
                return
            }
            val english = text.firstOrNull { PlayerPolicy.isEnglish(it.language) }
            if (english != null) {
                subtitleDefaultApplied = true
                if (!english.selected) setText(english.id)
                return
            }
        }
        if (positionMs > DEFAULT_SUBTITLE_WINDOW_MS) subtitleDefaultApplied = true
    }

    private companion object {
        const val TAG = "VlcBackend"
        const val CACHING_MS = 10_000
        const val NO_TRACK = -1
        const val START_TOLERANCE_MS = 5_000L
        const val DEFAULT_SUBTITLE_WINDOW_MS = 8_000L
    }
}
