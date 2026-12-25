package com.shinibourne.dutchman.data.browse

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class Genre(val id: Int, val name: String)

/** TMDB's two genre lists. Movies and TV name some genres differently; [tvId] and [movieId] bridge that. */
data class TmdbGenres(val movie: List<Genre>, val tv: List<Genre>) {

    fun movieId(name: String): Int? = movie.firstOrNull { it.name == name }?.id

    fun tvId(name: String): Int? {
        val tvName = TV_ALIASES[name] ?: name
        return tv.firstOrNull { it.name == name || it.name == tvName }?.id
    }

    /** The chips offered for [type]; null and Asia cover movies and TV, without TV's twins of movie genres. */
    fun names(type: BrowseType?): List<String> = when (type) {
        BrowseType.MOVIES -> movie.map { it.name }
        BrowseType.TV -> tv.map { it.name }
        BrowseType.ANIME -> ANIME_GENRES
        else -> {
            val movieNames = movie.map { it.name }
            val covered = movieNames.mapNotNull { TV_ALIASES[it] }.toSet()
            (movieNames + tv.map { it.name }.filterNot { it in covered }).distinct().sorted()
        }
    }

    companion object {
        /** Movie genre name to the TV genre that includes it. */
        private val TV_ALIASES = mapOf(
            "Action" to "Action & Adventure",
            "Adventure" to "Action & Adventure",
            "Fantasy" to "Sci-Fi & Fantasy",
            "Science Fiction" to "Sci-Fi & Fantasy",
            "War" to "War & Politics"
        )

        /** AniList's genres, without the adult one. */
        val ANIME_GENRES = listOf(
            "Action", "Adventure", "Comedy", "Drama", "Ecchi", "Fantasy", "Horror", "Mahou Shoujo", "Mecha",
            "Music", "Mystery", "Psychological", "Romance", "Sci-Fi", "Slice of Life", "Sports", "Supernatural",
            "Thriller"
        )
    }
}

/** Fetches the TMDB genre lists once and keeps them in memory. A failure is not cached. */
class GenreCatalog(private val fetch: suspend (media: String) -> List<Genre>) {
    private val lock = Mutex()

    @Volatile
    var cached: TmdbGenres? = null
        private set

    suspend fun load(): TmdbGenres = cached ?: lock.withLock {
        cached ?: TmdbGenres(fetch("movie"), fetch("tv")).also { cached = it }
    }
}
