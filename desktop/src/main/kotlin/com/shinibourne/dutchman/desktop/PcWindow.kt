package com.shinibourne.dutchman.desktop

import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowState
import com.shinibourne.dutchman.data.logs.AppLog
import com.sun.jna.Function
import java.io.File
import java.io.IOException
import java.util.Properties

/** What the player needs from the window it is in. */
internal class PcWindow(private val state: WindowState) {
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
