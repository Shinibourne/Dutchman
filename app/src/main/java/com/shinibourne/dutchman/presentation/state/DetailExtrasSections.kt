package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.extras.CastMember
import com.shinibourne.dutchman.data.extras.DetailExtras
import com.shinibourne.dutchman.data.extras.RelatedTitle
import com.shinibourne.dutchman.data.extras.SagaPart
import com.shinibourne.dutchman.data.extras.Trailer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One extra section of a detail page: a skeleton while [Loading], its content when [Ready], nothing when [Hidden] (error or empty). */
sealed interface Section<out T> {
    data object Loading : Section<Nothing>
    data class Ready<T>(val items: T) : Section<T>
    data object Hidden : Section<Nothing>
}

/**
 * The movie and TV pages' extra sections. [start] runs beside the page's own details, so the hero, Play button and
 * sources never wait for it; each section is published as soon as it is known. Errors hide the section quietly.
 */
class DetailExtrasSections(
    private val scope: CoroutineScope,
    private val fetch: suspend () -> DetailExtras,
    /** Loads the saga of a collection id; null for TV, which has none. */
    private val loadSaga: (suspend (collectionId: Int) -> List<SagaPart>)? = null
) {
    private val _cast = MutableStateFlow<Section<List<CastMember>>>(Section.Loading)
    val cast: StateFlow<Section<List<CastMember>>> = _cast.asStateFlow()

    private val _trailer = MutableStateFlow<Section<Trailer>>(Section.Loading)
    val trailer: StateFlow<Section<Trailer>> = _trailer.asStateFlow()

    private val _similar = MutableStateFlow<Section<List<RelatedTitle>>>(Section.Loading)
    val similar: StateFlow<Section<List<RelatedTitle>>> = _similar.asStateFlow()

    private val _saga = MutableStateFlow<Section<List<SagaPart>>>(if (loadSaga == null) Section.Hidden else Section.Loading)
    val saga: StateFlow<Section<List<SagaPart>>> = _saga.asStateFlow()

    fun start() {
        scope.launch {
            val extras = try {
                fetch()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _cast.value = extras?.cast.orEmpty().readyOrHidden()
            _trailer.value = extras?.trailer?.let { Section.Ready(it) } ?: Section.Hidden
            _similar.value = extras?.similar.orEmpty().readyOrHidden()
            val collectionId = extras?.collectionId
            if (loadSaga == null) return@launch
            if (collectionId == null) {
                _saga.value = Section.Hidden
                return@launch
            }
            val saga = try {
                loadSaga.invoke(collectionId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                emptyList()
            }
            _saga.value = saga.readyOrHidden()
            // Films already in the saga row are not repeated under "Similar voyages".
            if (saga.isNotEmpty()) {
                val inSaga = saga.map { it.id }.toSet()
                _similar.value = extras?.similar.orEmpty().filter { it.id !in inSaga }.readyOrHidden()
            }
        }
    }

    private fun <T> List<T>.readyOrHidden(): Section<List<T>> =
        if (isEmpty()) Section.Hidden else Section.Ready(this)
}
