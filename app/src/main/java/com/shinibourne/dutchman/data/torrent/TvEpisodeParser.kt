package com.shinibourne.dutchman.data.torrent

/** Season and episodes a regular TV file states; [episodes] is a single number unless the file holds several. */
data class TvEpisode(val season: Int, val episodes: IntRange)

/** Explicit episode markers only, so years and resolutions are never read as episodes. */
object TvEpisodeParser {
    private val seasonEpisode = Regex(
        """(?<![a-z0-9])s(\d{1,2})[ ._-]?e(\d{1,3})((?:-?e\d{1,3})*)(?:v\d)?(?![a-z0-9])""",
        RegexOption.IGNORE_CASE
    )
    private val crossed = Regex("""(?<![a-z0-9])(\d{1,2})x(\d{2,3})(?![a-z0-9])""", RegexOption.IGNORE_CASE)
    private val seasonFolder = Regex("""^(?:season[ ._-]?|s)(\d{1,2})$""", RegexOption.IGNORE_CASE)
    private val episodeOnly = Regex(
        """(?<![a-z0-9])(?:episode[ ._-]?|e)(\d{1,3})(?![a-z0-9])""",
        RegexOption.IGNORE_CASE
    )
    private val number = Regex("""\d+""")

    /** [path] may include folders; only a season folder is read from them. Null when no marker is found. */
    fun parse(path: String): TvEpisode? {
        val name = path.substringAfterLast('/')
        seasonEpisode.find(name)?.let { match ->
            val first = match.groupValues[2].toInt()
            val last = number.findAll(match.groupValues[3]).lastOrNull()?.value?.toInt() ?: first
            return TvEpisode(match.groupValues[1].toInt(), first..maxOf(first, last))
        }
        crossed.find(name)?.let { match ->
            val episode = match.groupValues[2].toInt()
            return TvEpisode(match.groupValues[1].toInt(), episode..episode)
        }
        val season = folderSeason(path) ?: return null
        val episode = episodeOnly.find(name)?.groupValues?.get(1)?.toInt() ?: return null
        return TvEpisode(season, episode..episode)
    }

    /** Season of the nearest parent folder named like "Season 02" or "S02". */
    fun folderSeason(path: String): Int? = path.split('/').dropLast(1).asReversed()
        .firstNotNullOfOrNull { seasonFolder.find(it.trim())?.groupValues?.get(1)?.toInt() }
}
