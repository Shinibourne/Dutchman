package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.LibraryStore
import com.shinibourne.dutchman.presentation.viewmodel.HomeRow
import com.shinibourne.dutchman.presentation.viewmodel.HomeRowState
import com.shinibourne.dutchman.presentation.viewmodel.HomeViewModel

/** The Movies or TV tab: hero banner over the poster rows. */
@Composable
fun CatalogTab(
    tv: Boolean,
    onClick: (Int) -> Unit,
    onPlay: (Int) -> Unit,
    viewModel: HomeViewModel,
    /** Opens a library title by kind. When set, "Continue the voyage" and "Your stash" show above the poster rows. */
    onLibraryClick: ((LibraryKind, Int) -> Unit)? = null
) {
    // Keyed so each tab has its own scroll position and "See all".
    key(tv) {
        val context = LocalContext.current
        val states by viewModel.rows.collectAsState()
        var seeAll by rememberSaveable(key = "seeAll-$tv") { mutableStateOf<HomeRow?>(null) }
        var seeAllLibrary by rememberSaveable(key = "seeAllLibrary-$tv") { mutableStateOf<LibraryList?>(null) }
        // "See all" replaces the rows; this keeps how far each one was swiped for the way back.
        val views = rememberSaveableStateHolder()
        val listState = rememberLazyListState()
        val rows = HomeRow.entries.filter { it.tv == tv }
        val library = remember { LibraryStore.get(context) }
        val history by library.history.collectAsState(initial = null)
        val stash by library.stash.collectAsState(initial = null)
        fun state(row: HomeRow) = states[row] ?: HomeRowState(loading = true)

        val open = seeAll
        if (open != null) {
            PosterGrid(
                title = open.label,
                row = state(open).toPosterRow(),
                onClick = onClick,
                onLoadMore = { viewModel.loadMore(open) },
                onBack = { seeAll = null }
            )
        } else if (onLibraryClick != null && seeAllLibrary == LibraryList.CONTINUE) {
            ContinueGrid(
                history = history,
                onOpen = { onLibraryClick(it.kind, it.id) },
                onRemove = { library.removeFromContinueAsync(it.kind, it.id) },
                onBack = { seeAllLibrary = null }
            )
        } else if (onLibraryClick != null && seeAllLibrary == LibraryList.STASH) {
            StashGrid(
                stash = stash,
                onOpen = { onLibraryClick(it.kind, it.id) },
                onBack = { seeAllLibrary = null }
            )
        } else {
            views.SaveableStateProvider("rows") {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item(key = "hero") {
                        val trending = state(rows.first())
                        val featured = HeroPick.of(trending.items) { it.backdropPath != null }
                        HeroSlot(
                            hero = featured?.let { HeroTitle(it.title, it.backdropPath?.let { path -> "$TMDB_BACKDROP_BASE_URL$path" }) },
                            loading = trending.loading,
                            onPlay = { featured?.let { onPlay(it.id) } },
                            onOpen = { featured?.let { onClick(it.id) } }
                        )
                    }
                    if (onLibraryClick != null) {
                        val started = history.orEmpty()
                        val saved = stash.orEmpty()
                        if (started.isNotEmpty()) {
                            item(key = "library-continue") {
                                ContinueRow(
                                    history = started,
                                    onOpen = { onLibraryClick(it.kind, it.id) },
                                    onRemove = { library.removeFromContinueAsync(it.kind, it.id) },
                                    onSeeAll = { seeAllLibrary = LibraryList.CONTINUE }
                                )
                            }
                        }
                        if (saved.isNotEmpty()) {
                            item(key = "library-stash") {
                                StashRow(
                                    stash = saved,
                                    onOpen = { onLibraryClick(it.kind, it.id) },
                                    onSeeAll = { seeAllLibrary = LibraryList.STASH }
                                )
                            }
                        }
                    }
                    rows.forEach { row ->
                        item(key = row.name) {
                            PosterRowSection(
                                title = row.label,
                                row = state(row).toPosterRow(),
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
}

private fun HomeRowState.toPosterRow(): PosterRow = PosterRow(
    posters = items.map {
        Poster(it.id, it.title, null, it.posterPath?.let { path -> "$TMDB_IMAGE_BASE_URL$path" }, it.voteAverage)
    },
    page = page,
    loading = loading,
    error = error,
    hasMore = hasMore
)
