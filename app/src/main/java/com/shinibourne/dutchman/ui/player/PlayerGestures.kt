package com.shinibourne.dutchman.ui.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.media.AudioManager
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Parchment
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Which level a vertical swipe changes: brightness on the left half, volume on the right. */
enum class SwipeSide { BRIGHTNESS, VOLUME }

/** The level overlay's content; [token] changes on every update so the hide timer restarts. */
data class LevelFeedback(val side: SwipeSide, val level: Float, val token: Int)

/** Pure rules for the brightness/volume swipe. */
object SwipePolicy {
    /** A swipe over this fraction of the screen height goes from 0 % to 100 %. */
    const val FULL_SWIPE_FRACTION = 0.6f

    /** The swipe counts as vertical once it moved this many times further up/down than sideways. */
    const val VERTICAL_RATIO = 1.5f

    fun side(x: Float, width: Float): SwipeSide = if (x < width / 2f) SwipeSide.BRIGHTNESS else SwipeSide.VOLUME

    /** Swipes starting this close to the top or bottom edge belong to the system (status bar, home gesture). */
    fun startsInEdge(y: Float, height: Float, edgePx: Float): Boolean = y < edgePx || y > height - edgePx

    fun isVertical(dx: Float, dy: Float, slop: Float): Boolean = abs(dy) > slop && abs(dy) > abs(dx) * VERTICAL_RATIO

    fun isHorizontal(dx: Float, dy: Float, slop: Float): Boolean = abs(dx) > slop && abs(dx) >= abs(dy)

    /** Dragging up (negative [dy]) raises the level. */
    fun level(start: Float, dy: Float, height: Float): Float {
        if (height <= 0f) return start.coerceIn(0f, 1f)
        return (start - dy / (height * FULL_SWIPE_FRACTION)).coerceIn(0f, 1f)
    }

    fun percent(level: Float): Int = (level.coerceIn(0f, 1f) * 100).roundToInt()

    /** The lowest window brightness: 0 can turn some panels fully off. */
    const val MIN_BRIGHTNESS = 0.01f
}

/** Reads and writes the media volume and this window's brightness. */
class DeviceLevels(context: Context) {
    private val activity = context.findHostActivity()
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val resolver = context.applicationContext.contentResolver

    fun read(side: SwipeSide): Float = when (side) {
        SwipeSide.VOLUME -> {
            val max = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 0
            if (max <= 0) 0f else audio!!.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max
        }
        SwipeSide.BRIGHTNESS -> {
            val own = activity?.window?.attributes?.screenBrightness ?: -1f
            if (own >= 0f) own else systemBrightness()
        }
    }

    fun write(side: SwipeSide, level: Float) {
        when (side) {
            SwipeSide.VOLUME -> {
                val am = audio ?: return
                val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                if (max <= 0) return
                val index = (level * max).roundToInt().coerceIn(0, max)
                // No flags: the system volume panel stays hidden, the overlay shows the level instead.
                if (index != am.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                    runCatching { am.setStreamVolume(AudioManager.STREAM_MUSIC, index, 0) }
                }
            }
            SwipeSide.BRIGHTNESS -> {
                val window = activity?.window ?: return
                val attrs = window.attributes
                attrs.screenBrightness = level.coerceIn(SwipePolicy.MIN_BRIGHTNESS, 1f)
                window.attributes = attrs
            }
        }
    }

    /** Hands brightness back to the phone's own setting. */
    fun resetBrightness() {
        val window = activity?.window ?: return
        val attrs = window.attributes
        if (attrs.screenBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) return
        attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = attrs
    }

    // Most phones use 0-255; some report more. Only the starting point of the first swipe depends on it.
    private fun systemBrightness(): Float = runCatching {
        Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
    }.getOrDefault(0.5f).coerceIn(0f, 1f)
}

/**
 * Vertical swipes: brightness on the left half, volume on the right. Taps, double taps and sideways drags are left
 * alone (a drag only becomes a swipe once it is clearly vertical), and swipes starting at the top or bottom edge
 * are left to the system.
 */
suspend fun PointerInputScope.detectLevelSwipes(
    levels: DeviceLevels,
    edgePx: Float,
    onLevel: (SwipeSide, Float) -> Unit,
    onEnd: () -> Unit
) {
    val slop = viewConfiguration.touchSlop
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val height = size.height.toFloat()
        if (SwipePolicy.startsInEdge(down.position.y, height, edgePx)) return@awaitEachGesture
        val side = SwipePolicy.side(down.position.x, size.width.toFloat())
        var dx = 0f
        var dy = 0f
        var active = false
        var start = 0f
        var swipeDy = 0f
        while (true) {
            val event = awaitPointerEvent()
            if (event.changes.count { it.pressed } > 1) break // a second finger: not a swipe
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            if (!change.pressed) break
            val delta = change.positionChange()
            if (!active) {
                if (change.isConsumed) break // someone else (the seek bar) took it
                dx += delta.x
                dy += delta.y
                if (SwipePolicy.isHorizontal(dx, dy, slop)) break
                if (!SwipePolicy.isVertical(dx, dy, slop)) continue
                active = true
                start = levels.read(side)
            } else {
                swipeDy += delta.y
            }
            change.consume()
            val level = SwipePolicy.level(start, swipeDy, height)
            levels.write(side, level)
            onLevel(side, level)
        }
        if (active) onEnd()
    }
}

/** "☀ ▬▬▬▭▭ 60%" in a dark pill. */
@Composable
fun LevelIndicator(feedback: LevelFeedback, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Background.copy(alpha = 0.75f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Canvas(modifier = Modifier.size(20.dp)) {
            val u = size.minDimension
            when (feedback.side) {
                SwipeSide.BRIGHTNESS -> {
                    drawCircle(Parchment, radius = u * 0.2f)
                    for (i in 0 until 8) {
                        val a = Math.toRadians(i * 45.0)
                        val c = center
                        drawLine(
                            Parchment,
                            Offset(c.x + (u * 0.32f * cos(a)).toFloat(), c.y + (u * 0.32f * sin(a)).toFloat()),
                            Offset(c.x + (u * 0.46f * cos(a)).toFloat(), c.y + (u * 0.46f * sin(a)).toFloat()),
                            strokeWidth = u * 0.08f
                        )
                    }
                }
                SwipeSide.VOLUME -> {
                    val body = Path().apply {
                        moveTo(u * 0.08f, u * 0.36f)
                        lineTo(u * 0.28f, u * 0.36f)
                        lineTo(u * 0.52f, u * 0.14f)
                        lineTo(u * 0.52f, u * 0.86f)
                        lineTo(u * 0.28f, u * 0.64f)
                        lineTo(u * 0.08f, u * 0.64f)
                        close()
                    }
                    drawPath(body, Parchment)
                    if (feedback.level > 0f) {
                        drawArc(
                            Parchment, startAngle = -45f, sweepAngle = 90f, useCenter = false,
                            topLeft = Offset(u * 0.36f, u * 0.3f), size = androidx.compose.ui.geometry.Size(u * 0.4f, u * 0.4f),
                            style = Stroke(width = u * 0.08f)
                        )
                    }
                    if (feedback.level > 0.5f) {
                        drawArc(
                            Parchment, startAngle = -45f, sweepAngle = 90f, useCenter = false,
                            topLeft = Offset(u * 0.28f, u * 0.14f), size = androidx.compose.ui.geometry.Size(u * 0.72f, u * 0.72f),
                            style = Stroke(width = u * 0.08f)
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .width(120.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.25f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(feedback.level.coerceIn(0f, 1f))
                    .background(Gold)
            )
        }
        Text(
            text = "${SwipePolicy.percent(feedback.level)}%",
            color = Parchment,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.width(40.dp)
        )
    }
}

internal fun Context.findHostActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
