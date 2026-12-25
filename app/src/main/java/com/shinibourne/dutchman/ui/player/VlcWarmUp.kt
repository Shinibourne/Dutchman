package com.shinibourne.dutchman.ui.player

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.shinibourne.dutchman.data.sys.FdStats
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import java.io.File

/**
 * Plays a tiny ASS-subtitled clip with no surface and no sound while the torrent buffers, so LibVLC and libass
 * (font scan) are initialised before the real player opens. Runs at most once per process and never blocks.
 *
 * LibVLC has no "subtitle rendered" event. libass loads its fonts when the subtitle decoder opens, before the clip
 * is demuxed, so reaching the end of the clip is used as the done signal.
 */
object VlcWarmUp {
    private const val TAG = "VlcWarmUp"
    private const val ASSET = "warmup.mkv"
    private const val TIMEOUT_MS = 25_000L

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private var requested = false
    private var finished = false
    private var player: MediaPlayer? = null
    private var startedAtMs = 0L

    fun start(context: Context) {
        val app = context.applicationContext
        synchronized(this) {
            if (requested) {
                Log.i(TAG, "VLC warm-up skipped (already done this process)")
                return
            }
            requested = true
        }
        // Optional work: with many descriptors open, LibVLC's select() could abort the app (FD_SETSIZE 1024).
        val fds = FdStats.count()
        if (fds > FdStats.VLC_SAFE_LIMIT) {
            Log.w(TAG, "VLC warm-up skipped (${FdStats.summary()})")
            synchronized(this) { requested = false }
            return
        }
        Thread({ run(app) }, "vlc-warmup").start()
    }

    /** The real player takes over: cancels a running warm-up. [rendersAss] makes a later warm-up pointless. */
    fun onPlayerStarting(rendersAss: Boolean) {
        val running = synchronized(this) {
            val active = requested && !finished
            if (rendersAss) requested = true
            if (active) finished = true
            active
        }
        if (running) {
            Log.i(TAG, "VLC warm-up cancelled")
            releasePlayer()
        }
    }

    private fun run(context: Context) {
        try {
            startedAtMs = SystemClock.elapsedRealtime()
            val clip = File(context.cacheDir, ASSET)
            context.assets.open(ASSET).use { input -> clip.outputStream().use(input::copyTo) }
            val vlc = VlcRuntime.get(context) ?: return finish("VLC warm-up skipped (LibVLC unavailable)")
            synchronized(this) {
                if (finished) return
                val warm = MediaPlayer(vlc)
                player = warm
                warm.setEventListener(MediaPlayer.EventListener { event ->
                    when (event.type) {
                        MediaPlayer.Event.EndReached ->
                            finish("VLC warm-up done in ${SystemClock.elapsedRealtime() - startedAtMs} ms")
                        MediaPlayer.Event.EncounteredError -> finish("VLC warm-up skipped (playback error)")
                    }
                })
                val media = Media(vlc, Uri.fromFile(clip))
                media.addOption(":no-audio")
                warm.setMedia(media)
                media.release()
                warm.setVolume(0)
                warm.play()
            }
            mainHandler.postDelayed({ finish("VLC warm-up cancelled (timed out after $TIMEOUT_MS ms)") }, TIMEOUT_MS)
        } catch (t: Throwable) {
            finish("VLC warm-up skipped (${t.message})")
        }
    }

    private fun finish(message: String) {
        synchronized(this) {
            if (finished) return
            finished = true
        }
        Log.i(TAG, message)
        releasePlayer()
    }

    private fun releasePlayer() {
        val warm = synchronized(this) { player.also { player = null } } ?: return
        warm.setEventListener(null)
        // stop() can block while the subtitle decoder is still scanning fonts.
        Thread {
            try {
                warm.stop()
                warm.release()
            } catch (_: Throwable) {
            }
        }.start()
    }
}
