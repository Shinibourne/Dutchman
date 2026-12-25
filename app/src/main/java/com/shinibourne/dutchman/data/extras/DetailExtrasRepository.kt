package com.shinibourne.dutchman.data.extras

import com.shinibourne.dutchman.data.api.NetworkClient
import com.shinibourne.dutchman.data.api.TmdbExtrasApi
import com.shinibourne.dutchman.data.model.TmdbExtrasDto
import com.shinibourne.dutchman.data.model.TmdbRelatedDto
import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/** What one `{movie|tv}/{id}` call with the extras appended gives. [collectionId] is set for films in a collection. */
data class DetailExtras(
    val cast: List<CastMember>,
    val trailer: Trailer?,
    val similar: List<RelatedTitle>,
    val collectionId: Int?
)

/**
 * Loads the detail pages' extras and keeps them per id for the session, so going back and forth does not refetch.
 * Failures are not cached.
 */
class DetailExtrasRepository(
    private val api: TmdbExtrasApi = NetworkClient.tmdbExtrasApi,
    private val today: () -> String = { SourceEmptyState.today() }
) {
    private val movies = ConcurrentHashMap<Int, DetailExtras>()
    private val shows = ConcurrentHashMap<Int, DetailExtras>()
    private val sagas = ConcurrentHashMap<Int, List<SagaPart>>()

    suspend fun movie(id: Int): DetailExtras =
        movies[id] ?: build(id, api.getMovieExtras(id)) { api.getMovieSimilar(id).results }.also { movies[id] = it }

    suspend fun tv(id: Int): DetailExtras =
        shows[id] ?: build(id, api.getTvExtras(id)) { api.getTvSimilar(id).results }.also { shows[id] = it }

    /** The saga of the film [movieId] in collection [collectionId]; empty when it has fewer than two parts. */
    suspend fun saga(collectionId: Int, movieId: Int): List<SagaPart> {
        val cached = sagas[collectionId]
        // The current flag depends on the page it is shown on, so only the parts are shared.
        val parts = cached ?: DetailExtrasPolicy.saga(api.getCollection(collectionId).parts, -1, today())
            .also { sagas[collectionId] = it }
        return parts.map { it.copy(current = it.id == movieId) }
    }

    private suspend fun build(id: Int, dto: TmdbExtrasDto, similar: suspend () -> List<TmdbRelatedDto>): DetailExtras {
        val appended = dto.recommendations?.results
        val source = if (DetailExtrasPolicy.needsSimilarFallback(appended)) {
            try {
                similar()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
        } else {
            appended.orEmpty()
        }
        return DetailExtras(
            cast = DetailExtrasPolicy.cast(dto.credits?.cast.orEmpty()),
            trailer = DetailExtrasPolicy.trailer(dto.videos?.results.orEmpty()),
            similar = DetailExtrasPolicy.recommendations(source, id),
            collectionId = dto.belongsToCollection?.id
        )
    }

    companion object {
        /** One per process, so every detail page shares the session cache. */
        val shared: DetailExtrasRepository by lazy { DetailExtrasRepository() }
    }
}
