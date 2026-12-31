package com.shinibourne.dutchman.desktop

import com.shinibourne.dutchman.data.logs.AppLog
import com.sun.jna.Function
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import kotlin.concurrent.thread

/**
 * Ends the process without asking anything in it: on an ordinary exit every library cleans up after itself, and one
 * that waits for something keeps an app without a window running, which then can't be opened again.
 */
internal object Ending {
    fun now() {
        System.out.flush()
        runCatching {
            if (onWindows) {
                // -1 stands for this process.
                Function.getFunction("kernel32", "TerminateProcess").invokeInt(arrayOf(Pointer.createConstant(-1L), 0))
            } else {
                NativeLibrary.getProcess().getFunction("_exit").invokeVoid(arrayOf(0))
            }
        }
        Runtime.getRuntime().halt(0)
    }

    /** Ends it after [millis] if it hasn't ended by then, and logs what every thread was doing. */
    fun within(millis: Long) {
        thread(isDaemon = true, name = "ending") {
            Thread.sleep(millis)
            runCatching {
                val threads = Thread.getAllStackTraces().entries.joinToString("\n") { (thread, stack) ->
                    "${thread.name} (${thread.state})" + stack.take(25).joinToString("") { "\n    at $it" }
                }
                AppLog.w("Ending", "Did not close by itself\n$threads")
            }
            now()
        }
    }
}
