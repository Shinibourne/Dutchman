package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shinibourne.dutchman.data.asia.AsiaChip
import com.shinibourne.dutchman.data.asia.AsiaMedia
import com.shinibourne.dutchman.data.asia.AsiaRow
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.presentation.viewmodel.AsiaRowState
import com.shinibourne.dutchman.presentation.viewmodel.AsiaViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AsiaTab(
    onMovieClick: (Int) -> Unit,
    onTvClick: (Int) -> Unit,
    onPlay: (LibraryKind, Int) -> Unit,
    viewModel: AsiaViewModel = viewModel()
) {
    val state by viewModel.state.collectAsState()
    val onClick = if (state.media == AsiaMedia.MOVIE) onMovieClick else onTvClick
    var seeAll by rememberSaveable { mutableStateOf<AsiaRow?>(null) }
    // "See all" replaces the rows; this keeps how far each one was swiped for the way back.
    val views = rememberSaveableStateHolder()
    val listState = rememberLazyListState()

    fun rowState(row: AsiaRow) = state.rows[row] ?: AsiaRowState(loading = true)

    seeAll?.let { row ->
        PosterGrid(
            title = "${row.label} • ${state.chip.label} • ${state.media.label}",
            row = rowState(row).toPosterRow(),
            onClick = onClick,
            onLoadMore = { viewModel.loadMore(row) },
            onBack = { seeAll = null }
        )
        return
    }

    views.SaveableStateProvider("rows") {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "hero") {
                val popular = rowState(AsiaRow.POPULAR)
                val featured = HeroPick.of(popular.items) { it.backdropPath != null }
                HeroSlot(
                    hero = featured?.let {
                        HeroTitle(it.title, (it.backdropPath ?: it.posterPath)?.let { path -> "$TMDB_BACKDROP_BASE_URL$path" })
                    },
                    loading = popular.loading,
                    onPlay = {
                        val kind = if (state.media == AsiaMedia.MOVIE) LibraryKind.MOVIE else LibraryKind.TV
                        featured?.let { onPlay(kind, it.id) }
                    },
                    onOpen = { featured?.let { onClick(it.id) } }
                )
            }
            item(key = "filters") {
                Column {
                    ChipLine {
                        AsiaChip.entries.forEach { chip ->
                            FilterChip(
                                selected = chip == state.chip,
                                onClick = { viewModel.select(chip = chip) },
                                label = { Text(chip.label) }
                            )
                        }
                    }
                    ChipLine {
                        AsiaMedia.entries.forEach { media ->
                            FilterChip(
                                selected = media == state.media,
                                onClick = { viewModel.select(media = media) },
                                label = { Text(media.label) }
                            )
                        }
                    }
                }
            }
            AsiaRow.entries.forEach { row ->
                item(key = row.name) {
                    // A new filter starts the row at the beginning again.
                    key(state.chip, state.media) {
                        PosterRowSection(
                            title = row.label,
                            row = rowState(row).toPosterRow(),
                            onClick = onClick,
                            onLoadMore = { viewModel.loadMore(row) },
                            onSeeAll = { seeAll = row }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChipLine(content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) { content() }
}

private fun AsiaRowState.toPosterRow(): PosterRow = PosterRow(
    posters = items.map { item ->
        Poster(item.id, item.title, item.originalTitle, item.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" }, item.voteAverage)
    },
    page = page,
    loading = loading,
    error = error,
    hasMore = hasMore
)
