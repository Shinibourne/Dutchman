package com.shinibourne.dutchman.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

enum class BufferingState { IDLE, BUFFERING, READY, ENDED }

enum class FailureReason { DECODER, FORMAT, OTHER }

enum class AspectMode { FIT, FILL, ZOOM }

data class PlaybackFailure(val reason: FailureReason, val message: String?)

/** One audio or subtitle track. [id] is opaque and only meaningful to the backend that produced it. */
data class TrackInfo(
    val id: String,
    val label: String,
    val language: String?,
    val selected: Boolean,
    /** The file flags it as forced (only ExoPlayer reports this; otherwise the label has to say so). */
    val forced: Boolean = false
)

/** A player engine behind the shared Compose controls. All members are called on the main thread. */
interface PlaybackBackend {
    val kind: BackendKind

    /** Playback position in ms. */
    val position: StateFlow<Long>

    /** Buffered position in ms; equals [position] when the engine can't report it. */
    val bufferedPosition: StateFlow<Long>

    /** Duration in ms, or -1 while unknown. */
    val duration: StateFlow<Long>
    val isPlaying: StateFlow<Boolean>
    val bufferingState: StateFlow<BufferingState>
    val audioTracks: StateFlow<List<TrackInfo>>
    val textTracks: StateFlow<List<TrackInfo>>

    /** True once [play] was requested and [pause] has not been called since. */
    val playRequested: Boolean

    /** Called at most once per [prepare]. Never called after [release]. */
    var onFatalError: (PlaybackFailure) -> Unit

    /** Loads [url] without starting playback. Call [play] to start. */
    fun prepare(url: String, startPositionMs: Long)
    fun play()
    fun pause()
    fun seekTo(positionMs: Long)
    fun selectAudioTrack(id: String)

    /** Anime and Asian titles: asks for the VLC backend, which renders styled ASS subtitles. */
    var onPreferVlc: () -> Unit

    /** `null` turns subtitles off. */
    fun selectTextTrack(id: String?)
    fun setSpeed(speed: Float)
    fun setAspect(mode: AspectMode)

    /** The video surface; wrap in `key(backend)` so a backend swap recreates the view. */
    @Composable
    fun Surface(modifier: Modifier)

    fun release()
}

/** Pure helpers for track labels and language codes. */
object TrackLabels {
    private val UNKNOWN = setOf("", "und", "mul", "zxx")

    private val languageByName: Map<String, String> by lazy {
        Locale.getISOLanguages().associateBy { Locale(it).getDisplayLanguage(Locale.ENGLISH).lowercase() }
    }

    /** Normalised language code, or null for blank/undetermined. */
    fun cleanLanguage(code: String?): String? =
        code?.trim()?.takeIf { it.lowercase() !in UNKNOWN }

    fun displayLanguage(code: String?): String? {
        val tag = cleanLanguage(code)?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
        val name = Locale(tag).getDisplayLanguage(Locale.ENGLISH)
        return name.takeIf { it.isNotBlank() } ?: tag
    }

    /** The engine's own label if it has one, else the language name, else "Track n". */
    fun label(name: String?, language: String?, index: Int): String =
        name?.trim()?.takeIf { it.isNotEmpty() } ?: displayLanguage(language) ?: "Track ${index + 1}"

    /**
     * VLC track names look like "Track 1 - [English]". Returns a language code for the bracketed part, or null.
     */
    fun languageFromVlcName(name: String?): String? {
        val inside = name?.let { Regex("\\[([^\\]]+)]\\s*$").find(it.trim())?.groupValues?.get(1) }?.trim()
            ?: return null
        if (inside.isEmpty()) return null
        languageByName[inside.lowercase()]?.let { return it }
        return inside.takeIf { it.length in 2..3 && it.all(Char::isLetter) }?.lowercase()
    }
}
