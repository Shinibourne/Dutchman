package com.shinibourne.dutchman.data.logs

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Process
import com.shinibourne.dutchman.BuildConfig
import com.shinibourne.dutchman.data.debrid.DebridKeyCipher
import com.shinibourne.dutchman.data.settings.SettingsStore
import kotlinx.coroutines.flow.first
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The last crash and this process's recent logcat, redacted, written to a file the viewer picks. Blocking: call off the main thread. */
object LogExport {
    private const val MAX_LINES = 5_000

    fun fileName(now: Long): String = "dutchman-log-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))}.txt"

    suspend fun write(context: Context, uri: Uri) {
        val debridKey = SettingsStore.get(context).debridConfig.first().key?.let(DebridKeyCipher::decrypt)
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
        val output = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open the file")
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
