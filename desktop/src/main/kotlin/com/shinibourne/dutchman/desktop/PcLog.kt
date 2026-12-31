package com.shinibourne.dutchman.desktop

import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.data.logs.LogRedactor
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.io.PrintStream
import java.time.LocalDateTime

/**
 * What the app did, in a file: Windows shows nothing when a program without a terminal fails. The run before is kept
 * too, with the report Java leaves when a library takes the whole app down. Keys and links are never written.
 */
internal object PcLog {
    private const val MAX_BYTES = 3_000_000
    private const val STARTED = "process "

    val folder = File(Folders.data, "logs").apply { mkdirs() }
    private val now = File(folder, "dutchman.log")
    private val before = File(folder, "dutchman-previous.log")

    /** Exact values to leave out. */
    @Volatile
    private var secrets: Set<String> = emptySet()

    @Synchronized
    fun hide(secret: String) {
        secrets = secrets + secret
    }

    /** Call once, when no other copy of the app runs. */
    fun start(vararg header: String) {
        if (now.exists()) {
            before.delete()
            now.renameTo(before)
            addJavaReport()
        }
        now.writeText("${LocalDateTime.now()} $STARTED${ProcessHandle.current().pid()}\n")
        header.forEach(::line)
        // The drawing library and Java itself complain here.
        System.setErr(PrintStream(Copy(System.err), true))
        Thread.setDefaultUncaughtExceptionHandler { thread, error -> line("CRASH in ${thread.name}\n${error.stackTraceToString()}") }
    }

    fun add(level: AppLog.Level, tag: String, message: String, error: Throwable?) {
        val text = "$level $tag: $message" + (error?.let { "\n" + it.stackTraceToString() } ?: "")
        println(redact(text))
        line(text)
    }

    /** Both runs, for "Export logs". */
    fun write(output: OutputStream) = output.bufferedWriter().use { out ->
        for ((name, file) in listOf("This run" to now, "The run before" to before)) {
            out.appendLine("--- $name ---")
            if (file.exists()) out.appendLine(file.readText())
        }
    }

    @Synchronized
    private fun line(text: String) {
        // A full disk must not take the app down.
        runCatching { if (now.length() < MAX_BYTES) now.appendText("${LocalDateTime.now()} ${redact(text)}\n") }
    }

    private fun redact(text: String) = text.lines().joinToString("\n") { LogRedactor.redact(it, secrets.toList()) }

    /** Java writes it where the app was started, or among the temporary files. */
    private fun addJavaReport() {
        runCatching {
            val pid = before.useLines { it.first() }.substringAfter(STARTED).trim()
            val report = listOf(File("").absoluteFile, File(System.getProperty("java.io.tmpdir")))
                .map { File(it, "hs_err_pid$pid.log") }.firstOrNull { it.isFile } ?: return
            // Later parts list the system's settings.
            val useful = report.useLines { lines -> lines.takeWhile { "S Y S T E M" !in it }.take(400).toList() }
            before.appendText("--- Java's report ---\n" + redact(useful.joinToString("\n")) + "\n")
        }
    }

    /** Passes everything on and logs it line by line. */
    private class Copy(private val to: PrintStream) : OutputStream() {
        private val current = ByteArrayOutputStream()

        @Synchronized
        override fun write(byte: Int) {
            to.write(byte)
            if (byte == '\n'.code) {
                line(current.toString(Charsets.UTF_8).trimEnd())
                current.reset()
            } else {
                current.write(byte)
            }
        }

        override fun flush() = to.flush()
    }
}
