package com.shinibourne.dutchman.ui.player

import android.content.Context
import android.system.Os
import android.util.Log
import org.videolan.libvlc.LibVLC
import java.io.File

/** The app-wide LibVLC instance, created on first use and kept for the life of the process. */
object VlcRuntime {
    private const val TAG = "VlcRuntime"
    private var instance: LibVLC? = null

    /** Null if LibVLC can't be created; the next call tries again. */
    @Synchronized
    fun get(context: Context): LibVLC? = instance ?: try {
        val app = context.applicationContext
        configureFontconfig(app) // must happen before libass initialises
        LibVLC(app, ArrayList<String>()).also { instance = it }
    } catch (t: Throwable) {
        Log.w(TAG, "LibVLC failed to initialise", t)
        null
    }

    /** Points fontconfig at the system fonts and a writable cache, so the font scan can be reused. */
    private fun configureFontconfig(context: Context) {
        try {
            val dir = File(context.filesDir, "fontconfig").apply { mkdirs() }
            val conf = File(dir, "fonts.conf")
            conf.writeText(fontsConf(dir.absolutePath))
            Os.setenv("FONTCONFIG_FILE", conf.absolutePath, true)
            Os.setenv("FONTCONFIG_PATH", dir.absolutePath, true)
            val cached = dir.listFiles().orEmpty().count { it.name.contains(".cache-") }
            // 0 on a second launch means the cache was not saved and the slow scan will repeat.
            Log.i(TAG, "fontconfig: $cached cache file(s) present at start")
        } catch (t: Throwable) {
            Log.w(TAG, "fontconfig setup failed", t)
        }
    }

    internal fun fontsConf(cacheDir: String): String {
        val escaped = cacheDir.replace("&", "&amp;").replace("<", "&lt;")
        return """<?xml version="1.0"?>
<!DOCTYPE fontconfig SYSTEM "fonts.dtd">
<fontconfig>
    <dir>/system/fonts</dir>
    <cachedir>$escaped</cachedir>
</fontconfig>
"""
    }
}
