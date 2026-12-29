package com.shinibourne.dutchman.data.logs

import com.shinibourne.dutchman.data.AppStores
import android.content.Context
import android.os.Build
import android.os.Process
import com.shinibourne.dutchman.BuildConfig
import com.shinibourne.dutchman.data.debrid.DebridKeyCipher
import kotlinx.coroutines.flow.first
import java.io.OutputStream

/** The last crash and this process's recent logcat, redacted, written to a file the viewer picks. Blocking: call off the main thread. */
object LogExport {
    private const val MAX_LINES = 5_000

    suspend fun write(context: Context, output: OutputStream) {
        val debridKey = AppStores.settings.debridConfig.first().key?.let(DebridKeyCipher::decrypt)
        val secrets = listOfNotNull(BuildConfig.TMDB_API_KEY, debridKey)
        val lines = ArrayDeque<String>()
        val logcat = ProcessBuilder("logcat", "-d", "-v", "threadtime", "--pid=${Process.myPid()}")
            .redirectErrorStream(true)
            .start()
        try {
            logcat.inputStream.bufferedReader().forEachLine {
                lines.addLast(it)
                if (lines.size > MAX_LINES) lines.removeFirst()
            }
        } finally {
            logcat.destroy()
        }
        output.bufferedWriter().use { out ->
            out.appendLine("Dutchman ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            out.appendLine("Commit ${BuildConfig.GIT_SHA}")
            out.appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            out.appendLine("${Build.MANUFACTURER} ${Build.MODEL}")
            out.appendLine()
            CrashReports.lines(context).forEach { out.appendLine(LogRedactor.redact(it, secrets)) }
            out.appendLine("--- This run ---")
            lines.forEach { out.appendLine(LogRedactor.redact(it, secrets)) }
        }
    }
}
