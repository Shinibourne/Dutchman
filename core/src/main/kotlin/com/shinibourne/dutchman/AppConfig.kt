package com.shinibourne.dutchman

import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import java.io.File
import java.io.InputStream

/** What the shared code needs to know about the app it runs in. Set once, before anything else starts. */
object AppConfig {
    @Volatile
    var tmdbApiKey: String = ""

    /** Logs whole network answers. */
    @Volatile
    var debug: Boolean = false

    /** "1.2.0"; the update check compares releases with it. */
    @Volatile
    var version: String = ""

    @Volatile
    var versionCode: Int = 0

    /** False on a PC: no mobile data, one player, nothing to cast to yet. */
    @Volatile
    var phone: Boolean = true

    /** "release" or "debug". */
    @Volatile
    var buildType: String = ""

    /** What the other device calls this one in a transfer: "Redmi 15C". */
    @Volatile
    var deviceName: String = "Dutchman"

    /** The commit it was built from. */
    @Volatile
    var commit: String = ""

    /** What the device runs, best first: "arm64-v8a", or "linux-x64" on a PC. Picks the file an update links to. */
    @Volatile
    var abis: List<String> = emptyList()

    /** Protects the debrid key on disk. Without one, no key can be read. */
    @Volatile
    var keyCipher: KeyCipher? = null

    /** For files that may be deleted at any time: what is being streamed goes here. */
    @Volatile
    lateinit var cacheDir: File

    /** For files that must stay. */
    @Volatile
    lateinit var filesDir: File

    /** Opens a file that ships with the app, "licenses/GPL-3.0.txt" for one. */
    @Volatile
    lateinit var openAsset: (path: String) -> InputStream

    /** True on mobile data that the viewer hasn't agreed to use yet. */
    @Volatile
    var askBeforeStreaming: () -> Boolean = { false }

    /** What the device can decode. Slow the first time, so call it off the main thread. */
    @Volatile
    var codecCaps: () -> DeviceCodecCaps = { DeviceCodecCaps.OPTIMISTIC }
}

/** Encrypts short secrets with a key kept by the system. */
interface KeyCipher {
    fun encrypt(plain: String): String

    /** Null when it can't be decrypted. */
    fun decrypt(stored: String): String?
}
