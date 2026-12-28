package com.shinibourne.dutchman.data.logs

/** Logging for code that knows nothing of Android. The app connects [sink] when it starts; until then lines are dropped. */
object AppLog {
    enum class Level { DEBUG, INFO, WARN, ERROR }

    @Volatile
    var sink: (level: Level, tag: String, message: String, error: Throwable?) -> Unit = { _, _, _, _ -> }

    fun d(tag: String, message: String) = sink(Level.DEBUG, tag, message, null)

    fun i(tag: String, message: String) = sink(Level.INFO, tag, message, null)

    fun w(tag: String, message: String, error: Throwable? = null) = sink(Level.WARN, tag, message, error)

    fun e(tag: String, message: String, error: Throwable? = null) = sink(Level.ERROR, tag, message, error)
}
