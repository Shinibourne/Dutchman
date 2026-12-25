package com.shinibourne.dutchman.ui.player

import java.util.concurrent.ConcurrentHashMap

enum class BackendKind { EXO, VLC }

/** Which backends may be used: the "Default player" setting. */
enum class PlayerMode {
    AUTO, EXO_ONLY, VLC_ONLY;

    companion object {
        /** The stored name; anything missing or unknown (a newer app wrote it) reads as [AUTO]. */
        fun fromStored(raw: String?): PlayerMode = PlayerMode.entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

/** What the screen does when a backend reports a fatal error. */
enum class FailureAction {
    /** Release ExoPlayer and continue in VLC at the same position. */
    SWITCH_TO_VLC,

    /** No backend left to try: show the "format not supported" overlay. */
    SHOW_FORMAT_ERROR,

    /** Not a decode/format problem: show the generic error overlay with Retry. */
    SHOW_PLAYBACK_ERROR
}

/** Pure backend-selection decisions, kept out of the composable so they can be unit-tested. */
object BackendPolicy {
    /**
     * Which backend to start with.
     * @param exoCanPlay result of `DeviceCodecCaps.canPlay(option)`.
     * @param remembered backend that already worked for this source in this session.
     * @param isAnime anime starts in VLC (libass renders its styled subtitles), skipping an ExoPlayer open.
     */
    fun initialBackend(
        mode: PlayerMode,
        exoCanPlay: Boolean,
        remembered: BackendKind?,
        isAnime: Boolean = false
    ): BackendKind =
        when (mode) {
            PlayerMode.EXO_ONLY -> BackendKind.EXO
            PlayerMode.VLC_ONLY -> BackendKind.VLC
            PlayerMode.AUTO -> when {
                isAnime -> BackendKind.VLC
                else -> remembered ?: if (exoCanPlay) BackendKind.EXO else BackendKind.VLC
            }
        }

    fun onFatalError(mode: PlayerMode, current: BackendKind, reason: FailureReason): FailureAction = when {
        reason == FailureReason.OTHER -> FailureAction.SHOW_PLAYBACK_ERROR
        current == BackendKind.EXO && mode == PlayerMode.AUTO -> FailureAction.SWITCH_TO_VLC
        else -> FailureAction.SHOW_FORMAT_ERROR
    }
}

/**
 * Which backend worked, per source (infoHash + fileIdx), for the life of the process. Also remembers torrents whose
 * video ExoPlayer could not decode: every file of a pack is usually the same encode, so the next episodes start in
 * VLC instead of failing in ExoPlayer first.
 */
class BackendMemory {
    private val worked = ConcurrentHashMap<String, BackendKind>()
    private val exoCantDecode = ConcurrentHashMap.newKeySet<String>()

    fun get(infoHash: String, fileIdx: Int?): BackendKind? =
        worked[key(infoHash, fileIdx)] ?: if (infoHash.lowercase() in exoCantDecode) BackendKind.VLC else null

    fun recordExoCantDecode(infoHash: String) {
        exoCantDecode += infoHash.lowercase()
    }

    fun record(infoHash: String, fileIdx: Int?, kind: BackendKind) {
        worked[key(infoHash, fileIdx)] = kind
    }

    companion object {
        fun key(infoHash: String, fileIdx: Int?): String = "${infoHash.lowercase()}:${fileIdx ?: -1}"
    }
}

internal val SessionBackendMemory = BackendMemory()
