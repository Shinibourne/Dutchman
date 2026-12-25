package com.shinibourne.dutchman.ui.player

import com.shinibourne.dutchman.data.playback.TrackDefaults

/**
 * Applies [TrackDefaults] to a player that may list its tracks bit by bit (LibVLC): deciding once, on the first list,
 * would settle on "off" when the wanted subtitles are listed a moment later. So it keeps deciding for [WINDOW_MS] after
 * playback starts, and stops as soon as the viewer picks a track ([stop]).
 */
class TrackDefaultsApplier(private val defaults: TrackDefaults) {
    /** What to change now. [subtitleId] is only meaningful with [changeSubtitle]; null then means off. */
    data class Change(val audioId: String?, val changeSubtitle: Boolean, val subtitleId: String?)

    private var startedAtMs = -1L
    private var lastTryMs = 0L
    private var tries = 0
    private var lastTracks: List<String> = emptyList()

    var done = false
        private set

    fun stop() {
        done = true
    }

    /** Call regularly while playing. [nowMs] is a clock, not the playback position: a resumed video starts far in. */
    fun next(audio: List<TrackInfo>, text: List<TrackInfo>, nowMs: Long): Change? {
        if (done) return null
        if (startedAtMs < 0) startedAtMs = nowMs
        if (nowMs - startedAtMs > WINDOW_MS) {
            done = true
            return null
        }
        if (audio.isEmpty()) return null

        val tracks = audio.map { "a${it.id}" } + text.map { "t${it.id}" }
        if (tracks != lastTracks) {
            lastTracks = tracks
            tries = 0
        }
        // A player can take a moment to report a switch, or never do it: don't hammer it.
        if (tries >= MAX_TRIES || (tries > 0 && nowMs - lastTryMs < RETRY_MS)) return null

        val wantedAudio = defaults.audio(audio)
        val wantedText = defaults.subtitle(text, wantedAudio ?: audio.firstOrNull { it.selected })
        val audioId = wantedAudio?.takeIf { !it.selected }?.id
        val changeSubtitle = when {
            wantedText != null -> !wantedText.selected
            // "Off" is applied once even if the player has not reported its own pick yet.
            defaults.subtitlesOff && text.isNotEmpty() -> tries == 0 || text.any { it.selected }
            defaults.subtitlesOffOtherwise -> text.any { it.selected }
            else -> false
        }
        if (audioId == null && !changeSubtitle) return null
        tries++
        lastTryMs = nowMs
        return Change(audioId, changeSubtitle, wantedText?.id)
    }

    companion object {
        const val WINDOW_MS = 8_000L
        const val RETRY_MS = 500L
        const val MAX_TRIES = 3
    }
}
