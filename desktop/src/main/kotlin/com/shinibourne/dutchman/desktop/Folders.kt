package com.shinibourne.dutchman.desktop

import java.io.File

internal val onWindows = System.getProperty("os.name").startsWith("Windows")

/** Where the app keeps its files, by each system's own custom. */
internal object Folders {
    /** The stash, history, settings: must stay. */
    val data: File by lazy {
        folder(if (onWindows) env("APPDATA")?.resolve("Dutchman") else env("XDG_DATA_HOME")?.resolve("dutchman"), ".local/share/dutchman")
    }

    /** Posters and what is being streamed: may go at any time. */
    val cache: File by lazy {
        folder(if (onWindows) env("LOCALAPPDATA")?.resolve("Dutchman/cache") else env("XDG_CACHE_HOME")?.resolve("dutchman"), ".cache/dutchman")
    }

    private fun env(name: String): File? = System.getenv(name)?.takeIf { it.isNotBlank() }?.let(::File)

    private fun folder(own: File?, fallback: String): File =
        (own ?: File(System.getProperty("user.home"), fallback)).apply { mkdirs() }
}
