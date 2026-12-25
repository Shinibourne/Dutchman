package com.shinibourne.dutchman.data.sys

import java.io.File

/**
 * Open file descriptors of this process. LibVLC uses select(), which aborts the whole app when it meets a descriptor
 * numbered 1024 or higher ("FORTIFY: FD_SET ... >= FD_SETSIZE"), so the app must stay well below that.
 */
object FdStats {
    /** Above this, VLC is not started for optional work (warm-up). */
    const val VLC_SAFE_LIMIT = 800

    fun count(): Int = File("/proc/self/fd").list()?.size ?: -1

    /** "fds=412 (sockets=310 files=60 pipes=12 other=30)" for logs; never throws. */
    fun summary(): String = runCatching {
        val entries = File("/proc/self/fd").listFiles().orEmpty()
        var sockets = 0
        var files = 0
        var pipes = 0
        var other = 0
        for (fd in entries) {
            val target = runCatching { android.system.Os.readlink(fd.path) }.getOrDefault("")
            when {
                target.startsWith("socket:") -> sockets++
                target.startsWith("pipe:") -> pipes++
                target.startsWith("/") -> files++
                else -> other++
            }
        }
        "fds=${entries.size} (sockets=$sockets files=$files pipes=$pipes other=$other)"
    }.getOrDefault("fds=?")
}
