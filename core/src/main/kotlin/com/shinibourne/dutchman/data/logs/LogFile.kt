package com.shinibourne.dutchman.data.logs

import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "Export logs" in Settings. Each app collects its own logs, with keys and links removed. */
object LogFile {
    /** Blocking: call off the main thread. */
    @Volatile
    lateinit var write: suspend (OutputStream) -> Unit

    fun name(now: Long): String = "dutchman-log-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))}.txt"
}
