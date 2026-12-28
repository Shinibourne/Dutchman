package com.shinibourne.dutchman

/** What the shared code needs to know about the app it runs in. Set once, before anything else starts. */
object AppConfig {
    @Volatile
    var tmdbApiKey: String = ""

    /** Logs whole network answers. */
    @Volatile
    var debug: Boolean = false
}
