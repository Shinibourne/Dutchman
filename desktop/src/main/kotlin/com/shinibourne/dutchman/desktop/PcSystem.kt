package com.shinibourne.dutchman.desktop

import androidx.compose.ui.platform.UriHandler
import com.shinibourne.dutchman.data.asia.KeywordCache
import com.shinibourne.dutchman.data.logs.AppLog
import java.awt.Desktop
import java.awt.EventQueue
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.io.IOException
import java.net.URI
import java.util.Properties

/** Starts another program. The libraries that come with this app are not for it. */
internal fun program(command: List<String>): ProcessBuilder =
    ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).apply { environment().remove("LD_LIBRARY_PATH") }

/**
 * The system's own file windows. On Linux Java's one draws nothing: Java brings its own freetype, which the desktop's
 * window can't use. So there it is a separate program: kdialog on KDE, zenity on GNOME.
 * Both block until the window is closed, so not for the main thread. Null when nothing was chosen.
 */
internal object FilePicker {
    private val home: String = System.getProperty("user.home")

    fun open(title: String): File? = pick(
        title, FileDialog.LOAD, null,
        listOf("kdialog", "--title", title, "--getopenfilename", home),
        listOf("zenity", "--file-selection", "--title=$title")
    )

    fun save(title: String, name: String): File? = pick(
        title, FileDialog.SAVE, name,
        listOf("kdialog", "--title", title, "--getsavefilename", "$home/$name"),
        listOf("zenity", "--file-selection", "--save", "--confirm-overwrite", "--title=$title", "--filename=$home/$name")
    )

    private fun pick(title: String, mode: Int, name: String?, vararg commands: List<String>): File? {
        if (!onWindows) {
            for (command in commands) {
                try {
                    val process = program(command).start()
                    val path = process.inputStream.bufferedReader().readText().trim()
                    process.waitFor()
                    return path.takeIf { it.isNotEmpty() }?.let(::File)
                } catch (_: IOException) {
                    // Not installed: the next one.
                }
            }
        }
        var chosen: File? = null
        EventQueue.invokeAndWait {
            chosen = FileDialog(null as Frame?, title, mode).apply {
                file = name
                isVisible = true
            }.files.firstOrNull()
        }
        return chosen
    }
}

/** Opens links in the browser. */
internal object PcLinks : UriHandler {
    override fun openUri(uri: String) {
        try {
            if (onWindows) Desktop.getDesktop().browse(URI(uri)) else program(listOf("xdg-open", uri)).start()
        } catch (e: Exception) {
            AppLog.w("PcLinks", "No browser opened", e)
        }
    }
}

/** One number that saves a request at every start. */
internal class FileKeywordCache(private val file: File) : KeywordCache {
    private val saved = Properties().apply { runCatching { file.inputStream().use(::load) } }

    override var tokusatsuId: Int?
        get() = saved.getProperty(KEY)?.toIntOrNull()
        set(value) {
            if (value == null) saved.remove(KEY) else saved.setProperty(KEY, value.toString())
            runCatching { file.outputStream().use { saved.store(it, null) } }
        }

    private companion object {
        const val KEY = "tokusatsu_keyword_id"
    }
}
