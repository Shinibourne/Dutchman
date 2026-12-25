package com.shinibourne.dutchman.presentation.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.api.NetworkClient
import com.shinibourne.dutchman.data.asia.AsiaChip
import com.shinibourne.dutchman.data.asia.AsiaMedia
import com.shinibourne.dutchman.data.asia.AsiaRepository
import com.shinibourne.dutchman.data.asia.AsiaRow
import com.shinibourne.dutchman.data.asia.AsiaTitle
import com.shinibourne.dutchman.data.asia.PrefsKeywordCache
import com.shinibourne.dutchman.presentation.state.LoadErrors
import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class AsiaRowState(
    val items: List<AsiaTitle> = emptyList(),
    /** Last page loaded. */
    val page: Int = 0,
    val totalPages: Int = 1,
    val loading: Boolean = false,
    val error: String? = null
) {
    val hasMore: Boolean get() = page < totalPages
}

data class AsiaState(
    val chip: AsiaChip = AsiaChip.ALL,
    val media: AsiaMedia = AsiaMedia.MOVIE,
    val rows: Map<AsiaRow, AsiaRowState> = emptyMap()
)

class AsiaViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AsiaRepository(NetworkClient.asiaApi, PrefsKeywordCache(application))

    private val _state = MutableStateFlow(AsiaState())
    val state: StateFlow<AsiaState> = _state.asStateFlow()

    private val jobs = mutableMapOf<AsiaRow, Job>()

    init {
        reload()
    }

    fun select(chip: AsiaChip = _state.value.chip, media: AsiaMedia = _state.value.media) {
        if (chip == _state.value.chip && media == _state.value.media) return
        _state.value = AsiaState(chip, media)
        reload()
    }

    private fun reload() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        AsiaRow.entries.forEach(::loadMore)
    }

    /** Loads the next page of [row]; does nothing while one is loading or after the last. Also the retry. */
    fun loadMore(row: AsiaRow) {
        val current = _state.value
        val before = current.rows[row] ?: AsiaRowState()
        if (before.loading || !before.hasMore) return
        update(row) { before.copy(loading = true, error = null) }
        jobs[row] = viewModelScope.launch {
            val after = try {
                val page = repository.load(current.media, current.chip, row, before.page + 1, SourceEmptyState.today())
                before.copy(
                    // TMDB pages can overlap, and list keys must be unique.
                    items = (before.items + page.items).distinctBy { it.id },
                    page = page.page,
                    totalPages = page.totalPages,
                    error = null
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                before.copy(error = LoadErrors.message(e, "TMDB", "Failed to load titles"))
            }
            update(row) { after.copy(loading = false) }
        }
    }

    private fun update(row: AsiaRow, state: () -> AsiaRowState) {
        _state.update { it.copy(rows = it.rows + (row to state())) }
    }
}
