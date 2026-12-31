package com.shinibourne.dutchman.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import com.shinibourne.dutchman.data.logs.AppLog
import com.sun.jna.Function
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.Dimension
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.Window
import java.io.File
import java.io.IOException
import java.util.Properties
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** What the player needs from the window it is in. */
internal class PcWindow(private val state: WindowState, private val scope: CoroutineScope) {
    /** The window itself; set once it is there. */
    var frame: Window? = null
        set(value) {
            field = value
            value?.minimumSize = SMALLEST
        }

    /** Sees every key first; true when it used it. */
    var keys: ((KeyEvent) -> Boolean)? = null

    /** Saves what would be lost when the window closes. */
    var beforeClosing: (() -> Unit)? = null

    private var before = WindowPlacement.Floating

    var fullScreen: Boolean
        get() = state.placement == WindowPlacement.Fullscreen
        set(on) {
            if (on == fullScreen) return
            if (on) before = state.placement
            state.placement = if (on) WindowPlacement.Fullscreen else before
        }

    /** Picture-in-picture: the window is small, in the corner, and stays above the others. */
    var mini by mutableStateOf(false)
        private set
    private var change: Job? = null
    private var bigPlacement = WindowPlacement.Floating
    private var bigSize: DpSize? = null
    private var bigPosition: WindowPosition? = null

    /** [ratio]: width of the picture for a height of 1. */
    fun shrink(ratio: Float) {
        if (mini) return
        mini = true
        inTurn {
            bigPlacement = state.placement
            if (state.placement != WindowPlacement.Floating) {
                state.placement = WindowPlacement.Floating
                delay(SETTLE_MS) // the desktop gives it its old size back first
            }
            bigSize = state.size
            bigPosition = state.position
            val frame = frame ?: return@inTurn
            frame.minimumSize = SMALLEST_MINI
            val edges = frame.insets
            val screen = frame.graphicsConfiguration
            val taken = Toolkit.getDefaultToolkit().getScreenInsets(screen)
            val place = MiniPlace.of(
                Rectangle(
                    screen.bounds.x + taken.left, screen.bounds.y + taken.top,
                    screen.bounds.width - taken.left - taken.right, screen.bounds.height - taken.top - taken.bottom
                ),
                ratio, edges.left + edges.right, edges.top + edges.bottom
            )
            state.size = DpSize(place.width.dp, place.height.dp)
            state.position = WindowPosition(place.x.dp, place.y.dp)
            AppLog.i("PcWindow", "Small window: ${place.width}x${place.height} at ${place.x},${place.y}, was $bigPlacement $bigSize")
        }
    }

    /** Back to how it was; not to full screen when there is no video any more. */
    fun grow(stillPlaying: Boolean = true) {
        if (!mini) return
        mini = false
        inTurn {
            bigSize?.let { state.size = it }
            bigPosition?.let { state.position = it }
            delay(SETTLE_MS)
            // Only now: on a window that is still small it would be a resize of its own, which wins.
            frame?.minimumSize = SMALLEST
            val placement = if (bigPlacement == WindowPlacement.Fullscreen && !stillPlaying) before else bigPlacement
            if (placement != WindowPlacement.Floating) state.placement = placement
        }
    }

    private fun inTurn(work: suspend () -> Unit) {
        val last = change
        change = scope.launch {
            last?.join()
            work()
        }
    }

    private companion object {
        const val SETTLE_MS = 300L
        val SMALLEST = Dimension(480, 480)
        val SMALLEST_MINI = Dimension(240, 160)
    }
}

/** Where the small window goes: the bottom right corner of the free part of the screen. */
internal object MiniPlace {
    private const val AREA = 480 * 270
    private const val MARGIN = 24

    /** [across] and [down]: what the window's own frame takes. */
    fun of(free: Rectangle, ratio: Float, across: Int, down: Int): Rectangle {
        val shape = ratio.takeIf { it.isFinite() }?.coerceIn(0.5f, 2.4f) ?: (16f / 9f)
        val width = sqrt(AREA * shape).roundToInt()
        val height = (width / shape).roundToInt()
        val outerWidth = minOf(width + across, free.width)
        val outerHeight = minOf(height + down, free.height)
        return Rectangle(
            maxOf(free.x, free.x + free.width - outerWidth - MARGIN),
            maxOf(free.y, free.y + free.height - outerHeight - MARGIN),
            outerWidth, outerHeight
        )
    }
}

/** Small things to remember that are not worth a place in Settings. */
internal object PcMemory {
    private val file = File(Folders.data, "window.properties")
    private val saved = Properties().apply { runCatching { file.inputStream().use(::load) } }

    /** 0 to 100. */
    var volume: Int
        get() = saved.getProperty("volume")?.toIntOrNull()?.coerceIn(0, 100) ?: 100
        set(value) {
            saved.setProperty("volume", value.toString())
            runCatching { file.outputStream().use { saved.store(it, null) } }
        }
}

/** Keeps the screen on while a video plays. */
internal object ScreenAwake {
    private var helper: Process? = null
    private var on = false

    fun set(wanted: Boolean) = Vlc.run { // Windows ties it to a thread that lives on
        if (wanted == on) return@run
        on = wanted
        if (onWindows) windows(wanted) else linux(wanted)
    }

    private fun windows(wanted: Boolean) {
        val flags = CONTINUOUS or if (wanted) SYSTEM_REQUIRED or DISPLAY_REQUIRED else 0
        Function.getFunction("kernel32", "SetThreadExecutionState").invokeInt(arrayOf(flags))
    }

    /** The desktop allows sleep again when the helper ends, which it also does when this app is gone. */
    private fun linux(wanted: Boolean) {
        helper?.destroy()
        helper = null
        if (!wanted) return
        val wait = listOf("tail", "--pid=${ProcessHandle.current().pid()}", "-f", "/dev/null")
        for (command in listOf(
            listOf("kde-inhibit", "--power", "--screenSaver") + wait,
            listOf("gnome-session-inhibit", "--inhibit", "idle", "--reason", "Playing a video") + wait,
            listOf("systemd-inhibit", "--what=idle:sleep", "--who=Dutchman", "--why=Playing a video") + wait
        )) {
            try {
                val started = program(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                // Ends at once when there is no such desktop.
                if (started.waitFor(300, java.util.concurrent.TimeUnit.MILLISECONDS)) continue
                helper = started
                return
            } catch (_: IOException) {
                // Not installed: the next one.
            }
        }
        AppLog.w("ScreenAwake", "Nothing here keeps the screen on")
    }

    private const val CONTINUOUS = 0x80000000.toInt()
    private const val SYSTEM_REQUIRED = 1
    private const val DISPLAY_REQUIRED = 2
}
