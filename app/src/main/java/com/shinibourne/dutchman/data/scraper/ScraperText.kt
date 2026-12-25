package com.shinibourne.dutchman.data.scraper

internal object ScraperText {
    private val nonAlnum = Regex("[^a-z0-9]+")
    private val episodeRegex = Regex("""\b(?:s(\d{1,2})e(\d{1,3})|(\d{1,2})x(\d{1,3}))\b""")
    private val trailingYear = Regex("""\s*\(\s*\d{4}\s*\)\s*$|\s+\d{4}$""")
    private val possessivePrefix = Regex("""^\S+'s\s+""", RegexOption.IGNORE_CASE)
    private const val MIN_SOLO_KEY_LENGTH = 6

    fun normalize(s: String): String =
        nonAlnum.replace(s.lowercase(), " ").trim()

    /** (season, episode) from the first SxxEyy token in [name], or null. */
    fun episodeOf(name: String): Pair<Int, Int>? =
        episodeRegex.find(normalize(name))?.let {
            val g = it.groupValues
            if (g[1].isNotEmpty()) g[1].toInt() to g[2].toInt() else g[3].toInt() to g[4].toInt()
        }

    /** Title without a trailing "(year)" or " year". */
    fun stripYear(title: String): String = title.trim().replace(trailingYear, "").trim()

    /** Normalized title variants a release name may start with (TV matching). */
    fun titleKeys(title: String): Set<String> {
        val keys = linkedSetOf<String>()
        fun add(t: String) { normalize(t).takeIf { it.isNotEmpty() }?.let(keys::add) }
        val bases = linkedSetOf(title.trim(), stripYear(title))
        for (base in bases) {
            val noApos = base.replace("'", "").replace("\u2019", "")
            for (b in linkedSetOf(base, noApos)) {
                add(b)
                if (b.contains("&")) add(b.replace("&", " and "))
                if (Regex("""\band\b""", RegexOption.IGNORE_CASE).containsMatchIn(b)) {
                    add(b.replace(Regex("""\band\b""", RegexOption.IGNORE_CASE), "&"))
                }
            }
        }
        for (k in keys.toList()) {
            if (k.startsWith("the ")) k.removePrefix("the ").takeIf { it.isNotEmpty() }?.let(keys::add)
        }
        // "<Word>'s " possessive prefix ("Marvel's Daredevil" -> "daredevil"), only when what remains is
        // distinctive: 2+ words, or one word of MIN_SOLO_KEY_LENGTH+ letters. "Bob's X" keeps no "x" key.
        for (base in bases) {
            val clean = base.replace("\u2019", "'")
            val m = possessivePrefix.find(clean) ?: continue
            val rest = normalize(clean.substring(m.range.last + 1))
            val words = rest.split(' ').filter { it.isNotEmpty() }
            if (words.size >= 2 || (words.size == 1 && words[0].length >= MIN_SOLO_KEY_LENGTH)) add(rest)
        }
        return keys
    }

    /** True when [name] starts with any of [title]'s keys. */
    fun startsWithAnyTitleKey(name: String, title: String): Boolean {
        val n = normalize(name)
        return titleKeys(title).any { n == it || n.startsWith("$it ") }
    }

    fun startsWithTitle(name: String, title: String): Boolean {
        val n = normalize(name)
        val t = normalize(title)
        return t.isNotEmpty() && (n == t || n.startsWith("$t "))
    }

    fun hasYear(name: String, year: Int): Boolean =
        Regex("""\b$year\b""").containsMatchIn(normalize(name))
}
