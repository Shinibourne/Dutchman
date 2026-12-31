package com.shinibourne.dutchman.data.debrid

import com.shinibourne.dutchman.data.torrent.TvEpisodeParser
import com.shinibourne.dutchman.data.playback.PackEpisodes
import com.shinibourne.dutchman.data.anime.AnimeNameParser
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.FileSelector
import com.shinibourne.dutchman.data.torrent.MagnetUri
import com.shinibourne.dutchman.data.torrent.TorrentFileEntry

object HashBatches {
    const val SIZE = 100

    /** Valid info hashes, lowercased, without repeats, in groups of at most [size]. */
    fun of(hashes: List<String>, size: Int = SIZE): List<List<String>> =
        hashes.filter(MagnetUri::isValidInfoHash).map { it.lowercase() }.distinct().chunked(size)
}

object DebridFiles {
    /** Cached, but the service can't say which files are in it until a link is asked for. */
    val UNLISTED = listOf(DebridFile(null, "", "", -1L))

    fun entries(files: List<DebridFile>): List<TorrentFileEntry> = files.mapIndexed { position, file ->
        TorrentFileEntry(file.id ?: -(position + 1), file.name.ifEmpty { file.shortName }, file.size)
    }

    /** Whether a cache-check result can play the wanted file, as far as it is known. */
    fun offers(files: List<DebridFile>, fileIdx: Int?, target: EpisodeTarget?): Boolean =
        files == UNLISTED || pick(files, fileIdx, target) != null

    /**
     * The file to play, by the same rules as the torrent engine ([FileSelector]). A file's id is taken as its torrent
     * file index; a file without an id can't be matched by [fileIdx]. Null when the wanted file is not in [files].
     *
     * TorBox file ids are not always the torrent's file indexes, so [fileIdx] is only a hint, and only for episodes. A
     * file it points to that names no episode is taken for a stray, such as an extra, when another file does name the
     * wanted one. A movie takes its largest video file, so a mismatched index can never land on a sample or an extra.
     */
    fun pick(files: List<DebridFile>, fileIdx: Int?, target: EpisodeTarget?): DebridFile? {
        val entries = entries(files)
        val hint = fileIdx?.takeIf { target != null && !(isStray(entries, it, target) && PackEpisodes.contains(entries, target)) }
        val index = FileSelector.select(entries, hint, target) ?: return null
        return files.getOrNull(entries.indexOfFirst { it.index == index })
    }

    private fun isStray(files: List<TorrentFileEntry>, fileIdx: Int, target: EpisodeTarget): Boolean {
        val path = files.firstOrNull { it.index == fileIdx }?.path ?: return false
        return if (target.isTv) TvEpisodeParser.parse(path) == null else AnimeNameParser.parse(path).episodes == null
    }
}

object RetryPolicy {
    private val SERVER_DELAYS = listOf(2_000L, 5_000L, 15_000L)
    private const val RATE_LIMIT_DELAY = 10_000L

    /** How long to wait before retry number [retries] + 1; null = give up. */
    fun delayMs(httpStatus: Int, code: String?, retries: Int): Long? = when {
        code != null && TorBoxErrors.isAuth(code) -> null
        httpStatus == 429 -> RATE_LIMIT_DELAY.takeIf { retries == 0 }
        httpStatus == 500 || code?.endsWith("_ERROR") == true -> SERVER_DELAYS.getOrNull(retries)
        else -> null
    }
}

data class ContentRange(val start: Long, val end: Long, val total: Long?)

object HttpRanges {
    private val contentRange = Regex("""bytes\s+(\d+)-(\d+)/(\d+|\*)""", RegexOption.IGNORE_CASE)

    fun header(start: Long, endInclusive: Long? = null): String = "bytes=$start-${endInclusive ?: ""}"

    fun parseContentRange(value: String?): ContentRange? {
        val match = contentRange.matchEntire(value?.trim() ?: return null) ?: return null
        val (start, end, total) = match.destructured
        return ContentRange(start.toLongOrNull() ?: return null, end.toLongOrNull() ?: return null, total.toLongOrNull())
    }
}

/** Cache-check results per hash, kept in memory for [ttlMs]. An empty list means "not cached". */
class CachedFilesCache(private val ttlMs: Long = TTL_MS, private val nowMs: () -> Long = System::currentTimeMillis) {
    private val entries = HashMap<String, Pair<Long, List<DebridFile>>>()

    @Synchronized
    fun put(hash: String, files: List<DebridFile>) {
        entries[hash.lowercase()] = nowMs() to files
    }

    /** Null when unknown or expired. */
    @Synchronized
    fun get(hash: String): List<DebridFile>? {
        val (at, files) = entries[hash.lowercase()] ?: return null
        return files.takeIf { nowMs() - at < ttlMs }
    }

    @Synchronized
    fun snapshot(): Map<String, List<DebridFile>> {
        entries.values.removeAll { nowMs() - it.first >= ttlMs }
        return entries.mapValues { it.value.second }
    }

    @Synchronized
    fun clear() = entries.clear()

    companion object {
        const val TTL_MS = 30 * 60_000L
    }
}
