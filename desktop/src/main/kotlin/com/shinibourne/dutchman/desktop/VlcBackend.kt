package com.shinibourne.dutchman.desktop

import com.shinibourne.dutchman.data.torrent.TorrentEngine
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.data.playback.TrackDefaults
import com.shinibourne.dutchman.ui.player.AspectMode
import com.shinibourne.dutchman.ui.player.BackendKind
import com.shinibourne.dutchman.ui.player.BufferingState
import com.shinibourne.dutchman.ui.player.FailureReason
import com.shinibourne.dutchman.ui.player.PlaybackBackend
import com.shinibourne.dutchman.ui.player.PlaybackFailure
import com.shinibourne.dutchman.ui.player.TrackDefaultsApplier
import com.shinibourne.dutchman.ui.player.TrackInfo
import com.shinibourne.dutchman.ui.player.TrackLabels
import com.shinibourne.dutchman.ui.player.VlcSeekPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Rect
import org.jetbrains.skia.SamplingMode
import uk.co.caprica.vlcj.media.TrackType
import uk.co.caprica.vlcj.player.base.MediaPlayer
import uk.co.caprica.vlcj.player.base.MediaPlayerEventAdapter
import uk.co.caprica.vlcj.player.embedded.EmbeddedMediaPlayer
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormat
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.BufferFormatCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.RenderCallback
import uk.co.caprica.vlcj.player.embedded.videosurface.callback.format.RV32BufferFormat
import java.nio.ByteBuffer
import java.util.Locale

/**
 * VLC on a PC. It draws into pictures that the window shows itself, so our controls can lie on top of the video.
 * The members may be called from anywhere: they only hand the work to [Vlc]'s thread.
 */
internal class VlcBackend(
    trackDefaults: TrackDefaults?,
    /** True while the stream is still fetching the data for a seek. */
    private val isFetching: () -> Boolean,
    volume: Int
) : PlaybackBackend {
    override val kind = BackendKind.VLC
    override val position = MutableStateFlow(0L)
    override val bufferedPosition get() = position
    override val duration = MutableStateFlow(-1L)
    override val isPlaying = MutableStateFlow(false)
    override val bufferingState = MutableStateFlow(BufferingState.IDLE)
    override val audioTracks = MutableStateFlow<List<TrackInfo>>(emptyList())
    override val textTracks = MutableStateFlow<List<TrackInfo>>(emptyList())
    override var onFatalError: (PlaybackFailure) -> Unit = {}
    override var onPreferVlc: () -> Unit = {}

    @Volatile
    private var playWanted = false

    @Volatile
    private var released = false
    override val playRequested: Boolean get() = playWanted && !released
    override val videoRatio: Float?
        get() = shape?.takeIf { it.width > 0 && it.height > 0 }?.let { it.width * it.dots / it.height }

    // From here on: only used on VLC's thread, unless volatile.
    private var player: EmbeddedMediaPlayer? = null
    private var url: String? = null
    private var pendingStartMs = 0L
    private var volume = volume
    private var speed = 1f
    private val defaults = trackDefaults?.let(::TrackDefaultsApplier)
    private var restoreAudio: Int? = null
    private var restoreText: Int? = null
    private var loggedTracks = ""

    @Volatile
    private var bufferPercent = -1f

    @Volatile
    private var seekTargetMs = -1L
    private var seekId = 0

    // The picture.
    private var frame by mutableStateOf<Image?>(null)
    private var shownAspect by mutableStateOf(AspectMode.FIT)

    /** The part of the picture that is video, and how much wider than square its dots are. */
    private var shape by mutableStateOf<VideoShape?>(null)
    private val shown = ArrayDeque<Image>()
    private var pixels = ByteArray(0)

    @Volatile
    private var frames = 0

    override fun prepare(url: String, startPositionMs: Long) = Vlc.run {
        if (released) return@run
        this.url = url
        restoreAudio = null
        restoreText = null
        open(url, startPositionMs.coerceAtLeast(0L))
    }

    private fun open(url: String, startMs: Long) {
        val player = player ?: create().also { player = it }
        seekTargetMs = -1L
        bufferPercent = -1f
        pendingStartMs = startMs
        position.value = startMs
        bufferingState.value = BufferingState.BUFFERING
        val options = listOfNotNull(
            ":network-caching=$CACHING_MS", ":file-caching=$CACHING_MS",
            // Connects again when the connection to our own server drops, after a seek for one.
            ":http-reconnect",
            if (startMs > 0) String.format(Locale.ROOT, ":start-time=%.3f", VlcSeekPolicy.startTimeSeconds(startMs)) else null
        )
        player.controls().stop()
        if (!player.media().prepare(url, *options.toTypedArray())) {
            fail("VLC could not open this")
        } else if (playWanted) {
            player.controls().play()
        }
    }

    private fun create(): EmbeddedMediaPlayer {
        val created = Vlc.factory.mediaPlayers().newEmbeddedMediaPlayer()
        created.videoSurface().set(Vlc.factory.videoSurfaces().newVideoSurface(Format(), Render(), true))
        created.events().addMediaPlayerEventListener(Events())
        return created
    }

    override fun play() {
        playWanted = true
        Vlc.run {
            if (released) return@run
            // VLC does nothing on "play" once it has reached the end.
            if (bufferingState.value == BufferingState.ENDED) url?.let { open(it, 0L) } else player?.controls()?.play()
        }
    }

    override fun pause() {
        playWanted = false
        Vlc.run { player?.controls()?.setPause(true) }
    }

    override fun seekTo(positionMs: Long) {
        // Never to the very end: opened there, VLC shows garbage.
        val last = duration.value.takeIf { it > 0 }?.let { (it - END_MS).coerceAtLeast(0L) } ?: Long.MAX_VALUE
        if (bufferingState.value == BufferingState.ENDED && positionMs >= last) return
        val target = positionMs.coerceIn(0L, last)
        position.value = target
        seekTargetMs = target
        TorrentEngine.jumpedTo(target, duration.value)
        Vlc.run {
            val player = player ?: return@run
            if (released) return@run
            if (bufferingState.value == BufferingState.ENDED || !player.status().isSeekable) {
                reopen(target, "not seekable now")
            } else {
                player.controls().setTime(target)
                val id = ++seekId
                val now = System.nanoTime()
                watchSeek(id, target, startedAt = now, fetchingAt = now)
            }
        }
    }

    /** A seek must bring a time near its target; when it doesn't, the stream is opened again there. */
    private fun watchSeek(id: Int, target: Long, startedAt: Long, fetchingAt: Long) {
        Vlc.later(VlcSeekPolicy.POLL_MS) {
            if (released || id != seekId || seekTargetMs != target) return@later
            val now = System.nanoTime()
            val fetching = if (isFetching()) now else fetchingAt
            val decision = VlcSeekPolicy.evaluate(
                seekable = player?.status()?.isSeekable != false, targetMs = target, lastTimeMs = null,
                elapsedMs = (now - startedAt) / 1_000_000, idleMs = (now - fetching) / 1_000_000
            )
            if (decision == VlcSeekPolicy.Decision.REOPEN) reopen(target, "the seek did not land")
            else watchSeek(id, target, startedAt, fetching)
        }
    }

    private fun reopen(target: Long, why: String) {
        val player = player ?: return
        val url = url ?: return
        AppLog.w(TAG, "Opening again at $target ms: $why")
        restoreAudio = player.audio().track().takeIf { it >= 0 }
        restoreText = player.subpictures().track()
        defaults?.stop()
        open(url, target)
    }

    override fun selectAudioTrack(id: String) = Vlc.run {
        defaults?.stop()
        setAudio(id)
    }

    override fun selectTextTrack(id: String?) = Vlc.run {
        defaults?.stop()
        setText(id)
    }

    private fun setAudio(id: String) {
        id.toIntOrNull()?.let { player?.audio()?.setTrack(it) }
        listTracks()
    }

    private fun setText(id: String?) {
        player?.subpictures()?.setTrack(id?.toIntOrNull() ?: NO_TRACK)
        listTracks()
    }

    override fun setSpeed(speed: Float) = Vlc.run {
        this.speed = speed
        player?.controls()?.setRate(speed)
    }

    /** 0 to 100. */
    fun setVolume(percent: Int) = Vlc.run {
        volume = percent
        player?.audio()?.setVolume(percent)
    }

    override fun setAspect(mode: AspectMode) {
        shownAspect = mode
    }

    override fun release() {
        if (released) return
        released = true
        playWanted = false
        Vlc.run {
            val player = player ?: return@run
            this.player = null
            player.media().info()?.statistics()?.let {
                AppLog.i(TAG, "Closed: ${it.picturesDisplayed()} pictures shown, ${it.picturesLost()} lost")
            }
            player.controls().stop()
            player.release()
            synchronized(shown) {
                frame = null
                shown.clear() // what the window may still be drawing is freed once nothing uses it
            }
        }
    }

    private fun fail(message: String) {
        if (released) return
        isPlaying.value = false
        AppLog.w(TAG, message)
        onFatalError(PlaybackFailure(FailureReason.FORMAT, message))
    }

    /** Also picks the wanted languages, in the first seconds: VLC lists its tracks bit by bit. */
    private fun listTracks() {
        val player = player ?: return
        val info = player.media().info()
        val audio = player.audio().trackDescriptions().filter { it.id() >= 0 }
        val text = player.subpictures().trackDescriptions().filter { it.id() >= 0 }
        val audioNow = player.audio().track()
        val textNow = player.subpictures().track()
        val audioLanguages = info?.audioTracks().orEmpty().map { it.language() }.takeIf { it.size == audio.size }
        val textLanguages = info?.textTracks().orEmpty().map { it.language() }.takeIf { it.size == text.size }
        fun track(id: Int, name: String?, index: Int, languages: List<String?>?, now: Int): TrackInfo {
            val language = TrackLabels.cleanLanguage(languages?.get(index)) ?: TrackLabels.languageFromVlcName(name)
            return TrackInfo(id.toString(), TrackLabels.label(name, language, index), language, id == now)
        }
        audioTracks.value = audio.mapIndexed { i, it -> track(it.id(), it.description(), i, audioLanguages, audioNow) }
        textTracks.value = text.mapIndexed { i, it -> track(it.id(), it.description(), i, textLanguages, textNow) }
        val summary = listOf(audioTracks.value, textTracks.value).joinToString(" | ") { tracks ->
            tracks.joinToString { (if (it.selected) "*" else "") + it.id + ":" + (it.language ?: "?") }
        }
        if (summary != loggedTracks) {
            loggedTracks = summary
            AppLog.i(TAG, "Tracks: $summary")
        }

        restoreAudio?.takeIf { id -> audio.any { it.id() == id } }?.let {
            restoreAudio = null
            player.audio().setTrack(it)
        }
        restoreText?.takeIf { id -> text.any { it.id() == id } || (id == NO_TRACK && text.isNotEmpty()) }?.let {
            restoreText = null
            player.subpictures().setTrack(it)
        }
    }

    private fun applyDefaults() {
        val change = defaults?.next(audioTracks.value, textTracks.value, System.nanoTime() / 1_000_000) ?: return
        AppLog.i(TAG, "Default tracks: audio=${change.audioId ?: "keep"} text=${if (change.changeSubtitle) change.subtitleId ?: "off" else "keep"}")
        change.audioId?.let(::setAudio)
        if (change.changeSubtitle) setText(change.subtitleId)
    }

    private fun readShape() {
        val video = player?.media()?.info()?.videoTracks()?.firstOrNull() ?: return
        val dots = video.sampleAspectRatio().toFloat() / video.sampleAspectRatioBase().coerceAtLeast(1)
        val found = VideoShape(video.width(), video.height(), if (dots > 0f) dots else 1f)
        if (found == shape) return
        shape = found
        AppLog.i(TAG, "Video: ${video.codecName()} ${video.width()}x${video.height()}")
    }

    private inner class Events : MediaPlayerEventAdapter() {
        /** VLC must not be called from its own events. */
        private fun later(work: () -> Unit) = Vlc.run { if (!released) work() }

        override fun opening(mediaPlayer: MediaPlayer) {
            bufferPercent = -1f
            bufferingState.value = BufferingState.BUFFERING
        }

        override fun buffering(mediaPlayer: MediaPlayer, newCache: Float) {
            bufferPercent = newCache
            bufferingState.value = if (newCache >= 100f) BufferingState.READY else BufferingState.BUFFERING
        }

        override fun playing(mediaPlayer: MediaPlayer) {
            isPlaying.value = true
            // Buffering may still be going on; it says so itself when it is done.
            if (bufferPercent < 0f || bufferPercent >= 100f) bufferingState.value = BufferingState.READY
            later {
                player?.status()?.length()?.takeIf { it > 0 }?.let { duration.value = it }
                player?.audio()?.setVolume(volume)
                if (speed != 1f) player?.controls()?.setRate(speed)
                readShape()
                listTracks()
            }
        }

        override fun paused(mediaPlayer: MediaPlayer) {
            isPlaying.value = false
        }

        override fun stopped(mediaPlayer: MediaPlayer) {
            isPlaying.value = false
        }

        override fun finished(mediaPlayer: MediaPlayer) {
            isPlaying.value = false
            bufferingState.value = BufferingState.ENDED
        }

        override fun lengthChanged(mediaPlayer: MediaPlayer, newLength: Long) {
            duration.value = newLength.takeIf { it > 0 } ?: -1L
        }

        override fun timeChanged(mediaPlayer: MediaPlayer, newTime: Long) {
            val target = seekTargetMs
            if (target >= 0) {
                // Until the seek has landed VLC still reports the old place: the seek bar would jump back.
                if (VlcSeekPolicy.evaluate(true, target, newTime, 0L) != VlcSeekPolicy.Decision.CONFIRMED) return
                seekTargetMs = -1L
            }
            position.value = newTime
            later {
                val wanted = pendingStartMs
                pendingStartMs = 0L
                // ":start-time" is only a wish: when the file ignored it, go there now.
                if (wanted > 0 && newTime < wanted - START_TOLERANCE_MS) player?.controls()?.setTime(wanted)
                if (shape == null) readShape()
                applyDefaults()
            }
        }

        override fun elementaryStreamAdded(mediaPlayer: MediaPlayer, type: TrackType, id: Int) = later(::listTracks)

        override fun elementaryStreamDeleted(mediaPlayer: MediaPlayer, type: TrackType, id: Int) = later(::listTracks)

        override fun elementaryStreamSelected(mediaPlayer: MediaPlayer, type: TrackType, id: Int) = later {
            listTracks()
            readShape()
        }

        // VLC gives no reason.
        override fun error(mediaPlayer: MediaPlayer) = fail("VLC could not play this")
    }

    private class Format : BufferFormatCallback {
        override fun getBufferFormat(sourceWidth: Int, sourceHeight: Int): BufferFormat =
            RV32BufferFormat(sourceWidth, sourceHeight)

        override fun newFormatSize(bufferWidth: Int, bufferHeight: Int, displayWidth: Int, displayHeight: Int) = Unit

        override fun allocatedBuffers(buffers: Array<out ByteBuffer>) = Unit
    }

    private inner class Render : RenderCallback {
        override fun lock(mediaPlayer: MediaPlayer) = Unit

        override fun unlock(mediaPlayer: MediaPlayer) = Unit

        override fun display(
            mediaPlayer: MediaPlayer, nativeBuffers: Array<out ByteBuffer>, bufferFormat: BufferFormat,
            displayWidth: Int, displayHeight: Int
        ) {
            if (released) return
            val rowBytes = bufferFormat.width * 4
            val size = rowBytes * bufferFormat.height
            if (pixels.size != size) pixels = ByteArray(size)
            nativeBuffers[0].apply { rewind() }.get(pixels, 0, size)
            val info = ImageInfo(bufferFormat.width, bufferFormat.height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
            val image = Image.makeRaster(info, pixels, rowBytes)
            if (frames++ == 0) AppLog.i(TAG, "First picture, ${bufferFormat.width}x${bufferFormat.height}")
            synchronized(shown) {
                if (released) return
                // The last few stay open: the window may still be drawing one.
                shown.addLast(image)
                frame = image
                while (shown.size > KEPT_PICTURES) shown.removeFirst().close()
            }
        }
    }

    @Composable
    override fun Surface(modifier: Modifier) {
        Canvas(modifier.clipToBounds()) {
            val image = frame?.takeIf { !it.isClosed } ?: return@Canvas
            // VLC rounds the picture up to blocks of 16; the rest is not part of the video.
            val video = shape
            val width = image.width.toFloat().let { w -> video?.width?.takeIf { it > 0 && it < w && w - it <= 64 }?.toFloat() ?: w }
            val height = image.height.toFloat().let { h -> video?.height?.takeIf { it > 0 && it < h && h - it <= 64 }?.toFloat() ?: h }
            val place = Placement.of(size.width, size.height, width * (video?.dots ?: 1f), height, shownAspect)
            drawIntoCanvas {
                it.nativeCanvas.drawImageRect(
                    image, Rect.makeWH(width, height), Rect.makeXYWH(place.left, place.top, place.width, place.height),
                    SamplingMode.LINEAR, null, true
                )
            }
        }
    }

    private companion object {
        const val TAG = "VlcBackend"
        const val CACHING_MS = 5_000
        const val NO_TRACK = -1
        const val START_TOLERANCE_MS = 5_000L
        const val END_MS = 1_000L
        const val KEPT_PICTURES = 4
    }
}

internal data class VideoShape(val width: Int, val height: Int, val dots: Float)

/** Where the picture goes in the window. */
internal data class Placement(val left: Float, val top: Float, val width: Float, val height: Float) {
    companion object {
        fun of(windowWidth: Float, windowHeight: Float, videoWidth: Float, videoHeight: Float, mode: AspectMode): Placement {
            if (videoWidth <= 0f || videoHeight <= 0f || mode == AspectMode.FILL) return Placement(0f, 0f, windowWidth, windowHeight)
            val across = windowWidth / videoWidth
            val down = windowHeight / videoHeight
            val scale = if (mode == AspectMode.ZOOM) maxOf(across, down) else minOf(across, down)
            val width = videoWidth * scale
            val height = videoHeight * scale
            return Placement((windowWidth - width) / 2, (windowHeight - height) / 2, width, height)
        }
    }
}
