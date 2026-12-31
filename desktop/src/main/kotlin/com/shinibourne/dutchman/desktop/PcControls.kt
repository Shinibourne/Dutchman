package com.shinibourne.dutchman.desktop

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.playback.NextButtonPolicy
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.ui.BackHandler
import com.shinibourne.dutchman.ui.player.AspectMode
import com.shinibourne.dutchman.ui.player.BackGlyph
import com.shinibourne.dutchman.ui.player.BufferingState
import com.shinibourne.dutchman.ui.player.PipGlyph
import com.shinibourne.dutchman.ui.player.Glyph
import com.shinibourne.dutchman.ui.player.PlayPauseGlyph
import com.shinibourne.dutchman.ui.player.PlayerButton
import com.shinibourne.dutchman.ui.player.SeekBar
import com.shinibourne.dutchman.ui.player.SettingsContent
import com.shinibourne.dutchman.ui.player.SidePanel
import com.shinibourne.dutchman.ui.player.SkipGlyph
import com.shinibourne.dutchman.ui.player.SlidersGlyph
import com.shinibourne.dutchman.ui.player.SubtitlesGlyph
import com.shinibourne.dutchman.ui.player.TapZones
import com.shinibourne.dutchman.ui.player.TrackInfo
import com.shinibourne.dutchman.ui.player.TracksContent
import com.shinibourne.dutchman.ui.player.TransferPill
import com.shinibourne.dutchman.ui.player.TransferPillView
import com.shinibourne.dutchman.ui.player.formatTime
import com.shinibourne.dutchman.ui.player.skipNextShape
import com.shinibourne.dutchman.ui.player.strokeStyle
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Parchment
import kotlinx.coroutines.delay
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage

private const val HIDE_AFTER_MS = 3_000L
private const val NOTE_MS = 900L
private const val VOLUME_STEP = 5
private val Soft = Color(0xFFC9C1B0)

/** A click that just misses a button must not pause the video. */
private val keepClicks = Modifier.pointerInput(Unit) { detectTapGestures {} }

private val noCursor by lazy {
    PointerIcon(
        Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "none")
    )
}

/**
 * Everything on top of the video. Shown while the mouse moves and hidden, with the cursor, after 3 s of rest.
 * A click plays or pauses, a double click is full screen, the wheel is the volume. Keys: see [handleKey].
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PcControls(
    backend: VlcBackend,
    window: PcWindow,
    title: String?,
    subtitle: String?,
    transfer: TransferPill?,
    enabled: Boolean,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    aspect: AspectMode,
    onAspectChange: (AspectMode) -> Unit,
    onTrackPicked: (audio: Boolean, track: TrackInfo?) -> Unit,
    nextEpisode: NextEpisode?,
    onNextEpisode: (NextEpisode) -> Unit,
    onBack: () -> Unit
) {
    val position by backend.position.collectAsState()
    val duration by backend.duration.collectAsState()
    val playing by backend.isPlaying.collectAsState()
    val waiting = backend.bufferingState.collectAsState().value == BufferingState.BUFFERING
    val audioTracks by backend.audioTracks.collectAsState()
    val textTracks by backend.textTracks.collectAsState()

    var visible by remember { mutableStateOf(true) }
    var tracksOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Float?>(null) }
    var volume by remember { mutableIntStateOf(PcMemory.volume) }
    var muted by remember { mutableStateOf(false) }
    // What a key just did, for when the controls are hidden.
    var note by remember { mutableStateOf<String?>(null) }
    // Counted up by everything the viewer does, so the 3 s start again.
    var activity by remember { mutableIntStateOf(0) }

    fun touch() {
        visible = true
        activity++
    }

    fun say(text: String) {
        note = text
        activity++
    }

    fun toggle() {
        if (playing) backend.pause() else backend.play()
        say(if (playing) "Paused" else "Playing")
    }

    fun skip(ms: Long) {
        val target = TapZones.target(backend.position.value, ms, backend.duration.value)
        backend.seekTo(target)
        say(formatTime(target))
    }

    fun changeVolume(to: Int) {
        volume = to.coerceIn(0, 100)
        muted = false
        PcMemory.volume = volume
        backend.setVolume(volume)
        say("Volume $volume%")
    }

    fun mute() {
        muted = !muted
        backend.setVolume(if (muted) 0 else volume)
        say(if (muted) "Muted" else "Volume $volume%")
    }

    fun nextSubtitles() {
        if (textTracks.isEmpty()) return say("No subtitles")
        val options = listOf<TrackInfo?>(null) + textTracks
        val next = options[(options.indexOfFirst { it?.id == textTracks.firstOrNull { t -> t.selected }?.id } + 1) % options.size]
        backend.selectTextTrack(next?.id)
        onTrackPicked(false, next)
        say(next?.let { "Subtitles: ${it.label}" } ?: "Subtitles off")
    }

    fun toggleFullScreen() {
        if (window.mini) window.grow() else window.fullScreen = !window.fullScreen
        touch()
    }

    fun toggleMini() {
        tracksOpen = false
        settingsOpen = false
        if (window.mini) window.grow() else window.shrink(backend.videoRatio ?: (16f / 9f))
        touch()
    }

    /**
     * Space or K: play/pause. Left, Right: 10 s. Up, Down: volume. M: mute. F or F11: full screen. S: next subtitles.
     * N: next episode. P: picture-in-picture. Escape is handled by the BackHandlers below.
     */
    fun handleKey(event: KeyEvent): Boolean {
        if (!enabled || event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
        val action: () -> Unit = when (event.key) {
            Key.Spacebar, Key.K, Key.MediaPlayPause -> ::toggle
            Key.DirectionLeft, Key.J -> { { skip(-TapZones.SKIP_MS) } }
            Key.DirectionRight, Key.L -> { { skip(TapZones.SKIP_MS) } }
            Key.DirectionUp -> { { changeVolume(volume + VOLUME_STEP) } }
            Key.DirectionDown -> { { changeVolume(volume - VOLUME_STEP) } }
            Key.M -> ::mute
            Key.F, Key.F11 -> ::toggleFullScreen
            Key.S -> ::nextSubtitles
            Key.P -> ::toggleMini
            Key.N -> { { nextEpisode?.let(onNextEpisode) } }
            else -> return false
        }
        // The release belongs to the press: a button must not react to it.
        if (event.type == KeyEventType.KeyDown) action()
        return true
    }
    val latestKey by rememberUpdatedState(::handleKey)
    DisposableEffect(window) {
        window.keys = { latestKey(it) }
        onDispose {
            window.keys = null
            window.fullScreen = false
        }
    }

    // The newest answers first: a panel, then full screen, then the player itself.
    BackHandler(onBack = onBack)
    BackHandler(enabled = window.fullScreen) { window.fullScreen = false }
    BackHandler(enabled = window.mini) { window.grow() }
    BackHandler(enabled = tracksOpen || settingsOpen) {
        tracksOpen = false
        settingsOpen = false
    }

    val resting = playing && !tracksOpen && !settingsOpen && !dragging && enabled
    LaunchedEffect(visible, resting, activity) {
        if (visible && resting) {
            delay(HIDE_AFTER_MS)
            visible = false
        }
    }
    LaunchedEffect(playing) { if (!playing) visible = true }
    LaunchedEffect(note, activity) {
        if (note != null) {
            delay(NOTE_MS)
            note = null
        }
    }
    // A question or an error needs the room.
    LaunchedEffect(enabled) { if (!enabled) window.grow() }
    if (!enabled) return

    val mouse = remember { arrayOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .pointerHoverIcon(if (visible) PointerIcon.Default else noCursor, overrideDescendants = !visible)
            // Compose also reports a move when something changes under a resting mouse, and its "previous position" is only
            // kept while a button is down.
            .onPointerEvent(PointerEventType.Move) { event ->
                val at = event.changes.first().position
                if ((at - mouse[0]).getDistance() > 0.5f) {
                    mouse[0] = at
                    touch()
                }
            }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                if (tracksOpen || settingsOpen) return@onPointerEvent
                val down = event.changes.first().scrollDelta.y
                if (down != 0f) changeVolume(volume + if (down < 0) VOLUME_STEP else -VOLUME_STEP)
            }
    ) {
        val latestToggle by rememberUpdatedState(::toggle)
        val latestFullScreen by rememberUpdatedState(::toggleFullScreen)
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectTapGestures(onTap = { latestToggle() }, onDoubleTap = { latestFullScreen() })
            }
        )

        note?.let {
            Text(
                it, color = Parchment, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = if (window.mini) 12.dp else 84.dp)
                    .clip(RoundedCornerShape(12.dp)).background(Background.copy(alpha = 0.8f)).padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }

        if (window.mini) {
            AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
                MiniControls(
                    playing, waiting, position, duration,
                    onToggle = ::toggle,
                    onSkip = ::skip,
                    onSeek = {
                        touch()
                        backend.seekTo(it)
                    },
                    onDragging = { dragging = it },
                    onGrow = ::toggleMini
                )
            }
            return@Box
        }

        AnimatedVisibility(visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.7f), 0.25f to Color.Transparent, 0.7f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.85f)
                    )
                )
            ) {
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().then(keepClicks).padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PlayerButton(44.dp, Color.Transparent, "Back", onBack) { BackGlyph() }
                    Column(Modifier.weight(1f)) {
                        if (!title.isNullOrBlank()) Text(
                            title, color = Parchment, style = MaterialTheme.typography.titleMedium, fontSize = 18.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(subtitle, color = Soft, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (transfer != null) TransferPillView(transfer)
                }

                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(keepClicks).padding(start = 28.dp, end = 28.dp, bottom = 16.dp)) {
                    SeekBar(
                        positionMs = position, bufferedMs = position, durationMs = duration,
                        onSeek = {
                            touch()
                            backend.seekTo(it)
                        },
                        onDragging = { dragging = it },
                        modifier = Modifier.fillMaxWidth(),
                        onPreview = { preview = it }
                    )
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        PlayerButton(48.dp, Gold, if (playing) "Pause" else "Play", ::toggle) {
                            PlayPauseGlyph(playing, OnGold, Modifier.size(22.dp))
                        }
                        PlayerButton(44.dp, Color.Transparent, "Back 10 seconds", { skip(-TapZones.SKIP_MS) }) { SkipGlyph(false) }
                        PlayerButton(44.dp, Color.Transparent, "Forward 10 seconds", { skip(TapZones.SKIP_MS) }) { SkipGlyph(true) }
                        PlayerButton(44.dp, Color.Transparent, if (muted) "Sound on" else "Mute", ::mute) {
                            SpeakerGlyph(if (muted) 0 else volume)
                        }
                        VolumeBar(if (muted) 0 else volume, ::changeVolume) { dragging = it }
                        val shownTime = preview?.let { (it * duration.coerceAtLeast(0L)).toLong() } ?: position
                        Text(
                            "${formatTime(shownTime)}  /  ${if (duration > 0) formatTime(duration) else "--:--"}",
                            color = Soft, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp)
                        )
                        Spacer(Modifier.weight(1f))
                        // In the last minute the big "Next" button takes over.
                        if (nextEpisode != null && !NextButtonPolicy.inWindow(position, duration)) {
                            PlayerButton(44.dp, Color.Transparent, "Next episode", { onNextEpisode(nextEpisode) }) {
                                Glyph(20.dp) { u -> skipNextShape(Parchment, u) }
                            }
                        }
                        PlayerButton(44.dp, Color.Transparent, "Picture-in-picture", ::toggleMini) { PipGlyph() }
                        PlayerButton(44.dp, Color.Transparent, "Audio and subtitles", {
                            settingsOpen = false
                            tracksOpen = true
                        }) { SubtitlesGlyph() }
                        PlayerButton(44.dp, Color.Transparent, "Player settings", {
                            tracksOpen = false
                            settingsOpen = true
                        }) { SlidersGlyph() }
                        PlayerButton(44.dp, Color.Transparent, "Full screen", ::toggleFullScreen) { FullScreenGlyph(window.fullScreen) }
                    }
                }
            }
        }

        if (tracksOpen) SidePanel(onClose = { tracksOpen = false }) {
            TracksContent(
                audioTracks, textTracks,
                onSelectAudio = { id ->
                    backend.selectAudioTrack(id)
                    onTrackPicked(true, audioTracks.firstOrNull { it.id == id })
                },
                onSelectText = { id ->
                    backend.selectTextTrack(id)
                    onTrackPicked(false, textTracks.firstOrNull { it.id == id })
                }
            )
        }
        if (settingsOpen) SidePanel(onClose = { settingsOpen = false }) {
            SettingsContent(speed, onSpeedChange, aspect, onAspectChange)
        }
    }
}

/** All there is room for in the small window. */
@Composable
private fun MiniControls(
    playing: Boolean,
    /** A spinner is in the middle. */
    waiting: Boolean,
    position: Long,
    duration: Long,
    onToggle: () -> Unit,
    onSkip: (Long) -> Unit,
    onSeek: (Long) -> Unit,
    onDragging: (Boolean) -> Unit,
    onGrow: () -> Unit
) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))) {
        Box(Modifier.align(Alignment.TopEnd).padding(6.dp)) {
            PlayerButton(40.dp, Color.Transparent, "Back to the big window", onGrow) { FullScreenGlyph(false) }
        }
        if (!waiting) Row(
            Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            PlayerButton(40.dp, Color.Transparent, "Back 10 seconds", { onSkip(-TapZones.SKIP_MS) }) { SkipGlyph(false) }
            PlayerButton(48.dp, Gold, if (playing) "Pause" else "Play", onToggle) {
                PlayPauseGlyph(playing, OnGold, Modifier.size(22.dp))
            }
            PlayerButton(40.dp, Color.Transparent, "Forward 10 seconds", { onSkip(TapZones.SKIP_MS) }) { SkipGlyph(true) }
        }
        SeekBar(
            positionMs = position, bufferedMs = position, durationMs = duration,
            onSeek = onSeek, onDragging = onDragging,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().then(keepClicks).padding(horizontal = 12.dp)
        )
    }
}

@Composable
private fun VolumeBar(volume: Int, onChange: (Int) -> Unit, onDragging: (Boolean) -> Unit) {
    SeekBar(
        positionMs = volume.toLong(), bufferedMs = 0L, durationMs = 100L,
        onSeek = { onChange(it.toInt()) },
        onDragging = onDragging,
        modifier = Modifier.width(110.dp),
        onPreview = { it?.let { fraction -> onChange((fraction * 100).toInt()) } }
    )
}

@Composable
private fun SpeakerGlyph(volume: Int) = Glyph(22.dp) { u ->
    val body = Path().apply {
        moveTo(4f * u, 9.5f * u)
        lineTo(7.5f * u, 9.5f * u)
        lineTo(12f * u, 5.5f * u)
        lineTo(12f * u, 18.5f * u)
        lineTo(7.5f * u, 14.5f * u)
        lineTo(4f * u, 14.5f * u)
        close()
    }
    drawPath(body, Parchment)
    val stroke = strokeStyle(1.8f * u)
    fun wave(radius: Float) = drawArc(
        Parchment, startAngle = -45f, sweepAngle = 90f, useCenter = false,
        topLeft = Offset((12.5f - radius) * u, (12f - radius) * u),
        size = androidx.compose.ui.geometry.Size(radius * 2 * u, radius * 2 * u), style = stroke
    )
    if (volume == 0) {
        drawLine(Parchment, Offset(15.5f * u, 9.5f * u), Offset(20.5f * u, 14.5f * u), 1.8f * u, StrokeCap.Round)
        drawLine(Parchment, Offset(20.5f * u, 9.5f * u), Offset(15.5f * u, 14.5f * u), 1.8f * u, StrokeCap.Round)
    } else {
        wave(4f)
        if (volume > 50) wave(8f)
    }
}

/** Four corners, pointing out, or in to leave. */
@Composable
private fun FullScreenGlyph(on: Boolean) = Glyph(22.dp) { u ->
    val stroke = strokeStyle(1.8f * u)
    for (right in listOf(false, true)) for (bottom in listOf(false, true)) {
        fun x(v: Float) = (if (right) 24f - v else v) * u
        fun y(v: Float) = (if (bottom) 24f - v else v) * u
        val corner = Path().apply {
            if (on) {
                moveTo(x(4f), y(9f)); lineTo(x(9f), y(9f)); lineTo(x(9f), y(4f))
            } else {
                moveTo(x(4f), y(9f)); lineTo(x(4f), y(4f)); lineTo(x(9f), y(4f))
            }
        }
        drawPath(corner, Parchment, style = stroke)
    }
}
