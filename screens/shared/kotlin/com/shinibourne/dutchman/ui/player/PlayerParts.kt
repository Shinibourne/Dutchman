package com.shinibourne.dutchman.ui.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.ui.sideScroll
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Parchment
import com.shinibourne.dutchman.ui.theme.Red
import com.shinibourne.dutchman.ui.theme.SeedGood
import kotlin.math.abs

// What the players of the phone and the PC have in common.

private val TextSecondary = Color(0xFFC9C1B0)
private val TextDim = Color(0xFF7A7466)
private val PillScrim = Background.copy(alpha = 0.7f)

val PLAYBACK_SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

/** A round (or transparent) tap target with a spoken label. */
@Composable
fun PlayerButton(
    buttonSize: Dp,
    fill: Color,
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .background(fill)
            .semantics { contentDescription = description }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { content() }
}

@Composable
fun TransferPillView(pill: TransferPill) {
    Row(
        modifier = Modifier
            .height(28.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(PillScrim)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(if (pill.dot == TransferDot.READY) SeedGood else Gold)
        )
        Spacer(Modifier.width(6.dp))
        Text(pill.text, color = TextSecondary, fontSize = 12.sp, maxLines = 1)
    }
}

// --- Icons, drawn on a 24-unit grid like the SVGs in the mockup (the app has no icon-font dependency). ---

@Composable
fun Glyph(iconSize: Dp, modifier: Modifier = Modifier, draw: DrawScope.(Float) -> Unit) {
    Canvas(modifier = modifier.size(iconSize)) { draw(this.size.width / 24f) }
}

fun DrawScope.strokeStyle(width: Float) = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round)

@Composable
fun BackGlyph() {
    Glyph(22.dp) { u ->
        val chevron = Path().apply {
            moveTo(15f * u, 5f * u)
            lineTo(8f * u, 12f * u)
            lineTo(15f * u, 19f * u)
        }
        drawPath(chevron, Parchment, style = strokeStyle(2f * u))
    }
}

@Composable
fun SubtitlesGlyph() {
    Glyph(22.dp) { u ->
        val stroke = strokeStyle(1.8f * u)
        drawRoundRect(
            color = Parchment,
            topLeft = Offset(3f * u, 5f * u),
            size = Size(18f * u, 14f * u),
            cornerRadius = CornerRadius(2f * u),
            style = stroke
        )
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(Parchment, Offset(x1 * u, y1 * u), Offset(x2 * u, y2 * u), strokeWidth = 1.8f * u, cap = StrokeCap.Round)
        line(7f, 12f, 11f, 12f)
        line(13f, 12f, 17f, 12f)
        line(7f, 15f, 15f, 15f)
    }
}

/** A screen with a small one in its corner. */
@Composable
fun PipGlyph() = Glyph(22.dp) { u ->
    drawRoundRect(
        Parchment, Offset(2.5f * u, 5f * u), Size(19f * u, 14f * u), CornerRadius(1.5f * u), style = strokeStyle(1.8f * u)
    )
    drawRoundRect(Parchment, Offset(11.5f * u, 11.5f * u), Size(7.5f * u, 5f * u), CornerRadius(1f * u))
}

/** The usual "cast" icon: a screen with three signal arcs in its bottom-left corner. */
@Composable
fun CastGlyph(color: Color) {
    Glyph(22.dp) { u ->
        val stroke = strokeStyle(1.8f * u)
        val frame = Path().apply {
            moveTo(2f * u, 8f * u)
            lineTo(2f * u, 6f * u)
            quadraticBezierTo(2f * u, 5f * u, 3f * u, 5f * u)
            lineTo(21f * u, 5f * u)
            quadraticBezierTo(22f * u, 5f * u, 22f * u, 6f * u)
            lineTo(22f * u, 18f * u)
            quadraticBezierTo(22f * u, 19f * u, 21f * u, 19f * u)
            lineTo(14f * u, 19f * u)
        }
        drawPath(frame, color, style = stroke)
        for (radius in listOf(4f, 8f)) {
            drawArc(
                color = color,
                startAngle = 270f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset((2f - radius) * u, (19f - radius) * u),
                size = Size(radius * 2f * u, radius * 2f * u),
                style = stroke
            )
        }
        drawCircle(color, radius = 1.3f * u, center = Offset(3f * u, 19f * u))
    }
}

@Composable
fun SlidersGlyph() {
    Glyph(22.dp) { u ->
        val stroke = strokeStyle(1.8f * u)
        fun line(x1: Float, y: Float, x2: Float) =
            drawLine(Parchment, Offset(x1 * u, y * u), Offset(x2 * u, y * u), strokeWidth = 1.8f * u, cap = StrokeCap.Round)
        line(4f, 6f, 14f)
        line(18f, 6f, 20f)
        line(4f, 12f, 8f)
        line(12f, 12f, 20f)
        line(4f, 18f, 16f)
        drawCircle(Parchment, radius = 2f * u, center = Offset(16f * u, 6f * u), style = stroke)
        drawCircle(Parchment, radius = 2f * u, center = Offset(10f * u, 12f * u), style = stroke)
        drawCircle(Parchment, radius = 2f * u, center = Offset(18f * u, 18f * u), style = stroke)
    }
}

/** The circular arrow with a "10" inside, pointing back or forward. */
@Composable
fun SkipGlyph(forward: Boolean) {
    Box(contentAlignment = Alignment.Center) {
        Glyph(30.dp) { u ->
            val stroke = strokeStyle(1.6f * u)
            drawArc(
                color = Parchment,
                startAngle = if (forward) 0f else 180f,
                sweepAngle = if (forward) 315f else -315f,
                useCenter = false,
                topLeft = Offset(4f * u, 4f * u),
                size = Size(16f * u, 16f * u),
                style = stroke
            )
            val head = Path().apply {
                if (forward) {
                    moveTo(20f * u, 4f * u)
                    lineTo(20f * u, 8f * u)
                    lineTo(16f * u, 8f * u)
                } else {
                    moveTo(4f * u, 4f * u)
                    lineTo(4f * u, 8f * u)
                    lineTo(8f * u, 8f * u)
                }
            }
            drawPath(head, Parchment, style = stroke)
        }
        Text("10", color = Parchment, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

fun DrawScope.skipNextShape(color: Color, u: Float) {
    val triangle = Path().apply {
        moveTo(6f * u, 5f * u)
        lineTo(6f * u, 19f * u)
        lineTo(16f * u, 12f * u)
        close()
    }
    drawPath(triangle, color)
    drawRect(color, topLeft = Offset(18f * u, 5f * u), size = Size(2f * u, 14f * u))
}

@Composable
fun PlayPauseGlyph(playing: Boolean, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val u = size.width / 24f
        if (playing) {
            val corner = CornerRadius(1f * u)
            drawRoundRect(color, Offset(6f * u, 5f * u), Size(4f * u, 14f * u), corner)
            drawRoundRect(color, Offset(14f * u, 5f * u), Size(4f * u, 14f * u), corner)
        } else {
            val triangle = Path().apply {
                moveTo(8f * u, 5f * u)
                lineTo(8f * u, 19f * u)
                lineTo(19f * u, 12f * u)
                close()
            }
            drawPath(triangle, color)
        }
    }
}

@Composable
fun SeekBar(
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    onDragging: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    /** The fraction under the thumb while dragging, null when released; the cast remote shows the target time. */
    onPreview: (Float?) -> Unit = {}
) {
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    val currentOnPreview by rememberUpdatedState(onPreview)
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentOnDragging by rememberUpdatedState(onDragging)
    val total = durationMs.coerceAtLeast(0L)
    val played = dragFraction ?: if (total > 0) (positionMs.toFloat() / total).coerceIn(0f, 1f) else 0f
    val bufferedFraction = if (total > 0) (bufferedMs.toFloat() / total).coerceIn(0f, 1f) else 0f

    Canvas(
        modifier = modifier
            .height(32.dp)
            .pointerInput(total) {
                detectTapGestures { offset ->
                    if (total > 0) currentOnSeek((offset.x / size.width).coerceIn(0f, 1f).times(total).toLong())
                }
            }
            .pointerInput(total) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragFraction = (offset.x / size.width).coerceIn(0f, 1f)
                        currentOnPreview(dragFraction)
                        currentOnDragging(true)
                    },
                    onDragEnd = {
                        val fraction = dragFraction
                        dragFraction = null
                        currentOnPreview(null)
                        currentOnDragging(false)
                        if (fraction != null && total > 0) currentOnSeek((fraction * total).toLong())
                    },
                    onDragCancel = {
                        dragFraction = null
                        currentOnPreview(null)
                        currentOnDragging(false)
                    }
                ) { change, _ ->
                    change.consume()
                    dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                    currentOnPreview(dragFraction)
                }
            }
    ) {
        val trackHeight = 4.dp.toPx()
        val centerY = size.height / 2f
        val corner = CornerRadius(trackHeight / 2f)
        fun bar(fraction: Float, color: Color) {
            drawRoundRect(
                color = color,
                topLeft = Offset(0f, centerY - trackHeight / 2f),
                size = Size(size.width * fraction, trackHeight),
                cornerRadius = corner
            )
        }
        bar(1f, Parchment.copy(alpha = 0.2f))
        bar(bufferedFraction, Parchment.copy(alpha = 0.4f))
        bar(played, Red)
        // 16 dp gold thumb inside a 2 dp ring in the page colour.
        val thumb = Offset(size.width * played, centerY)
        drawCircle(Background, radius = 10.dp.toPx(), center = thumb)
        drawCircle(Gold, radius = 8.dp.toPx(), center = thumb)
    }
}

/** The right-hand panel shared by the tracks and settings menus; tapping outside it closes it. */
@Composable
fun SidePanel(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.4f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onClose() }
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(320.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            content = content
        )
    }
}

@Composable
fun TracksContent(
    audioTracks: List<TrackInfo>,
    textTracks: List<TrackInfo>,
    onSelectAudio: (String) -> Unit,
    onSelectText: (String?) -> Unit
) {
    Text("Audio", color = Parchment, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    if (audioTracks.isEmpty()) {
        TrackRow("No audio tracks", selected = false, onClick = {})
    }
    audioTracks.forEach { track ->
        TrackRow(track.label, track.selected) { onSelectAudio(track.id) }
    }
    Spacer(Modifier.height(24.dp))
    Text("Subtitles", color = Parchment, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    TrackRow("Off", selected = textTracks.none { it.selected }) { onSelectText(null) }
    textTracks.forEach { track ->
        TrackRow(track.label, track.selected) { onSelectText(track.id) }
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        text = (if (selected) "●  " else "○  ") + label,
        color = if (selected) Gold else Parchment,
        style = MaterialTheme.typography.bodyLarge,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp)
    )
}

@Composable
fun SettingsContent(
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    aspect: AspectMode,
    onAspectChange: (AspectMode) -> Unit,
    /** Null where there is only one player. */
    kind: BackendKind? = null,
    onSwitchPlayer: () -> Unit = {}
) {
    Text("Player settings", color = Parchment, style = MaterialTheme.typography.titleMedium)

    SectionLabel("Playback speed")
    PLAYBACK_SPEEDS.chunked(3).forEach { row ->
        Row(
            modifier = Modifier.padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            row.forEach { value ->
                Chip(formatSpeed(value), selected = abs(value - speed) < 0.001f) { onSpeedChange(value) }
            }
        }
    }

    SectionLabel("Aspect")
    Row(
        modifier = Modifier.sideScroll(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AspectMode.entries.forEach { mode ->
            Chip(aspectLabel(mode), selected = mode == aspect) { onAspectChange(mode) }
        }
    }

    if (kind == null) return
    SectionLabel("Player")
    Text("Playing in ${backendLabel(kind)}", color = TextSecondary, style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(8.dp))
    Chip("Switch to ${backendLabel(otherBackend(kind))}", selected = false, onClick = onSwitchPlayer)
}

@Composable
private fun SectionLabel(text: String) {
    Spacer(Modifier.height(20.dp))
    Text(text, color = TextDim, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) Gold else Parchment.copy(alpha = 0.1f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) OnGold else Parchment,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

fun formatTime(ms: Long): String = ResumePolicy.formatPosition(ms)

fun formatSpeed(speed: Float): String =
    (if (speed % 1f == 0f) speed.toInt().toString() else speed.toString().trimEnd('0')) + "x"

fun aspectLabel(mode: AspectMode): String = when (mode) {
    AspectMode.FIT -> "Fit"
    AspectMode.FILL -> "Fill"
    AspectMode.ZOOM -> "Zoom"
}
