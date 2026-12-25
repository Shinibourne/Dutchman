package com.shinibourne.dutchman.ui.player

import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.ui.screens.PlayerPolicy

/** Pure text for the player's top bar, kept out of the composable so it can be unit-tested. */
object PlayerTitles {
    private const val SEPARATOR = " · "

    /** Line 1: the show or movie title; [fallback] (the source's file or label) when the detail screen gave none. */
    fun title(libraryTitle: String?, fallback: String?): String? = libraryTitle.clean() ?: fallback.clean()

    /**
     * Line 2. TV: "S2 · E5 · Episode title". Anime: "Episode 12 · Episode title". Movie: the release year.
     * Parts that are unknown are left out; null when nothing is known.
     */
    fun subtitle(kind: LibraryKind, season: Int?, episode: Int?, episodeTitle: String?, year: Int?): String? {
        val name = episodeTitle.clean()
        val parts = when (kind) {
            LibraryKind.TV -> listOfNotNull(
                when {
                    season != null && episode != null -> "S$season · E$episode"
                    episode != null -> "E$episode"
                    season != null -> "S$season"
                    else -> null
                },
                name
            )
            LibraryKind.ANIME -> listOfNotNull(episode?.let { "Episode $it" }, name)
            LibraryKind.MOVIE -> listOfNotNull(year?.takeIf { it > 0 }?.toString())
        }
        return parts.joinToString(SEPARATOR).takeIf { it.isNotEmpty() }
    }

    private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
}

/** The colour of the dot in the peers pill. */
enum class TransferDot { READY, BUSY }

/** "14 peers · 3.4 MB/s" with its status dot. */
data class TransferPill(val text: String, val dot: TransferDot)

object TransferPills {
    /** Green only while the engine is READY and the backend is not waiting for data; gold otherwise (buffering, stalled...). */
    fun of(
        state: StreamState,
        backendBuffering: Boolean,
        peers: Int,
        downloadBytesPerSec: Long,
        debridName: String? = null
    ): TransferPill =
        TransferPill(
            text = if (debridName != null) PlayerPolicy.debridSummary(debridName, downloadBytesPerSec)
            else PlayerPolicy.transferSummary(peers, downloadBytesPerSec),
            dot = if (state == StreamState.READY && !backendBuffering) TransferDot.READY else TransferDot.BUSY
        )
}

enum class TapZone { LEFT, CENTER, RIGHT }

/** Double-tap seeking: the left third steps back, the right third steps forward, the middle does nothing. */
object TapZones {
    const val SKIP_MS = 10_000L

    fun zone(x: Float, width: Float): TapZone {
        if (width <= 0f) return TapZone.CENTER
        val third = width / 3f
        return when {
            x < third -> TapZone.LEFT
            x > width - third -> TapZone.RIGHT
            else -> TapZone.CENTER
        }
    }

    fun skipMs(zone: TapZone): Long = when (zone) {
        TapZone.LEFT -> -SKIP_MS
        TapZone.RIGHT -> SKIP_MS
        TapZone.CENTER -> 0L
    }

    /** [positionMs] moved by [deltaMs], kept inside the video when [durationMs] is known. */
    fun target(positionMs: Long, deltaMs: Long, durationMs: Long): Long {
        val moved = (positionMs + deltaMs).coerceAtLeast(0L)
        return if (durationMs > 0) moved.coerceAtMost(durationMs) else moved
    }
}

internal fun backendLabel(kind: BackendKind): String = when (kind) {
    BackendKind.VLC -> "VLC"
    BackendKind.EXO -> "ExoPlayer"
}

internal fun otherBackend(kind: BackendKind): BackendKind = when (kind) {
    BackendKind.VLC -> BackendKind.EXO
    BackendKind.EXO -> BackendKind.VLC
}
