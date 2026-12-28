package com.shinibourne.dutchman

import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import java.io.File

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

    /** The kinds of processor the device runs, best first ("arm64-v8a"): picks the file an update links to. */
    @Volatile
    var abis: List<String> = emptyList()

    /** Protects the debrid key on disk. Without one, no key can be read. */
    @Volatile
    var keyCipher: KeyCipher? = null

    /** For files that may be deleted at any time: what is being streamed goes here. */
    @Volatile
    lateinit var cacheDir: File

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
