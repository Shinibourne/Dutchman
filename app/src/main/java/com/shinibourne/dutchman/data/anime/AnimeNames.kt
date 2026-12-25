package com.shinibourne.dutchman.data.anime

/** What an anime release or file name says about itself. */
data class AnimeRelease(
    val group: String?,
    /** Name part before the episode, without season markers. */
    val title: String,
    val season: Int?,
    /** First and last episode contained; equal for a single episode, null when unstated. */
    val episodes: IntRange?,
    val isBatch: Boolean,
    val isDualAudio: Boolean,
    /** Creditless openings/endings, specials, trailers and the like. */
    val isExtra: Boolean
)

/**
 * Android compiles regexes with ICU, which rejects an unescaped `}` (and is stricter than the JVM the unit tests
 * run on): always escape `]`, `{` and `}` when they are literal.
 */
object AnimeNameParser {
    private val extension = Regex("""\.(mkv|mp4|m4v|avi|mov|webm|ts|m2ts|torrent)$""", RegexOption.IGNORE_CASE)
    private val leadingGroup = Regex("""^\s*\[([^\]]+)\]""")
    private val brackets = Regex("""\[[^\]]*\]|\{[^\}]*\}|【[^】]*】""")
    private val dualAudio = Regex("""(?i)(dual|multi)[ ._-]?audio""")
    private val batchWord = Regex("""(?i)\b(batch|complete)\b""")
    private val extraToken = Regex(
        """(?i)(\bNC(OP|ED|OVA)\d*(v\d)?\b|\bcreditless\b|\b(OVA|OAD)\b|\bSP\d{1,2}\b|\bspecial\s*\d+\b|\b(PV|CM|menu|trailer|preview)\s*\d*(?=\s*($|\[|\()))"""
    )
    private val technical = Regex(
        """(?i)(?<![a-z0-9])(\d{3,4}p|4k|\d{3,4}x\d{3,4}|[xh]\.?26[45]|hevc|av1|avc|10[ -]?bits?|8[ -]?bits?|web[ -]?(dl|rip)|blu[ -]?ray|bd(rip)?|dvd(rip)?|aac|flac|opus|ddp?\d?|dual[ -]?audio|multi[ -]?(audio|subs?))(?![a-z0-9])"""
    )
    private val seasonEpisode = Regex("""(?i)\bS(\d{1,2})\s*E(\d{1,4})(?:v\d)?(?:\s*[-~]\s*E?(\d{1,4})(?:v\d)?)?\b""")
    private val range = Regex(
        """(?:(?<![\w.])(\d{1,4})[-~](\d{1,4})|(?<![\w.])(0\d{1,3})\s+[-~]\s+(\d{1,4})|(?<![\w.])(\d{1,4})\s*~\s*(\d{1,4}))(?:v\d)?(?![\w.])"""
    )
    private val dashEpisode = Regex("""\s-\s+(\d{1,4})(?:v\d)?(?![\w.])""")
    private val wordEpisode = Regex("""(?i)(?:\bepisode\s*|\bep\.?\s*|\bE(?=\d{2}))(\d{1,4})(?:v\d)?\b""")
    private val trailingEpisode = Regex("""(?<=\s)(\d{2,4})(?:v\d)?\s*$""")
    private val bareEpisode = Regex("""^\s*(\d{1,4})(?:v\d)?(?=$|\s)""")
    private val seasonMarker = Regex(
        """(?i)\b(?:(\d{1,2})(?:st|nd|rd|th)\s+season|season\s*(\d{1,2})|S(\d{1,2}))\b"""
    )
    private val year = Regex("""\((19|20)\d{2}\)""")
    /** "S01 v2": a revision of a season pack, not part of the title. */
    private val seasonRevision = Regex("""(?i)(\bS\d{1,2})\s+v\d\b""")

    fun parse(name: String): AnimeRelease {
        val base = extension.replace(name.substringAfterLast('/').trim(), "")
        val group = leadingGroup.find(base)?.groupValues?.get(1)?.trim()
        var text = brackets.replace(base, " ").replace('_', ' ')
        if (' ' !in text.trim()) text = text.replace('.', ' ')
        // Parenthesised ranges ("(01-12)") count; other parentheses are quality or alternative titles.
        val parenRange = Regex("""\((\d{1,4})\s*[-~]\s*(\d{1,4})[^)]*\)""").find(text)
        text = year.replace(text, " ")
        text = seasonRevision.replace(text, "$1")
        text = text.replace(Regex("""\([^)]*\)""")) { match ->
            if (technical.containsMatchIn(match.value) || parenRange?.value == match.value ||
                batchWord.containsMatchIn(match.value)
            ) " " else match.value
        }
        val cut = technical.find(text)?.range?.first ?: text.length
        val main = text.substring(0, cut).replace(batchWord, " ").trimEnd(' ', '-', '(', '.')

        var season: Int? = null
        var episodes: IntRange? = null
        var titleEnd = main.length

        val se = seasonEpisode.find(main)
        val ranged = range.findAll(main).lastOrNull { match ->
            val (a, b) = match.groupValues.drop(1).filter { it.isNotEmpty() }.map(String::toInt)
            b > a
        }
        val single = dashEpisode.findAll(main).lastOrNull()
            ?: wordEpisode.find(main)
            ?: trailingEpisode.find(main)
            ?: bareEpisode.find(main)
        when {
            se != null -> {
                season = se.groupValues[1].toInt()
                val first = se.groupValues[2].toInt()
                episodes = first..(se.groupValues[3].toIntOrNull()?.takeIf { it > first } ?: first)
                titleEnd = se.range.first
            }
            parenRange != null -> {
                val a = parenRange.groupValues[1].toInt()
                val b = parenRange.groupValues[2].toInt()
                if (b > a) episodes = a..b
            }
            ranged != null -> {
                val (a, b) = ranged.groupValues.drop(1).filter { it.isNotEmpty() }.map(String::toInt)
                episodes = a..b
                titleEnd = ranged.range.first
            }
            single != null -> {
                val n = single.groupValues[1].toInt()
                // "Season 2" ends in a number that is not an episode.
                val isSeasonNumber = seasonMarker.findAll(main).any { single.range.last in it.range }
                if (!isSeasonNumber) {
                    episodes = n..n
                    titleEnd = single.range.first
                }
            }
        }

        var title = main.substring(0, titleEnd)
        seasonMarker.find(title)?.let { match ->
            if (season == null) season = match.groupValues.drop(1).first { it.isNotEmpty() }.toInt()
            title = title.removeRange(match.range)
        }
        title = title.trim(' ', '-', '.', '|')

        val isBatch = (episodes != null && episodes.last > episodes.first) ||
            batchWord.containsMatchIn(base) ||
            (episodes == null && season != null)
        return AnimeRelease(
            group = group,
            title = title,
            season = season,
            episodes = episodes,
            isBatch = isBatch,
            isDualAudio = dualAudio.containsMatchIn(base),
            isExtra = extraToken.containsMatchIn(base)
        )
    }
}

object AnimeTitles {
    private val nonAlnum = Regex("""[^\p{L}\p{N}]+""")
    private val marker = Regex("""(?i)\b(?:(\d{1,2})(?:st|nd|rd|th) season|season (\d{1,2})|s(\d{1,2}))\b""")

    fun normalize(s: String): String =
        nonAlnum.replace(s.lowercase().replace("'", "").replace("’", ""), " ").trim()

    /** Season number written in one of [titles] ("2nd Season"), or null. */
    fun seasonOf(titles: List<String>): Int? = titles.firstNotNullOfOrNull { title ->
        marker.find(normalize(title))?.groupValues?.drop(1)?.firstOrNull { it.isNotEmpty() }?.toInt()
    }

    private fun base(s: String): String = marker.replace(normalize(s), " ").replace(Regex(" +"), " ").trim()

    /** True when [releaseTitle] (or one of its "A / B" or "A (B)" alternatives) is exactly one of [titles]. */
    fun matches(releaseTitle: String, titles: List<String>): Boolean {
        val wanted = titles.map(::base).filter { it.isNotEmpty() }.toSet()
        val candidates = listOf(releaseTitle) +
            releaseTitle.split(" / ", "|", "(", ")") +
            releaseTitle.replace(Regex("""\([^)]*\)"""), " ")
        return candidates.map(::base).any { it.isNotEmpty() && it in wanted }
    }

    /**
     * Whether [release] is this show and contains [episode] (null = movie).
     * [tvdbSeason] is the season number releases using SxxEyy are likely to carry.
     */
    fun accepts(release: AnimeRelease, titles: List<String>, episode: Int?, tvdbSeason: Int?): Boolean {
        if (release.isExtra || !matches(release.title, titles)) return false
        if (episode == null) return release.episodes == null
        val titleSeason = seasonOf(titles)
        val seasonOk = when (val s = release.season) {
            null -> titleSeason == null || titleSeason == 1
            else -> s == (titleSeason ?: 1) || s == tvdbSeason
        }
        if (!seasonOk) return false
        val contained = release.episodes ?: return release.isBatch
        return episode in contained
    }
}
