package com.shinibourne.dutchman.desktop

import com.shinibourne.dutchman.data.logs.AppLog
import com.sun.jna.NativeLibrary
import uk.co.caprica.vlcj.binding.support.runtime.RuntimeUtil
import uk.co.caprica.vlcj.factory.MediaPlayerFactory
import uk.co.caprica.vlcj.factory.discovery.NativeDiscovery
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** The one VLC of this process: ours, shipped with the app. */
internal object Vlc {
    /** Every call into VLC goes through here, in order: some of them wait, and none may come from VLC's own threads. */
    private val thread: ScheduledExecutorService =
        Executors.newSingleThreadScheduledExecutor { Thread(it, "vlc").apply { isDaemon = true } }

    val factory: MediaPlayerFactory by lazy {
        val dir = System.getProperty("compose.application.resources.dir")?.let { File(it, "vlc") }?.takeIf { it.isDirectory }
        if (dir != null) NativeLibrary.addSearchPath(RuntimeUtil.getLibVlcLibraryName(), dir.path)
        // Decoding on the processor: the pictures end up in memory anyway, and subtitles always get drawn.
        val factory = MediaPlayerFactory(
            if (dir != null) null else NativeDiscovery(),
            listOf("--no-video-title-show", "--no-xlib", "--quiet", "--avcodec-hw=none")
        )
        AppLog.i("Vlc", "VLC ${factory.application().version()} ${if (dir != null) "from the app" else "from the system"}")
        factory
    }

    fun run(work: () -> Unit) = thread.execute { guarded(work) }

    fun later(ms: Long, work: () -> Unit) {
        thread.schedule({ guarded(work) }, ms, TimeUnit.MILLISECONDS)
    }

    private fun guarded(work: () -> Unit) {
        try {
            work()
        } catch (e: Throwable) {
            AppLog.e("Vlc", "Call failed", e)
        }
    }
}
