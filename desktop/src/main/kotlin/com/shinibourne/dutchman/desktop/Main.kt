package com.shinibourne.dutchman.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.shinibourne.dutchman.data.settings.CacheStorage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.concurrent.thread
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toPainter
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.crossfade
import com.shinibourne.dutchman.AppConfig
import com.shinibourne.dutchman.data.AppStores
import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.data.logs.LogFile
import com.shinibourne.dutchman.data.settings.LiveSettings
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.ui.FileWindows
import com.shinibourne.dutchman.ui.image.ImageCacheConfig
import com.shinibourne.dutchman.ui.theme.DutchmanTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Path.Companion.toOkioPath
import java.awt.GraphicsEnvironment
import java.io.File
import java.io.RandomAccessFile
import java.util.Properties
import javax.imageio.ImageIO
import javax.swing.JOptionPane
import kotlin.system.exitProcess

/** The window is gone at once; what it was playing is still being written down. */
private const val SAVING_MS = 700L

/** By then a closed app is gone, whatever may be stuck. */
private const val ENDING_MS = 5_000L

private const val POSTER_MEMORY_BYTES = 192L * 1024 * 1024

/** Held for as long as the app runs: two at once would overwrite each other's stash. */
private val lock = RandomAccessFile(File(Folders.data, "running.lock"), "rw").channel

private object Bundled {
    fun open(path: String) = checkNotNull(javaClass.classLoader.getResourceAsStream(path)) { "$path is missing" }

    val build = Properties().apply { open("build.properties").use(::load) }
    val icon: Painter by lazy { open("dutchman.png").use(ImageIO::read).toPainter() }
}

/** An argument is a video file to play. */
fun main(args: Array<String>) {
    if (!onlyCopy()) {
        JOptionPane.showMessageDialog(null, "Dutchman is already open.", "Dutchman", JOptionPane.INFORMATION_MESSAGE)
        return
    }
    val system = listOf("os.name", "os.version", "os.arch", "java.version").joinToString(" ") { System.getProperty(it) }
    PcLog.start(system, "Screen scaling ${runCatching { screenScale() }.getOrNull()}")
    try {
        setUp()
    } catch (e: Throwable) {
        PcLog.add(AppLog.Level.ERROR, "Main", "Could not start", e)
        JOptionPane.showMessageDialog(
            null, "Dutchman could not start: $e\n\nThe log is in ${PcLog.folder}", "Dutchman", JOptionPane.ERROR_MESSAGE
        )
        exitProcess(1)
    }
    application(exitProcessOnExit = false) {
        val state = rememberWindowState(size = DpSize(1280.dp, 800.dp), position = WindowPosition.PlatformDefault)
        val scope = rememberCoroutineScope()
        val pcWindow = remember { PcWindow(state, scope) }
        var open by remember { mutableStateOf(true) }
        val back = remember { BackPress().apply { listen() } }
        Window(
            onCloseRequest = {
                open = false
                Ending.within(ENDING_MS)
                runCatching { pcWindow.beforeClosing?.invoke() }.onFailure { AppLog.e("Main", "Closing", it) }
                scope.launch {
                    TorrentEngine.stop()
                    delay(SAVING_MS)
                    exitApplication()
                }
            },
            visible = open,
            state = state,
            title = "Dutchman",
            icon = Bundled.icon,
            alwaysOnTop = pcWindow.mini,
            onPreviewKeyEvent = { pcWindow.keys?.invoke(it) == true },
            onKeyEvent = { it.type == KeyEventType.KeyDown && it.key == Key.Escape && back.press() }
        ) {
            remember { pcWindow.frame = window }
            CompositionLocalProvider(LocalUriHandler provides PcLinks) {
                DutchmanTheme { PcApp(back, pcWindow, args.firstOrNull()) }
            }
        }
    }
    Ending.now()
}

/** A copy that is just closing gets the time to finish. */
private fun onlyCopy(): Boolean {
    repeat(25) {
        if (runCatching { lock.tryLock() }.getOrNull() != null) return true
        Thread.sleep(ENDING_MS / 20)
    }
    return false
}

private fun screenScale(): Double =
    GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.defaultConfiguration.defaultTransform.scaleX

/** Everything the shared code needs, before any of it runs. */
private fun setUp() {
    System.getProperty("compose.application.resources.dir")?.let(::File)?.let { resources ->
        resources.resolve("torrent").listFiles()?.firstOrNull()?.let { System.setProperty("libtorrent4j.jni.path", it.path) }
        // Our copy, changed so that it can live beside the torrent library (see build.gradle.kts).
        resources.resolve("skiko").takeIf { it.isDirectory }?.let { System.setProperty("skiko.library.path", it.path) }
    }
    AppConfig.tmdbApiKey = Bundled.build.getProperty("tmdbApiKey")
    PcLog.hide(AppConfig.tmdbApiKey)
    AppLog.sink = PcLog::add
    AppConfig.phone = false
    AppConfig.version = Bundled.build.getProperty("version")
    AppConfig.versionCode = AppConfig.version.split(".").fold(0) { code, part -> code * 100 + part.toInt() }
    AppConfig.commit = Bundled.build.getProperty("commit")
    AppLog.i("Main", "Dutchman ${AppConfig.version} for PC, commit ${AppConfig.commit}")
    AppConfig.deviceName = (System.getenv("COMPUTERNAME") ?: runCatching { File("/etc/hostname").readText().trim() }.getOrNull())
        ?.takeIf { it.isNotBlank() } ?: "PC"
    AppConfig.buildType = Bundled.build.getProperty("buildType")
    AppConfig.abis = listOf(if (onWindows) "windows-x64" else "linux-x64")
    AppConfig.keyCipher = PcKeyCipher
    AppConfig.cacheDir = Folders.cache
    AppConfig.filesDir = Folders.data
    AppConfig.openAsset = Bundled::open
    AppStores.open = { name -> PreferenceDataStoreFactory.create { File(Folders.data, "$name.preferences_pb") } }
    AppStores.keywords = FileKeywordCache(File(Folders.data, "asia.properties"))
    LogFile.write = PcLog::write
    FileWindows.save = { name -> withContext(Dispatchers.IO) { FilePicker.save("Save as", name) } }
    FileWindows.open = { withContext(Dispatchers.IO) { FilePicker.open("Choose a file") } }
    SingletonImageLoader.setSafe { context ->
        ImageLoader.Builder(context)
            .crossfade(ImageCacheConfig.CROSSFADE_MS)
            .memoryCache { MemoryCache.Builder().maxSizeBytes(POSTER_MEMORY_BYTES).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(ImageCacheConfig.directory(Folders.cache).toOkioPath())
                    .maxSizeBytes(ImageCacheConfig.DISK_BYTES)
                    .build()
            }
            .build()
    }
    LiveSettings.start()
    // Left by a crash: nothing else is running yet.
    thread(name = "old-streams") { CacheStorage.clear(CacheStorage.torrentRoot(Folders.cache)) }
}
