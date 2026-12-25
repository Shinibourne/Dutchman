package com.shinibourne.dutchman.search

import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.data.search.SearchHit
import com.shinibourne.dutchman.data.search.SearchKind
import com.shinibourne.dutchman.data.search.SearchResults
import com.shinibourne.dutchman.data.search.Section
import com.shinibourne.dutchman.presentation.state.SearchCoordinator
import com.shinibourne.dutchman.presentation.state.SearchPhase
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchCoordinatorTest {

    private val queries = mutableListOf<String>()

    private fun answer(query: String) =
        SearchResults(Section(listOf(SearchHit(SearchKind.MOVIE, 1, query, null, null, null))))

    @Test
    fun searchesOnlyAfterTypingPausesFor400ms() = runTest {
        val coordinator = SearchCoordinator(backgroundScope, { queries.add(it); answer(it) })
        coordinator.onQueryChange("ab")
        advanceTimeBy(399)
        runCurrent()
        assertTrue(queries.isEmpty())

        coordinator.onQueryChange("abc") // another keystroke restarts the wait
        advanceTimeBy(399)
        runCurrent()
        assertTrue(queries.isEmpty())

        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf("abc"), queries)
        val phase = coordinator.state.value.phase as SearchPhase.Done
        assertEquals("abc", phase.query)
    }

    @Test
    fun queriesUnderTwoCharactersNeverSearch() = runTest {
        val coordinator = SearchCoordinator(backgroundScope, { queries.add(it); answer(it) })
        coordinator.onQueryChange("a")
        advanceTimeBy(1_000)
        runCurrent()
        coordinator.onQueryChange("  a ")
        advanceTimeBy(1_000)
        runCurrent()
        coordinator.submit()
        runCurrent()
        assertTrue(queries.isEmpty())
        assertEquals(SearchPhase.Idle, coordinator.state.value.phase)
    }

    @Test
    fun shortQueryAfterResultsDropsBackToIdleAndCancelsThePendingSearch() = runTest {
        val coordinator = SearchCoordinator(backgroundScope, { queries.add(it); answer(it) })
        coordinator.onQueryChange("dune")
        advanceTimeBy(400)
        runCurrent()
        assertTrue(coordinator.state.value.phase is SearchPhase.Done)

        coordinator.onQueryChange("dun")
        coordinator.onQueryChange("d") // before the wait is over
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(listOf("dune"), queries)
        assertEquals(SearchPhase.Idle, coordinator.state.value.phase)
    }

    @Test
    fun searchNowAndSubmitDoNotWait() = runTest {
        val coordinator = SearchCoordinator(backgroundScope, { queries.add(it); answer(it) })
        coordinator.searchNow("  one   piece ")
        runCurrent()
        assertEquals(listOf("one piece"), queries)

        coordinator.onQueryChange("naruto")
        coordinator.submit()
        runCurrent()
        assertEquals(listOf("one piece", "naruto"), queries)
    }

    @Test
    fun changingTheQueryCancelsTheRequestInFlight() = runTest {
        val gate = CompletableDeferred<Unit>()
        var firstCancelled = false
        val coordinator = SearchCoordinator(backgroundScope, { query ->
            queries.add(query)
            if (query == "first") {
                try {
                    gate.await()
                } catch (e: CancellationException) {
                    firstCancelled = true
                    throw e
                }
            }
            answer(query)
        })
        coordinator.searchNow("first")
        runCurrent()
        assertEquals(SearchPhase.Loading, coordinator.state.value.phase)

        coordinator.searchNow("second")
        runCurrent()
        assertTrue(firstCancelled)
        assertEquals("second", (coordinator.state.value.phase as SearchPhase.Done).query)

        gate.complete(Unit) // the cancelled request must not overwrite the newer answer
        runCurrent()
        assertEquals("second", (coordinator.state.value.phase as SearchPhase.Done).query)
    }

    @Test
    fun anUnexpectedFailureBecomesAFailedPhaseThatRetryCanLeave() = runTest {
        var fail = true
        val coordinator = SearchCoordinator(backgroundScope, { query ->
            if (fail) throw IOException("boom")
            answer(query)
        })
        coordinator.searchNow("dune")
        runCurrent()
        assertEquals(SearchPhase.Failed("boom"), coordinator.state.value.phase)

        fail = false
        coordinator.submit()
        runCurrent()
        assertTrue(coordinator.state.value.phase is SearchPhase.Done)
    }

    @Test
    fun changingTheFilterDoesNotSearchAgain() = runTest {
        val coordinator = SearchCoordinator(
            backgroundScope, { queries.add(it); answer(it) }, initialFilter = SearchFilter.ANIME
        )
        assertEquals(SearchFilter.ANIME, coordinator.state.value.filter)
        coordinator.searchNow("dune")
        runCurrent()
        coordinator.setFilter(SearchFilter.TV)
        runCurrent()
        assertEquals(listOf("dune"), queries)
        assertEquals(SearchFilter.TV, coordinator.state.value.filter)
    }
}
