package com.shinibourne.dutchman.data.logs

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import com.shinibourne.dutchman.BuildConfig
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the last crash for "Export logs", because a new run can't read the log of the one that crashed. Nothing is
 * sent anywhere: the report stays in the app's private storage until the viewer exports it.
 */
object CrashReports {
    private const val FILE = "last_crash.txt"
    private const val MAX_CHARS = 60_000
    private const val MAX_EXITS = 5
    private const val MAX_TRACE_LINES = 150

    /** Saves the crash, then lets Android handle it as usual. */
    fun install(context: Context) {
        val file = File(context.filesDir, FILE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file.writeText(report(thread.name, error, System.currentTimeMillis(), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"))
            } catch (_: Throwable) {
                // The process is already going down.
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun report(thread: String, error: Throwable, now: Long, version: String): String {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it, true)) }.toString()
        return "${time(now)}, version $version, thread $thread\n$trace".take(MAX_CHARS)
    }

    /** The saved crash, then why Android says the app last stopped (native crashes and freezes leave no Java trace). */
    fun lines(context: Context): List<String> = buildList {
        val saved = runCatching { File(context.filesDir, FILE).takeIf { it.exists() }?.readLines() }.getOrNull()
        add("--- Last crash ---")
        addAll(saved ?: listOf("None saved."))
        add("")
        if (Build.VERSION.SDK_INT >= 30) {
            add("--- Last times the app stopped ---")
            addAll(runCatching { exits(context) }.getOrElse { listOf("Not available.") }.ifEmpty { listOf("None.") })
            add("")
        }
    }

    @RequiresApi(30)
    private fun exits(context: Context): List<String> {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        var traced = false
        return manager.getHistoricalProcessExitReasons(null, 0, MAX_EXITS).flatMap { exit ->
            val head = "${time(exit.timestamp)}  ${reason(exit.reason)}  ${exit.description.orEmpty()}".trimEnd()
            // Only a freeze's trace is text; one is enough.
            val trace = if (exit.reason == ApplicationExitInfo.REASON_ANR && !traced) {
                traced = true
                runCatching {
                    exit.traceInputStream?.bufferedReader()?.useLines { it.take(MAX_TRACE_LINES).toList() }
                }.getOrNull().orEmpty()
            } else {
                emptyList()
            }
            listOf(head) + trace
        }
    }

    @RequiresApi(30)
    private fun reason(code: Int): String = when (code) {
        ApplicationExitInfo.REASON_CRASH -> "crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_ANR -> "not responding"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "low memory"
        ApplicationExitInfo.REASON_SIGNALED -> "killed by a signal"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too many resources"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the user"
        ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
        else -> "other ($code)"
    }

    private fun time(ms: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(ms))
}
