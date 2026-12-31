package com.shinibourne.dutchman.data.torrent

import com.shinibourne.dutchman.data.anime.AnimeNameParser

data class TorrentFileEntry(val index: Int, val path: String, val size: Long)

/** The files of the torrent that plays; [index] is the one playing, null when only the list is known. */
data class PlayingTorrent(val files: List<TorrentFileEntry>, val index: Int?)

/**
 * The episode wanted from a batch; [season] only disambiguates files that state one.
 * [isTv] is set for regular TV only and turns on [TvEpisodeParser] matching; anime and Asian titles leave it off.
 */
data class EpisodeTarget(val episode: Int, val season: Int? = null, val isTv: Boolean = false)

enum class SelectedVia(val label: String) {
    FILE_IDX("fileIdx"), TV_MATCH("tvMatch"), ANIME_MATCH("animeMatch"), LARGEST("largest"), NONE("none")
}

data class FileSelection(val index: Int?, val via: SelectedVia)

object FileSelector {
    val VIDEO_EXTENSIONS = setOf(
        "mkv", "mp4", "m4v", "avi", "mov", "wmv", "flv", "webm", "ts", "m2ts", "mpg", "mpeg"
    )

    /** libtorrent writes paths the way the system does. Everything here reads them with "/", on Windows too. */
    fun torrentPath(path: String, separator: Char = java.io.File.separatorChar): String = path.replace(separator, '/')

    fun extensionOf(path: String): String =
        path.substringAfterLast('/').substringAfterLast('.', "").lowercase()

    fun isVideo(path: String): Boolean = extensionOf(path) in VIDEO_EXTENSIONS

    /** Archives, disc images, programs and scripts. Named like an episode they are fakes, and often malware. */
    private val NEVER_VIDEO = setOf(
        "zip", "zipx", "rar", "7z", "tar", "gz", "iso", "exe", "msi", "scr", "bat", "cmd", "vbs", "ps1", "lnk", "jar",
        "apk", "dmg"
    )

    /** Site tags after the file name: "Show.S01E01.zip [EZTV]". */
    private val trailingTags = Regex("""(\s*\[[^\]]*])+\s*$""")

    /** True when [name], a file or a release, says that it can't be played. */
    fun isNeverVideo(name: String): Boolean =
        extensionOf(name.trim()) in NEVER_VIDEO || extensionOf(name.replace(trailingTags, "").trim()) in NEVER_VIDEO

    /** BitTorrent v1 alignment padding files are never playable. */
    fun isPadFile(path: String): Boolean {
        val name = path.substringAfterLast('/')
        return name.startsWith("_____padding_file") || path.split('/').any { it == ".pad" }
    }

    /**
     * Picks the file to stream: [fileIdx] when it exists in [files] and isn't an archive or program, otherwise the largest
     * video file. Returns the file's `index`, or null if nothing playable exists.
     * With a [target] and no usable [fileIdx], the file is matched by the episode number in its name instead.
     * A regular TV [target] also rejects a [fileIdx] whose name states another episode.
     */
    fun select(files: List<TorrentFileEntry>, fileIdx: Int?, target: EpisodeTarget? = null): Int? =
        explain(files, fileIdx, target).index

    /** [select], plus which rule picked the file (for logs). */
    fun explain(files: List<TorrentFileEntry>, fileIdx: Int?, target: EpisodeTarget? = null): FileSelection {
        if (fileIdx != null) {
            files.firstOrNull { it.index == fileIdx && !isPadFile(it.path) && !isNeverVideo(it.path) && !isOtherEpisode(it.path, target) }
                ?.let { return FileSelection(it.index, SelectedVia.FILE_IDX) }
        }
        val videos = files.filter { !isPadFile(it.path) && isVideo(it.path) }
        if (target != null && videos.size > 1) {
            return if (target.isTv) selectTvEpisode(videos, target) else selection(selectEpisode(videos, target))
        }
        val largest = videos.maxByOrNull { it.size }?.index
        return FileSelection(largest, if (largest == null) SelectedVia.NONE else SelectedVia.LARGEST)
    }

    private fun selection(animeMatch: Int?) =
        FileSelection(animeMatch, if (animeMatch == null) SelectedVia.NONE else SelectedVia.ANIME_MATCH)

    private fun isOtherEpisode(path: String, target: EpisodeTarget?): Boolean {
        if (target == null || !target.isTv) return false
        val parsed = TvEpisodeParser.parse(path) ?: return false
        return !parsed.matches(target)
    }

    private fun TvEpisode.matches(target: EpisodeTarget): Boolean =
        (target.season == null || season == target.season) && target.episode in episodes

    private const val SAMPLE_MAX_BYTES = 50L * 1024 * 1024
    private const val FEATURE_MIN_BYTES = 200L * 1024 * 1024

    private val extraFolders = setOf("extras", "extra", "specials", "special", "nc", "bonus", "ncop", "nced")

    private fun inExtraFolder(path: String): Boolean =
        path.split('/').dropLast(1).any { it.lowercase() in extraFolders }

    private fun selectTvEpisode(videos: List<TorrentFileEntry>, target: EpisodeTarget): FileSelection {
        val hasFeature = videos.any { it.size > FEATURE_MIN_BYTES }
        val candidates = videos.filter {
            !inExtraFolder(it.path) &&
                !it.path.substringAfterLast('/').contains("sample", ignoreCase = true) &&
                !(hasFeature && it.size < SAMPLE_MAX_BYTES)
        }
        val parsed = candidates.map { it to TvEpisodeParser.parse(it.path) }
        parsed.filter { (_, episode) -> episode?.matches(target) == true }
            .maxByOrNull { it.first.size }
            ?.let { return FileSelection(it.first.index, SelectedVia.TV_MATCH) }
        // Only files without a TV marker, and not in another season's folder, are left to the looser parser.
        val unmarked = parsed.filter { (file, episode) ->
            val folder = TvEpisodeParser.folderSeason(file.path)
            episode == null && (folder == null || target.season == null || folder == target.season)
        }.map { it.first }
        return selection(selectEpisode(unmarked, target))
    }

    /** Null rather than a guess when no file carries the episode number. */
    private fun selectEpisode(videos: List<TorrentFileEntry>, target: EpisodeTarget): Int? {
        val matches = videos
            .filter { file -> !inExtraFolder(file.path) }
            .map { it to AnimeNameParser.parse(it.path) }
            .filter { (_, release) ->
                !release.isExtra && release.episodes?.let { it.first == target.episode } == true
            }
        val sameSeason = matches.filter { (_, release) -> (release.season ?: 1) == (target.season ?: 1) }
        val unstated = matches.filter { (_, release) -> release.season == null }
        return sameSeason.ifEmpty { unstated }.maxByOrNull { it.first.size }?.first?.index
    }
}
