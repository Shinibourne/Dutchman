package com.shinibourne.dutchman.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.playback.NextButtonPolicy
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Outline
import com.shinibourne.dutchman.ui.theme.Parchment
import kotlinx.coroutines.delay

private const val AUTO_HIDE_MS = 3_000L
private const val SKIP_FEEDBACK_MS = 650L
private const val LEVEL_FEEDBACK_MS = 700L
private val SWIPE_EDGE = 40.dp

private val TextSecondary = Color(0xFFC9C1B0)
private val TextDim = Color(0xFF7A7466)
private val ButtonScrim = Background.copy(alpha = 0.5f)

/** A double-tap seek that is showing its ripple; [token] changes with every tap so the animation restarts. */
private data class SkipFeedback(val zone: TapZone, val token: Int)

/**
 * Shared overlay for both backends, laid out as back, two-line title, peers pill and
 * the tracks and settings buttons on top; -10 s / play-pause / +10 s in the centre; seek bar, time, backend badge and
 * the next-episode pill at the bottom. A single tap shows or hides it, a double tap on the left or right third seeks
 * by 10 s, a vertical swipe changes brightness (left half) or volume (right half), and it hides itself after 3 s
 * while playing.
 */
@Composable
fun PlayerControls(
    backend: PlaybackBackend,
    /** Line 1 of the top bar. */
    title: String?,
    /** Line 2 of the top bar ("S2 · E5 · Name"); hidden when null. */
    subtitle: String?,
    /** The peers pill; hidden when null. */
    transfer: TransferPill?,
    enabled: Boolean,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    aspect: AspectMode,
    onAspectChange: (AspectMode) -> Unit,
    /** Restarts the current video on the other backend at the same position. */
    onSwitchPlayer: () -> Unit,
    /** The episode after this one, if any; shows the "Next episode" pill. */
    nextEpisode: NextEpisode?,
    onNextEpisode: (NextEpisode) -> Unit,
    onBack: () -> Unit,
    /** While the backend is buffering the screen draws a spinner in the centre, so the centre buttons step aside. */
    buffering: Boolean = false,
    /** Opens the "Cast to a TV" sheet; the cast icon is hidden when null. */
    onCast: (() -> Unit)? = null,
    /** The TV is playing and [backend] drives it: no subtitles, settings or player badge, and the cast icon is lit. */
    casting: Boolean = false,
    /** Shrinks the video to the small floating window; its button is hidden when null. */
    onPip: (() -> Unit)? = null,
    /** The viewer picked a track by hand: audio (true) or subtitles (false; null track = off). */
    onTrackPicked: (audio: Boolean, track: TrackInfo?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier
) {
    val position by backend.position.collectAsState()
    val buffered by backend.bufferedPosition.collectAsState()
    val duration by backend.duration.collectAsState()
    val isPlaying by backend.isPlaying.collectAsState()
    val audioTracks by backend.audioTracks.collectAsState()
    val textTracks by backend.textTracks.collectAsState()

    var visible by remember { mutableStateOf(true) }
    var tracksOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var skipFeedback by remember { mutableStateOf<SkipFeedback?>(null) }
    // Bumped by every interaction so the 3 s hide timer restarts.
    var interactions by remember { mutableIntStateOf(0) }

    fun touch() {
        visible = true
        interactions++
    }

    fun skipBy(deltaMs: Long) {
        backend.seekTo(TapZones.target(position, deltaMs, duration))
    }

    LaunchedEffect(visible, isPlaying, tracksOpen, settingsOpen, dragging, interactions, enabled) {
        if (visible && isPlaying && !tracksOpen && !settingsOpen && !dragging && enabled) {
            delay(AUTO_HIDE_MS)
            visible = false
        }
    }

    LaunchedEffect(skipFeedback) {
        if (skipFeedback != null) {
            delay(SKIP_FEEDBACK_MS)
            skipFeedback = null
        }
    }

    val context = LocalContext.current
    val levels = remember(context) { DeviceLevels(context) }
    var levelFeedback by remember { mutableStateOf<LevelFeedback?>(null) }
    var swiping by remember { mutableStateOf(false) }
    // Brightness is for this video only: the phone's own setting comes back when the player goes away.
    DisposableEffect(levels) { onDispose { levels.resetBrightness() } }
    LaunchedEffect(levelFeedback, swiping) {
        if (levelFeedback != null && !swiping) {
            delay(LEVEL_FEEDBACK_MS)
            levelFeedback = null
        }
    }

    BackHandler(enabled = tracksOpen || settingsOpen) {
        tracksOpen = false
        settingsOpen = false
    }

    if (!enabled) return

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val compact = maxWidth < 600.dp

        // Tap catcher: sits behind the controls, so only taps and swipes on empty space reach it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(levels) {
                    detectLevelSwipes(
                        levels = levels,
                        edgePx = SWIPE_EDGE.toPx(),
                        onLevel = { side, level ->
                            swiping = true
                            levelFeedback = LevelFeedback(side, level, (levelFeedback?.token ?: 0) + 1)
                        },
                        onEnd = { swiping = false }
                    )
                }
                .pointerInput(backend) {
                    detectTapGestures(
                        onTap = {
                            if (visible) visible = false else touch()
                        },
                        onDoubleTap = { offset ->
                            val zone = TapZones.zone(offset.x, size.width.toFloat())
                            val delta = TapZones.skipMs(zone)
                            if (delta != 0L) {
                                skipBy(delta)
                                skipFeedback = SkipFeedback(zone, (skipFeedback?.token ?: 0) + 1)
                                // Keep the bar up (and its timer fresh) if it was already showing.
                                if (visible) interactions++
                            }
                        }
                    )
                }
        )

        skipFeedback?.let { feedback ->
            SkipRipple(
                feedback = feedback,
                modifier = Modifier
                    .align(if (feedback.zone == TapZone.LEFT) Alignment.CenterStart else Alignment.CenterEnd)
                    .fillMaxHeight()
                    .fillMaxWidth(1f / 3f)
            )
        }

        AnimatedVisibility(
            visible = levelFeedback != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (compact) 64.dp else 80.dp)
        ) {
            // Keeps showing the last level while fading out.
            val last = remember { arrayOfNulls<LevelFeedback>(1) }
            levelFeedback?.let { last[0] = it }
            last[0]?.let { LevelIndicator(it) }
        }

        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.7f),
                            0.3f to Color.Transparent,
                            0.62f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.8f)
                        )
                    )
            ) {
                // Top bar: back, two-line title, peers pill, tracks, settings.
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(horizontal = if (compact) 12.dp else 20.dp, vertical = if (compact) 8.dp else 14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PlayerButton(44.dp, Color.Transparent, "Back", onBack) { BackGlyph() }
                        Column(modifier = Modifier.weight(1f)) {
                            if (!title.isNullOrBlank()) {
                                Text(
                                    text = title,
                                    color = Parchment,
                                    style = MaterialTheme.typography.titleMedium.copy(
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (!subtitle.isNullOrBlank()) {
                                Text(
                                    text = subtitle,
                                    color = TextSecondary,
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (transfer != null && !compact) TransferPillView(transfer)
                        if (onPip != null) PlayerButton(44.dp, Color.Transparent, "Picture-in-picture", onPip) { PipGlyph() }
                        if (onCast != null) {
                            PlayerButton(44.dp, Color.Transparent, if (casting) "Casting" else "Cast to a TV", {
                                touch()
                                onCast()
                            }) { CastGlyph(if (casting) Gold else Parchment) }
                        }
                        if (!casting) {
                            PlayerButton(44.dp, Color.Transparent, "Audio and subtitles", {
                                touch()
                                settingsOpen = false
                                tracksOpen = true
                            }) { SubtitlesGlyph() }
                            PlayerButton(44.dp, Color.Transparent, "Player settings", {
                                touch()
                                tracksOpen = false
                                settingsOpen = true
                            }) { SlidersGlyph() }
                        }
                    }
                    // Too narrow for the pill beside the title: it gets its own line under the back button.
                    if (transfer != null && compact) {
                        Box(modifier = Modifier.padding(start = 52.dp, top = 2.dp)) { TransferPillView(transfer) }
                    }
                }

                // Centre: -10 s, play/pause, +10 s.
                if (!buffering) Row(
                    modifier = Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 28.dp else 48.dp)
                ) {
                    PlayerButton(56.dp, ButtonScrim, "Back 10 seconds", {
                        touch()
                        skipBy(-TapZones.SKIP_MS)
                    }) { SkipGlyph(forward = false) }
                    PlayerButton(76.dp, Gold, if (isPlaying) "Pause" else "Play", {
                        touch()
                        if (isPlaying) backend.pause() else backend.play()
                    }) { PlayPauseGlyph(playing = isPlaying, color = OnGold, modifier = Modifier.size(30.dp)) }
                    PlayerButton(56.dp, ButtonScrim, "Forward 10 seconds", {
                        touch()
                        skipBy(TapZones.SKIP_MS)
                    }) { SkipGlyph(forward = true) }
                }

                // Bottom: seek bar, then time, backend badge and the next-episode pill.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .windowInsetsPadding(WindowInsets.displayCutout)
                        .padding(start = 28.dp, end = 28.dp, bottom = if (compact) 12.dp else 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SeekBar(
                        positionMs = position,
                        bufferedMs = buffered,
                        durationMs = duration,
                        onSeek = {
                            touch()
                            backend.seekTo(it)
                        },
                        onDragging = { dragging = it },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(formatTime(position), color = TextSecondary, fontSize = 12.sp)
                            Text(
                                "/ " + if (duration > 0) formatTime(duration) else "--:--",
                                color = TextDim,
                                fontSize = 12.sp
                            )
                        }
                        if (!casting) Box(
                            modifier = Modifier
                                .border(1.dp, Outline, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(backendLabel(backend.kind), color = TextSecondary, fontSize = 11.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        // In the last minute the big red "Next" pill takes over; one Next button at a time.
                        if (nextEpisode != null && !NextButtonPolicy.inWindow(position, duration)) {
                            Row(
                                modifier = Modifier
                                    .height(36.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(Parchment.copy(alpha = 0.1f))
                                    .clickable {
                                        touch()
                                        onNextEpisode(nextEpisode)
                                    }
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text("Next episode", color = Parchment, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Glyph(14.dp) { u -> skipNextShape(Parchment, u) }
                            }
                        }
                    }
                }
            }
        }

        if (tracksOpen) {
            SidePanel(onClose = { tracksOpen = false }) {
                TracksContent(
                    audioTracks = audioTracks,
                    textTracks = textTracks,
                    onSelectAudio = { id ->
                        backend.selectAudioTrack(id)
                        onTrackPicked(true, audioTracks.firstOrNull { it.id == id })
                    },
                    onSelectText = { id ->
                        backend.selectTextTrack(id)
                        onTrackPicked(false, id?.let { textTracks.firstOrNull { t -> t.id == it } })
                    }
                )
            }
        }

        if (settingsOpen) {
            SidePanel(onClose = { settingsOpen = false }) {
                SettingsContent(
                    speed = speed,
                    onSpeedChange = onSpeedChange,
                    aspect = aspect,
                    onAspectChange = onAspectChange,
                    kind = backend.kind,
                    onSwitchPlayer = {
                        settingsOpen = false
                        onSwitchPlayer()
                    }
                )
            }
        }
    }
}

/** The ripple and "-10 s" / "+10 s" label that follows a double tap, over the tapped third. */
@Composable
private fun SkipRipple(feedback: SkipFeedback, modifier: Modifier) {
    val progress = remember(feedback.token) { Animatable(0f) }
    LaunchedEffect(feedback.token) { progress.animateTo(1f, tween(SKIP_FEEDBACK_MS.toInt())) }
    val label = if (feedback.zone == TapZone.LEFT) "−10 s" else "+10 s"
    Box(
        modifier = modifier.drawBehind {
            val p = progress.value
            drawCircle(
                color = Color.White.copy(alpha = 0.18f * (1f - p)),
                radius = size.minDimension * (0.35f + 0.45f * p),
                center = Offset(size.width / 2f, size.height / 2f)
            )
        },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = Parchment,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            modifier = Modifier.graphicsLayer { alpha = 1f - progress.value * progress.value }
        )
    }
}
