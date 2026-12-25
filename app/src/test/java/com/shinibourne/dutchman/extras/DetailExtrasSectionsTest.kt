package com.shinibourne.dutchman.extras

import com.shinibourne.dutchman.data.extras.DetailExtras
import com.shinibourne.dutchman.data.extras.RelatedTitle
import com.shinibourne.dutchman.data.extras.SagaPart
import com.shinibourne.dutchman.presentation.state.DetailExtrasSections
import com.shinibourne.dutchman.presentation.state.Section
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DetailExtrasSectionsTest {
    private fun related(id: Int) = RelatedTitle(id, "T$id", "/p$id.jpg", null, null)
    private fun part(id: Int) = SagaPart(id, "S$id", "/s$id.jpg", current = id == 2, coming = null)

    @Test fun similarSkipsFilmsAlreadyInTheSaga() = runTest {
        val sections = DetailExtrasSections(
            scope = this,
            fetch = { DetailExtras(emptyList(), null, listOf(related(1), related(3), related(9)), collectionId = 5) },
            loadSaga = { listOf(part(1), part(2), part(3)) }
        )
        sections.start()
        advanceUntilIdle()
        assertEquals(listOf(9), (sections.similar.value as Section.Ready).items.map { it.id })
    }

    @Test fun similarHidesWhenTheSagaCoversAllOfIt() = runTest {
        val sections = DetailExtrasSections(
            scope = this,
            fetch = { DetailExtras(emptyList(), null, listOf(related(1), related(3)), collectionId = 5) },
            loadSaga = { listOf(part(1), part(2), part(3)) }
        )
        sections.start()
        advanceUntilIdle()
        assertEquals(Section.Hidden, sections.similar.value)
    }
}
