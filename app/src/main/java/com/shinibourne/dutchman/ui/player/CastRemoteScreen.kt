package com.shinibourne.dutchman.ui.player

import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shinibourne.dutchman.data.cast.CastDevice
import com.shinibourne.dutchman.data.cast.CastNotificationActions
import com.shinibourne.dutchman.data.cast.CastVolume
import com.shinibourne.dutchman.data.playback.AutoplayPolicy
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.presentation.viewmodel.CastRemoteState
import com.shinibourne.dutchman.presentation.viewmodel.CastRemoteViewModel
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Outline
import com.shinibourne.dutchman.ui.theme.Parchment
import com.shinibourne.dutchman.ui.theme.Surface
import kotlinx.coroutines.delay

private val BackdropHeightPortrait = 210.dp
private val PosterWidth = 100.dp
private val PosterHeight = 150.dp
private val PosterOverlap = 75.dp
private val PlayCircle = 76.dp
private const val GESTURE_FEEDBACK_MS = 650L
private val VOLUME_SWIPE_STEP = 36.dp

/** What the host (the player screen, or the remote's own route) does for the buttons that leave the remote. */
class CastRemoteActions(
    /** Leaves the remote; the cast keeps going and the mini bar shows. */
    val onBack: () -> Unit,
    /** Stops the TV and resumes on the phone. */
    val onStopCasting: () -> Unit,
    /** Stops the TV without resuming on the phone. */
    val onDisconnect: () -> Unit,
    /** Plays [NextEpisode] on the TV. */
    val onNextEpisode: (NextEpisode) -> Unit
)

/**
 * The remote that replaces the video while the TV plays. Portrait: top bar, backdrop with the poster over its lower
 * edge, status, seek bar, transport, volume, up next, stop. Landscape: the picture on the left and the same controls
 * on the right. State lives in [CastRemoteViewModel]; this file only draws it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastRemoteScreen(
    viewModel: CastRemoteViewModel,
    actions: CastRemoteActions,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var moreOpen by remember { mutableStateOf(false) }
    var castSheetOpen by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.notices.collect { snackbar.showSnackbar(it) } }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Background)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            RemoteTopBar(state, onBack = actions.onBack, onMore = { moreOpen = true })
            if (landscape) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(start = 16.dp, bottom = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Picture(state, viewModel, backdropHeight = null, modifier = Modifier.fillMaxSize())
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Controls(state, viewModel, actions)
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Picture(
                        state, viewModel,
                        backdropHeight = BackdropHeightPortrait,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(BackdropHeightPortrait + PosterOverlap)
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Controls(state, viewModel, actions)
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 8.dp)
        )
    }

    if (moreOpen) {
        ModalBottomSheet(
            onDismissRequest = { moreOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            Column(modifier = Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
                DisabledRow("Audio track")
                DisabledRow("Subtitles")
                SheetRow("Cast to another TV") {
                    moreOpen = false
                    castSheetOpen = true
                }
                SheetRow("Disconnect") {
                    moreOpen = false
                    actions.onDisconnect()
                }
            }
        }
    }
    if (castSheetOpen) {
        CastSheet(
            onDismiss = { castSheetOpen = false },
            onPick = { device: CastDevice ->
                castSheetOpen = false
                viewModel.switchDevice(context, device)
            }
        )
    }
}

@Composable
private fun RemoteTopBar(state: CastRemoteState, onBack: () -> Unit, onMore: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .semantics { contentDescription = "Back" }
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center
        ) { BackGlyph() }
        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(
                text = state.title,
                color = Parchment,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            state.subtitle?.let {
                Text(text = it, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .semantics { contentDescription = "More" }
                .clickable(onClick = onMore),
            contentAlignment = Alignment.Center
        ) { Text("⋯", color = Parchment, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
    }
}

/**
 * The backdrop with its dark gradient and the poster over its lower edge. Double tap on the left/right half seeks
 * -10/+10 s; a vertical swipe on the right half changes the TV volume; the left half does nothing else.
 * [backdropHeight] null fills the available height (landscape).
 */
@Composable
private fun Picture(
    state: CastRemoteState,
    viewModel: CastRemoteViewModel,
    backdropHeight: Dp?,
    modifier: Modifier = Modifier
) {
    var feedback by remember { mutableStateOf<Pair<Boolean, Int>?>(null) }
    val density = LocalDensity.current
    val swipeStepPx = with(density) { VOLUME_SWIPE_STEP.toPx() }
    val currentViewModel by rememberUpdatedState(viewModel)

    Box(modifier = modifier) {
        val picture = Modifier
            .then(if (backdropHeight != null) Modifier.fillMaxWidth().height(backdropHeight) else Modifier.fillMaxSize())
            .align(Alignment.TopStart)
            .then(if (backdropHeight == null) Modifier.clip(RoundedCornerShape(14.dp)) else Modifier)
        Box(
            modifier = picture
                .background(Surface)
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { offset ->
                        val forward = offset.x >= size.width / 2f
                        currentViewModel.skip(if (forward) CastNotificationActions.SKIP_MS else -CastNotificationActions.SKIP_MS)
                        feedback = forward to ((feedback?.second ?: 0) + 1)
                    })
                }
                .pointerInput(Unit) {
                    var onRightHalf = false
                    var travelled = 0f
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            onRightHalf = offset.x >= size.width / 2f
                            travelled = 0f
                        },
                        onDragEnd = { travelled = 0f },
                        onDragCancel = { travelled = 0f }
                    ) { change, dragAmount ->
                        if (!onRightHalf) return@detectVerticalDragGestures
                        change.consume()
                        travelled += dragAmount
                        while (travelled <= -swipeStepPx) {
                            currentViewModel.volumeStep(1) // up
                            travelled += swipeStepPx
                        }
                        while (travelled >= swipeStepPx) {
                            currentViewModel.volumeStep(-1)
                            travelled -= swipeStepPx
                        }
                    }
                }
        ) {
            AsyncImage(
                model = state.backdropUrl ?: state.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Background.copy(alpha = 0.35f),
                            0.55f to Background.copy(alpha = 0.55f),
                            1f to Background
                        )
                    )
            )
            feedback?.let { SkipFeedbackLabel(it, Modifier.align(if (it.first) Alignment.CenterEnd else Alignment.CenterStart)) }
        }
        if (backdropHeight != null) {
            AsyncImage(
                model = state.posterUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp)
                    .size(PosterWidth, PosterHeight)
                    .shadow(12.dp, RoundedCornerShape(12.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(Surface)
                    .border(1.dp, Outline, RoundedCornerShape(12.dp))
            )
        }
    }
}

@Composable
private fun SkipFeedbackLabel(feedback: Pair<Boolean, Int>, modifier: Modifier) {
    val progress = remember(feedback.second) { Animatable(0f) }
    LaunchedEffect(feedback.second) { progress.animateTo(1f, tween(GESTURE_FEEDBACK_MS.toInt())) }
    if (progress.value >= 1f) return
    Text(
        text = if (feedback.first) "+10 s" else "−10 s",
        color = Parchment,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier
            .padding(horizontal = 32.dp)
            .graphicsLayer { alpha = 1f - progress.value }
    )
}

/** Status, seek bar, transport, volume, up next and stop: everything under the picture. */
@Composable
private fun ColumnScope.Controls(state: CastRemoteState, viewModel: CastRemoteViewModel, actions: CastRemoteActions) {
    StatusLine(state)
    SeekSection(state, viewModel)
    Transport(state, viewModel)
    VolumeRow(state, viewModel)
    UpNext(state, onPlay = { next -> actions.onNextEpisode(next) }, onCancel = viewModel::cancelAutoplay)
    OutlinedButton(
        onClick = actions.onStopCasting,
        modifier = Modifier.fillMaxWidth().height(48.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Outline)
    ) { Text("Stop casting", color = Parchment) }
}

@Composable
private fun StatusLine(state: CastRemoteState) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.connecting) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Gold)
                Text("Connecting to ${state.deviceName}…", color = Parchment, fontSize = 15.sp)
            } else {
                CastGlyph(Gold)
                Text("Playing on ${state.deviceName}", color = Parchment, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        state.pill?.let { TransferPillView(it) }
    }
}

@Composable
private fun SeekSection(state: CastRemoteState, viewModel: CastRemoteViewModel) {
    var preview by remember { mutableStateOf<Float?>(null) }
    val total = state.durationMs.coerceAtLeast(0L)
    val shown = preview?.let { (it * total).toLong() } ?: state.positionMs
    Column {
        SeekBar(
            positionMs = state.positionMs,
            bufferedMs = state.positionMs,
            durationMs = state.durationMs,
            onSeek = viewModel::seekTo,
            onDragging = {},
            modifier = Modifier.fillMaxWidth(),
            onPreview = { preview = it }
        )
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                text = formatTime(shown),
                color = if (preview != null) Gold else Parchment,
                fontSize = 13.sp,
                fontWeight = if (preview != null) FontWeight.Bold else FontWeight.Normal
            )
            Text(
                text = if (state.durationMs > 0) formatTime(state.durationMs) else "--:--",
                color = Muted,
                fontSize = 13.sp
            )
        }
    }
}

/** −10 s, the 76 dp gold play/pause circle, +10 s: a fixed row, nothing can overlap. */
@Composable
private fun Transport(state: CastRemoteState, viewModel: CastRemoteViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .semantics { contentDescription = "Back 10 seconds" }
                .clickable(onClick = viewModel::rewind),
            contentAlignment = Alignment.Center
        ) { SkipGlyph(forward = false) }
        Box(
            modifier = Modifier
                .size(PlayCircle)
                .clip(CircleShape)
                .background(Gold)
                .semantics { contentDescription = if (state.playing) "Pause" else "Play" }
                .clickable(onClick = viewModel::playPause),
            contentAlignment = Alignment.Center
        ) {
            PlayPauseGlyph(playing = state.playing, color = OnGold, modifier = Modifier.size(36.dp))
            if (state.busy) {
                CircularProgressIndicator(
                    modifier = Modifier.size(PlayCircle - 8.dp),
                    strokeWidth = 3.dp,
                    color = OnGold.copy(alpha = 0.7f)
                )
            }
        }
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .semantics { contentDescription = "Forward 10 seconds" }
                .clickable(onClick = viewModel::forward),
            contentAlignment = Alignment.Center
        ) { SkipGlyph(forward = true) }
    }
}

@Composable
private fun VolumeRow(state: CastRemoteState, viewModel: CastRemoteViewModel) {
    val volume = state.volume
    val fraction = (volume ?: 0) / CastVolume.MAX.toFloat()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VolumeButton("−", "Volume down") { viewModel.volumeStep(-1) }
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        viewModel.setVolume((offset.x / size.width * CastVolume.MAX).toInt())
                    }
                }
        ) {
            val track = 6.dp.toPx()
            val y = size.height / 2f
            val corner = CornerRadius(track / 2f)
            drawRoundRect(Parchment.copy(alpha = 0.2f), Offset(0f, y - track / 2f), Size(size.width, track), corner)
            drawRoundRect(Gold, Offset(0f, y - track / 2f), Size(size.width * fraction, track), corner)
        }
        Text(
            text = volume?.toString() ?: "--",
            color = Parchment,
            fontSize = 13.sp,
            textAlign = TextAlign.End,
            modifier = Modifier.width(28.dp)
        )
        VolumeButton("+", "Volume up") { viewModel.volumeStep(1) }
    }
}

@Composable
private fun VolumeButton(label: String, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .border(1.dp, Outline, CircleShape)
            .semantics { contentDescription = description }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(label, color = Parchment, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
}

/** "Up next · S1 · E3": tap plays it on the TV. While autoplay counts down it reads "Up next in 5s" with Cancel. */
@Composable
private fun UpNext(state: CastRemoteState, onPlay: (NextEpisode) -> Unit, onCancel: () -> Unit) {
    val next = state.next ?: return
    val play by rememberUpdatedState(onPlay)
    var remaining by remember(next, state.countingDown) { mutableIntStateOf(AutoplayPolicy.COUNTDOWN_SECONDS) }
    LaunchedEffect(next, state.countingDown) {
        if (!state.countingDown) return@LaunchedEffect
        while (remaining > 0) {
            delay(1_000)
            remaining--
        }
        play(next)
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, Outline, RoundedCornerShape(14.dp))
            .clickable(enabled = !state.loadingNext) { play(next) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (state.countingDown) "Up next in ${remaining}s" else "Up next · ${next.label}",
                color = Parchment,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            if (state.countingDown) Text(next.label, color = Muted, fontSize = 13.sp)
        }
        when {
            state.loadingNext -> CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Gold)
            state.countingDown -> TextButton(onClick = onCancel) { Text("Cancel", color = Gold) }
            else -> Text("▶", color = Gold, fontSize = 18.sp)
        }
    }
}

@Composable
private fun SheetRow(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        color = Parchment,
        fontSize = 16.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 16.dp)
    )
}

@Composable
private fun DisabledRow(label: String) {
    Column(modifier = Modifier.fillMaxWidth().alpha(0.45f).padding(vertical = 12.dp)) {
        Text(label, color = Parchment, fontSize = 16.sp)
        Text("Change it with your TV remote's settings menu", color = Muted, fontSize = 13.sp)
    }
}

