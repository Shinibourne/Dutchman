package com.shinibourne.dutchman.ui.player

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.content.ContextCompat
import androidx.core.util.Consumer
import com.shinibourne.dutchman.R
import com.shinibourne.dutchman.data.logs.AppLog

private const val TAG = "Pip"
private const val ACTION = "com.shinibourne.dutchman.PIP"
private const val EXTRA_BUTTON = "button"

/** The shapes Android allows for the small window, a little inside its limits of 1:2.39 and 2.39:1. */
object PipShape {
    private const val WIDEST = 2.38f
    const val DEFAULT = 16f / 9f

    fun of(videoRatio: Float?): Float =
        videoRatio?.takeIf { it.isFinite() && it > 0f }?.coerceIn(1f / WIDEST, WIDEST) ?: DEFAULT
}

private enum class PipButton(val label: String, val icon: Int) {
    BACK("Back 10 seconds", R.drawable.ic_pip_back),
    PLAY("Play", R.drawable.ic_pip_play),
    PAUSE("Pause", R.drawable.ic_pip_pause),
    FORWARD("Forward 10 seconds", R.drawable.ic_pip_forward)
}

fun Context.findComponentActivity(): ComponentActivity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is ComponentActivity) return current
        current = current.baseContext
    }
    return null
}

/** Whether this device has the small floating window at all. */
fun Context.hasPip(): Boolean =
    Build.VERSION.SDK_INT >= 26 && packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

/** True while the app is shown in the small floating window. */
@Composable
fun rememberInPip(): Boolean {
    val activity = LocalContext.current.findComponentActivity() ?: return false
    var inPip by remember(activity) { mutableStateOf(activity.isInPictureInPictureMode) }
    DisposableEffect(activity) {
        val listener = Consumer<PictureInPictureModeChangedInfo> {
            inPip = it.isInPictureInPictureMode
            AppLog.i(TAG, if (inPip) "Small window" else "Back from the small window")
        }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    return inPip
}

/**
 * Leaving the app while a video plays carries on in the small window, with buttons for 10 s back, play/pause and 10 s
 * on. Returns what opens that window by hand, or null where there is none.
 */
@Composable
fun pipWindow(
    backend: PlaybackBackend,
    /** There is a video to show: no question, error or TV in the way. */
    ready: Boolean
): (() -> Unit)? {
    val context = LocalContext.current
    val activity = context.findComponentActivity() ?: return null
    if (Build.VERSION.SDK_INT < 26 || !remember(context) { context.hasPip() }) return null
    return pipWindow26(activity, backend, ready)
}

@RequiresApi(26)
@Composable
private fun pipWindow26(activity: ComponentActivity, backend: PlaybackBackend, ready: Boolean): (() -> Unit)? {
    val playing by backend.isPlaying.collectAsState()
    val buffering by backend.bufferingState.collectAsState()
    val duration by backend.duration.collectAsState()
    val isReady by rememberUpdatedState(ready)

    // A video that waits for data is one that plays.
    fun going() = backend.isPlaying.value ||
        (backend.playRequested && backend.bufferingState.value == BufferingState.BUFFERING)

    fun refresh() {
        try {
            activity.setPictureInPictureParams(params(activity, backend.videoRatio, going(), isReady))
        } catch (e: IllegalStateException) {
            AppLog.w(TAG, "Not possible here: ${e.message}")
        }
    }

    fun enter(byHand: Boolean) {
        val entered = try {
            activity.enterPictureInPictureMode(params(activity, backend.videoRatio, going(), isReady))
        } catch (e: IllegalStateException) {
            AppLog.w(TAG, "Did not open: ${e.message}")
            false
        }
        if (!entered && byHand) {
            Toast.makeText(activity, "Picture-in-picture is turned off for Dutchman in Android's settings", Toast.LENGTH_LONG).show()
        }
    }

    LaunchedEffect(backend, ready, playing, buffering, duration > 0) { refresh() }

    DisposableEffect(activity, backend) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (PipButton.entries.getOrNull(intent.getIntExtra(EXTRA_BUTTON, -1))) {
                    PipButton.BACK -> skip(-TapZones.SKIP_MS)
                    PipButton.FORWARD -> skip(TapZones.SKIP_MS)
                    PipButton.PLAY -> backend.play()
                    PipButton.PAUSE -> backend.pause()
                    null -> return
                }
                refresh()
            }

            private fun skip(ms: Long) =
                backend.seekTo(TapZones.target(backend.position.value, ms, backend.duration.value))
        }
        ContextCompat.registerReceiver(activity, receiver, IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED)
        // From Android 12 the system opens the window by itself (see params).
        val leaving = Runnable { if (Build.VERSION.SDK_INT < 31 && isReady && going()) enter(byHand = false) }
        activity.addOnUserLeaveHintListener(leaving)
        onDispose {
            activity.removeOnUserLeaveHintListener(leaving)
            activity.unregisterReceiver(receiver)
            // Other screens do not float.
            if (Build.VERSION.SDK_INT >= 31) runCatching {
                activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
            }
        }
    }
    return if (ready) ({ enter(byHand = true) }) else null
}

@RequiresApi(26)
private fun params(activity: ComponentActivity, videoRatio: Float?, going: Boolean, ready: Boolean): PictureInPictureParams {
    val ratio = PipShape.of(videoRatio)
    val buttons = listOf(PipButton.BACK, if (going) PipButton.PAUSE else PipButton.PLAY, PipButton.FORWARD)
    val builder = PictureInPictureParams.Builder()
        .setAspectRatio(Rational((ratio * 1000).toInt(), 1000))
        .setActions(buttons.map { action(activity, it) })
    // Where the picture is now, so that it shrinks from there.
    val view = activity.window.decorView
    if (!activity.isInPictureInPictureMode && view.width > 0 && view.height > 0) {
        val width = minOf(view.width.toFloat(), view.height * ratio).toInt()
        val height = minOf(view.height.toFloat(), view.width / ratio).toInt()
        val left = (view.width - width) / 2
        val top = (view.height - height) / 2
        builder.setSourceRectHint(Rect(left, top, left + width, top + height))
    }
    if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(ready && going)
    return builder.build()
}

@RequiresApi(26)
private fun action(context: Context, button: PipButton) = RemoteAction(
    Icon.createWithResource(context, button.icon), button.label, button.label,
    PendingIntent.getBroadcast(
        context, 200 + button.ordinal,
        Intent(ACTION).setPackage(context.packageName).putExtra(EXTRA_BUTTON, button.ordinal),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
)
