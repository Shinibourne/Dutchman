package com.shinibourne.dutchman.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.launch
import java.io.File

// What the shared screens need from the system. Android has a file with the same functions.

/** The size of the app's window. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun screenWidthDp(): Int = (LocalWindowInfo.current.containerSize.width / LocalDensity.current.density).toInt()

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun screenHeightDp(): Int = (LocalWindowInfo.current.containerSize.height / LocalDensity.current.density).toInt()

/** A PC is never turned. */
@Composable
fun screenOrientation(): Int = 0

@Composable
fun BackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    if (!enabled) return
    val latest by rememberUpdatedState(onBack)
    DisposableEffect(Unit) {
        val handler = { latest() }
        BackKey.add(handler)
        onDispose { BackKey.remove(handler) }
    }
}

/** What Escape and the mouse's back button do: the newest [BackHandler] on screen answers. */
object BackKey {
    private val handlers = mutableListOf<() -> Unit>()

    internal fun add(handler: () -> Unit) {
        handlers += handler
    }

    internal fun remove(handler: () -> Unit) {
        handlers -= handler
    }

    /** False when nothing on screen wants it. */
    fun press(): Boolean {
        val handler = handlers.lastOrNull() ?: return false
        handler()
        return true
    }
}

@Suppress("DEPRECATION") // its replacement needs a second copy of every icon
@Composable
fun iconPainter(icon: AppIcon): Painter = painterResource(
    when (icon) {
        AppIcon.WHEEL -> "drawable/ic_ship_wheel.xml"
        AppIcon.MOVIES -> "drawable/ic_nav_movie.xml"
        AppIcon.TV -> "drawable/ic_nav_tv.xml"
        AppIcon.ASIA -> "drawable/ic_nav_public.xml"
        AppIcon.EYE -> "drawable/ic_eye.xml"
        AppIcon.EYE_OFF -> "drawable/ic_eye_off.xml"
    }
)

/** The system's file windows. The PC app sets them; null means the viewer cancelled. */
object FileWindows {
    var save: suspend (name: String) -> File? = { null }
    var open: suspend () -> File? = { null }
}

/** Returns what opens "Save as" with a suggested name. */
@Composable
fun rememberFileSaver(mimeType: String, onPicked: (PickedFile) -> Unit): (name: String) -> Unit {
    val scope = rememberCoroutineScope()
    return { name -> scope.launch { FileWindows.save(name)?.let { onPicked(DiskFile(it)) } } }
}

/** Returns what opens the file picker, for any kind of file. */
@Composable
fun rememberFileOpener(onPicked: (PickedFile) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return { scope.launch { FileWindows.open()?.let { onPicked(DiskFile(it)) } } }
}

private class DiskFile(private val file: File) : PickedFile {
    override fun read() = file.inputStream()
    override fun write() = file.outputStream()
}
