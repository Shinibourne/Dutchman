package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.tileSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import com.shinibourne.dutchman.ui.image.PrefetchPosters
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.data.browse.BrowseFilters
import com.shinibourne.dutchman.data.browse.BrowseSort
import com.shinibourne.dutchman.data.browse.BrowseType
import com.shinibourne.dutchman.data.browse.Decade
import com.shinibourne.dutchman.data.browse.TmdbGenres
import com.shinibourne.dutchman.data.search.SearchHit
import com.shinibourne.dutchman.presentation.state.BrowseState
import com.shinibourne.dutchman.presentation.state.UiState
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.theme.Gold

/** Material's "tune" sliders; the core icon set this app ships doesn't include it. */
private val TuneIcon: ImageVector by lazy {
    materialIcon(name = "Filled.Tune") {
        materialPath {
            moveTo(3f, 17f); verticalLineToRelative(2f); horizontalLineToRelative(6f); verticalLineToRelative(-2f); close()
            moveTo(3f, 5f); verticalLineToRelative(2f); horizontalLineToRelative(10f); verticalLineTo(5f); close()
            moveTo(13f, 21f); verticalLineToRelative(-2f); horizontalLineToRelative(8f); verticalLineToRelative(-2f)
            horizontalLineToRelative(-8f); verticalLineToRelative(-2f); horizontalLineToRelative(-2f)
            verticalLineToRelative(6f); close()
            moveTo(7f, 9f); verticalLineToRelative(2f); horizontalLineTo(3f); verticalLineToRelative(2f)
            horizontalLineToRelative(4f); verticalLineToRelative(2f); horizontalLineToRelative(2f); verticalLineTo(9f); close()
            moveTo(21f, 13f); verticalLineToRelative(-2f); horizontalLineTo(11f); verticalLineToRelative(2f); close()
            moveTo(15f, 9f); horizontalLineToRelative(2f); verticalLineTo(7f); horizontalLineToRelative(4f)
            verticalLineTo(5f); horizontalLineToRelative(-4f); verticalLineTo(3f); horizontalLineToRelative(-2f); close()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GoldChip(selected: Boolean, label: String, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.18f),
            selectedLabelColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
internal fun FiltersButton(active: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Box {
            Icon(TuneIcon, contentDescription = if (active) "Filters (on)" else "Filters")
            if (active) {
                Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(Gold, CircleShape))
            }
        }
    }
}

/** The filters in force, each removable. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SelectedFilters(filters: BrowseFilters, onChange: (BrowseFilters) -> Unit) {
    val chips = buildList {
        filters.type?.let { add(it.label to filters.copy(type = null)) }
        filters.genres.sorted().forEach { add(it to filters.copy(genres = filters.genres - it)) }
        filters.decade?.let { add(it.label to filters.copy(decade = null)) }
        if (filters.sort != BrowseSort.POPULAR) add(filters.sort.label to filters.copy(sort = BrowseSort.POPULAR))
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(chips, key = { it.first }) { (label, without) ->
            InputChip(
                selected = false,
                onClick = { onChange(without) },
                label = { Text(label) },
                trailingIcon = {
                    Icon(Icons.Default.Close, contentDescription = "Remove $label", modifier = Modifier.size(16.dp))
                }
            )
        }
    }
}

/** "Browse by genre": quick entry from the empty search screen. */
@Composable
internal fun GenreRow(names: List<String>, onClick: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text("Browse by genre", style = sectionTitleStyle(), modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(names) { GoldChip(selected = false, label = it, onClick = { onClick(it) }) }
        }
    }
}

@Composable
internal fun BrowseGrid(browse: BrowseState, onLoadMore: () -> Unit, onOpen: (SearchHit) -> Unit) {
    val state = rememberLazyGridState()
    val count = browse.items.size
    val nearEnd by remember(count) {
        derivedStateOf { isNearEnd(state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1, count) }
    }
    // An error waits for the Retry button.
    LaunchedEffect(nearEnd, browse.page, browse.loading) {
        if (nearEnd && !browse.loading && browse.error == null && browse.hasMore) onLoadMore()
    }
    PrefetchPosters(browse.items.map { it.imageUrl }) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(tileSize().gridMinDp.dp),
        state = state,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(browse.items, key = { "${it.kind}-${it.id}" }) { hit ->
            PosterTile(Poster(hit.id, hit.title, hit.subtitle, hit.imageUrl), onClick = { onOpen(hit) }, fill = true)
        }
        // No key: while the first page loads this item is the only one, and a keyed item keeps the scroll anchored
        // to itself, so the grid opened scrolled down to it, mid-list (device report).
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(modifier = Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val error = browse.error
                when {
                    browse.loading -> CircularProgressIndicator()
                    error != null -> {
                        Text(error, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = onLoadMore) { Text("Retry") }
                    }
                    browse.items.isEmpty() && browse.request != null -> {
                        Text("Nothing found.")
                        if (browse.hasMore) TextButton(onClick = onLoadMore) { Text("Keep looking") }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun FilterSheet(
    initial: BrowseFilters,
    genres: UiState<TmdbGenres>,
    onRetryGenres: () -> Unit,
    onApply: (BrowseFilters) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(initial) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Background
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            Column(modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                SheetSection("Type") {
                    BrowseType.entries.forEach { type ->
                        GoldChip(draft.type == type, type.label) {
                            // Genre names differ by type; keep the ones the new type also has.
                            val next = if (draft.type == type) null else type
                            val offered = offeredGenres(next, genres)
                            draft = draft.copy(
                                type = next,
                                genres = offered?.let { draft.genres.intersect(it.toSet()) } ?: draft.genres
                            )
                        }
                    }
                }
                SheetSection("Genre") {
                    val names = offeredGenres(draft.type, genres)
                    when {
                        names != null -> names.forEach { name ->
                            GoldChip(name in draft.genres, name) {
                                draft = draft.copy(
                                    genres = if (name in draft.genres) draft.genres - name else draft.genres + name
                                )
                            }
                        }
                        genres is UiState.Error -> {
                            Text(genres.message, color = MaterialTheme.colorScheme.error)
                            TextButton(onClick = onRetryGenres) { Text("Retry") }
                        }
                        else -> CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    }
                }
                SheetSection("Decade") {
                    Decade.entries.forEach { decade ->
                        GoldChip(draft.decade == decade, decade.label) {
                            draft = draft.copy(decade = if (draft.decade == decade) null else decade)
                        }
                    }
                }
                SheetSection("Sort") {
                    BrowseSort.entries.forEach { sort ->
                        GoldChip(draft.sort == sort, sort.label) { draft = draft.copy(sort = sort) }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = { draft = BrowseFilters() }) { Text("Reset") }
                Button(onClick = { onApply(draft) }) { Text("Show results") }
            }
        }
    }
}

/** Null while TMDB's lists aren't there. */
private fun offeredGenres(type: BrowseType?, genres: UiState<TmdbGenres>): List<String>? =
    if (type == BrowseType.ANIME) TmdbGenres.ANIME_GENRES
    else (genres as? UiState.Success)?.data?.names(type)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SheetSection(title: String, content: @Composable () -> Unit) {
    Text(title, style = sectionTitleStyle(), modifier = Modifier.padding(top = 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}
