package com.shinibourne.dutchman.data.search

import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.model.TmdbSearchResponse
import com.shinibourne.dutchman.data.model.TmdbSearchResultDto

object SearchMapper {

    /** Movies and TV shows of a `search/multi` response, in TMDB's order. People and unknown types are dropped. */
    fun tmdbHits(response: TmdbSearchResponse, imageBase: String): List<SearchHit> =
        response.results.mapNotNull { hit(it, imageBase) }

    fun animeHits(items: List<AnimeMedia>): List<SearchHit> =
        items.map {
            SearchHit(
                kind = SearchKind.ANIME,
                id = it.id,
                title = it.title,
                year = year(it.startDate),
                // AniList scores are 0..100.
                rating = it.score?.takeIf { score -> score > 0 }?.let { score -> score / 10.0 },
                imageUrl = it.cover,
                genres = it.genres
            )
        }

    private fun hit(dto: TmdbSearchResultDto, imageBase: String): SearchHit? {
        val kind = when (dto.mediaType) {
            "movie" -> SearchKind.MOVIE
            "tv" -> SearchKind.TV
            else -> return null
        }
        val movie = kind == SearchKind.MOVIE
        val title = (if (movie) dto.title else dto.name)?.takeIf { it.isNotBlank() } ?: return null
        return SearchHit(
            kind = kind,
            id = dto.id,
            title = title,
            year = year(if (movie) dto.releaseDate else dto.firstAirDate),
            // TMDB reports 0 for titles nobody has rated.
            rating = dto.voteAverage?.takeIf { it > 0.0 },
            imageUrl = dto.posterPath?.takeIf { it.isNotBlank() }?.let { imageBase + it },
            originalLanguage = dto.originalLanguage?.takeIf { it.isNotBlank() },
            genreIds = dto.genreIds.orEmpty()
        )
    }

    private fun year(date: String?): String? =
        date?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }
}
