package com.shinibourne.dutchman.data.cast

/** A UPnP MediaRenderer that has AVTransport. URLs are absolute. */
data class CastDevice(
    val udn: String,
    val friendlyName: String,
    val manufacturer: String,
    val modelName: String,
    /** The description document the device was found with. */
    val location: String,
    val avTransportControlUrl: String,
    /** Null when the device has no RenderingControl (no volume then). */
    val renderingControlUrl: String?
)

/** UPnP AVTransport `TransportState`, plus [LOST] when the device stopped answering. */
enum class CastTransportState {
    PLAYING, PAUSED, BUFFERING, STOPPED, NO_MEDIA, LOST, UNKNOWN;

    companion object {
        fun fromUpnp(value: String?): CastTransportState = when (value?.trim()?.uppercase()) {
            "PLAYING" -> PLAYING
            "PAUSED_PLAYBACK", "PAUSED_RECORDING" -> PAUSED
            "TRANSITIONING" -> BUFFERING
            "STOPPED" -> STOPPED
            "NO_MEDIA_PRESENT" -> NO_MEDIA
            else -> UNKNOWN
        }
    }
}

/** What the TV reports. [durationMs] is -1 while unknown; [volume] is 0..100, or null while unknown. */
data class CastPlaybackState(
    val positionMs: Long = 0L,
    val durationMs: Long = -1L,
    val state: CastTransportState = CastTransportState.UNKNOWN,
    val volume: Int? = null,
    /**
     * Poll number. Makes every poll a new value: without it a StateFlow drops identical polls (STOPPED at 0:00 twice),
     * and anything counting polls - the end check needs two STOPPED in a row - never gets the second one.
     */
    val seq: Long = 0L
)

/** A SOAP fault (UPnP [code] and [description]) or an HTTP/network failure. */
class CastError(
    val code: Int?,
    val description: String?,
    val httpStatus: Int? = null,
    cause: Throwable? = null
) : Exception(
    buildString {
        append("Cast error")
        if (code != null) append(' ').append(code)
        if (!description.isNullOrBlank()) append(": ").append(description)
        if (httpStatus != null) append(" (HTTP ").append(httpStatus).append(')')
    },
    cause
)

object CastText {
    const val NO_WIFI = "Connect to the same Wi-Fi as your TV."

    /** The title shown on the TV: the movie title, or "Show · S1 · E2". */
    fun title(libraryTitle: String?, fallback: String?, season: Int?, episode: Int?): String {
        val base = libraryTitle?.takeIf { it.isNotBlank() } ?: fallback?.takeIf { it.isNotBlank() } ?: "Video"
        return when {
            season != null && episode != null -> "$base · S$season · E$episode"
            episode != null -> "$base · E$episode"
            else -> base
        }
    }
}
