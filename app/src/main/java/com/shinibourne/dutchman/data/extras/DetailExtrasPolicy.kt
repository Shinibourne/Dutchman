package com.shinibourne.dutchman.data.extras

import com.shinibourne.dutchman.data.model.TmdbCastDto
import com.shinibourne.dutchman.data.model.TmdbCollectionPartDto
import com.shinibourne.dutchman.data.model.TmdbRelatedDto
import com.shinibourne.dutchman.data.model.TmdbVideoDto

/** One film of a saga. [coming] is the label for a part that has no date or is not out yet; such a part is not playable. */
data class SagaPart(
    val id: Int,
    val title: String,
    val posterPath: String?,
    val current: Boolean,
    val coming: String?
) {
    val playable: Boolean get() = coming == null
}

data class CastMember(val name: String, val character: String?, val profilePath: String?) {
    val initials: String get() = DetailExtrasPolicy.initials(name)
}

data class Trailer(val key: String, val name: String)

/** A poster in the "Similar voyages" row; [year] is the 4-digit release year, when known. */
data class RelatedTitle(val id: Int, val title: String, val posterPath: String?, val rating: Double?, val year: String?)

/** What the movie and TV detail pages show below the details; every choice is made here so it can be unit tested. */
object DetailExtrasPolicy {
    const val MIN_SAGA_PARTS = 2
    const val MAX_CAST = 12
    const val MAX_RECOMMENDATIONS = 20

    private val FULL_DATE = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    private fun dateOf(value: String?): String? = value?.trim()?.takeIf { FULL_DATE.matches(it) }

    /**
     * The saga's parts by release date (no date last, ties keep TMDB's order), or empty when it has fewer than
     * [MIN_SAGA_PARTS]. [today] is "yyyy-MM-dd". Parts without a title are dropped.
     */
    fun saga(parts: List<TmdbCollectionPartDto>, currentId: Int, today: String): List<SagaPart> {
        val titled = parts.filter { !it.title.isNullOrBlank() }.distinctBy { it.id }
        if (titled.size < MIN_SAGA_PARTS) return emptyList()
        return titled
            .withIndex()
            .sortedWith(
                compareBy<IndexedValue<TmdbCollectionPartDto>> { dateOf(it.value.releaseDate) == null }
                    .thenBy { dateOf(it.value.releaseDate) ?: "" }
                    .thenBy { it.index }
            )
            .map { (_, part) ->
                val date = dateOf(part.releaseDate)
                SagaPart(
                    id = part.id,
                    title = part.title.orEmpty(),
                    posterPath = part.posterPath?.takeIf { it.isNotBlank() },
                    current = part.id == currentId,
                    coming = when {
                        date == null -> "Coming soon"
                        date > today -> "Coming ${date.take(4)}"
                        else -> null
                    }
                )
            }
    }

    /** The first [MAX_CAST] by TMDB's `order` (entries without one last); nameless entries are dropped. */
    fun cast(cast: List<TmdbCastDto>): List<CastMember> =
        cast.filter { !it.name.isNullOrBlank() }
            .sortedBy { it.order ?: Int.MAX_VALUE }
            .take(MAX_CAST)
            .map {
                CastMember(
                    name = it.name.orEmpty().trim(),
                    character = it.character?.trim()?.takeIf { c -> c.isNotEmpty() },
                    profilePath = it.profilePath?.takeIf { p -> p.isNotBlank() }
                )
            }

    /** Up to two letters: first letters of the first and last words. */
    fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val letters = when (words.size) {
            0 -> ""
            1 -> words[0].take(1)
            else -> words.first().take(1) + words.last().take(1)
        }
        return letters.uppercase()
    }

    /** A YouTube trailer, official first and then the newest; else a teaser by the same order; else null. */
    fun trailer(videos: List<TmdbVideoDto>): Trailer? =
        pick(videos, "Trailer") ?: pick(videos, "Teaser")

    private fun pick(videos: List<TmdbVideoDto>, type: String): Trailer? =
        videos
            .filter { it.site == "YouTube" && it.type == type && !it.key.isNullOrBlank() }
            .sortedWith(
                compareByDescending<TmdbVideoDto> { it.official == true }
                    .thenByDescending { it.publishedAt ?: "" }
            )
            .firstOrNull()
            ?.let { Trailer(it.key.orEmpty(), it.name?.takeIf { n -> n.isNotBlank() } ?: type) }

    /** `/similar` is asked for only when the appended recommendations came back empty. */
    fun needsSimilarFallback(appended: List<TmdbRelatedDto>?): Boolean = appended.isNullOrEmpty()

    /** Items with a poster, other than [currentId] and without repeats, at most [MAX_RECOMMENDATIONS]. */
    fun recommendations(results: List<TmdbRelatedDto>, currentId: Int): List<RelatedTitle> =
        results
            .asSequence()
            .filter { it.id != currentId && !it.posterPath.isNullOrBlank() }
            .distinctBy { it.id }
            .mapNotNull { item ->
                val title = (item.title ?: item.name)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                RelatedTitle(
                    id = item.id,
                    title = title,
                    posterPath = item.posterPath,
                    rating = item.voteAverage,
                    year = dateOf(item.releaseDate ?: item.firstAirDate)?.take(4)
                )
            }
            .take(MAX_RECOMMENDATIONS)
            .toList()
}
