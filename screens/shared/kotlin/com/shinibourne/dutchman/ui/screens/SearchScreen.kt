package com.shinibourne.dutchman.ui.screens

import androidx.lifecycle.createSavedStateHandle
import com.shinibourne.dutchman.ui.tileSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import com.shinibourne.dutchman.ui.image.PrefetchPosters
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shinibourne.dutchman.data.browse.BrowseType
import com.shinibourne.dutchman.data.browse.SearchNarrowing
import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.data.search.SearchHit
import com.shinibourne.dutchman.data.search.SearchKind
import com.shinibourne.dutchman.data.search.SearchRules
import com.shinibourne.dutchman.data.search.SearchView
import com.shinibourne.dutchman.presentation.state.SearchPhase
import com.shinibourne.dutchman.presentation.state.UiState
import com.shinibourne.dutchman.presentation.viewmodel.SearchViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onMovieClick: (Int) -> Unit,
    onTvClick: (Int) -> Unit,
    onAnimeClick: (Int) -> Unit,
    viewModel: SearchViewModel = viewModel { SearchViewModel(createSavedStateHandle()) }
) {
    val state by viewModel.state.collectAsState()
    val recents by viewModel.recentSearches.collectAsState()
    val filters by viewModel.filters.collectAsState()
    val genresState by viewModel.genres.collectAsState()
    val browse by viewModel.browse.collectAsState()
    val genres = (genresState as? UiState.Success)?.data
    // Hoisted above the phase switch: results keep their place across a detail page, and reset only for a new search.
    val resultsState = rememberGridStateForKey("${state.query}|${state.filter}|$filters")
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    // Only the first time in: coming back from a result shouldn't pop the keyboard up again.
    var focusOnEntry by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (focusOnEntry) {
            focusOnEntry = false
            runCatching { focusRequester.requestFocus() }
            keyboard?.show()
        }
    }

    val openHit: (SearchHit) -> Unit = { hit ->
        keyboard?.hide()
        viewModel.onResultOpened()
        when (hit.kind) {
            SearchKind.MOVIE -> onMovieClick(hit.id)
            SearchKind.TV -> onTvClick(hit.id)
            SearchKind.ANIME -> onAnimeClick(hit.id)
        }
    }

    Scaffold(
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(end = 8.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                TextField(
                    value = state.query,
                    onValueChange = viewModel::onQueryChange,
                    placeholder = { Text("Search movies, TV, anime") },
                    singleLine = true,
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(onClick = viewModel::clearQuery) {
                                Icon(Icons.Default.Close, contentDescription = "Clear")
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        viewModel.submit()
                        keyboard?.hide()
                    }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent
                    ),
                    modifier = Modifier.weight(1f).focusRequester(focusRequester)
                )
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SearchFilter.entries.forEach { filter ->
                        // Asia has no chip of its own, so none is lit while it is selected.
                        GoldChip(
                            selected = state.filter == filter && filters.type != BrowseType.ASIA,
                            label = filter.label,
                            onClick = { viewModel.setFilter(filter) }
                        )
                    }
                }
                FiltersButton(
                    active = filters.isActive,
                    onClick = {
                        keyboard?.hide()
                        viewModel.loadGenres()
                        sheetOpen = true
                    }
                )
            }
            if (filters.isActive) SelectedFilters(filters, viewModel::applyFilters)
            when (val phase = state.phase) {
                is SearchPhase.Loading -> Box(
                    modifier = Modifier.fillMaxSize().padding(top = 48.dp),
                    contentAlignment = Alignment.TopCenter
                ) { CircularProgressIndicator(modifier = Modifier.width(32.dp)) }

                is SearchPhase.Failed -> MessageWithRetry(phase.message, viewModel::retry)

                is SearchPhase.Done -> {
                    val view = remember(phase, state.filter, filters, genres) {
                        SearchNarrowing.apply(phase.results.view(state.filter), filters, genres)
                    }
                    val error = view.error
                    when {
                        error != null -> MessageWithRetry(error, viewModel::retry)
                        view.isEmpty -> Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            view.notice?.let { Notice(it) }
                            if (filters.narrowsSearch) Notice("Filtered results")
                            Text("No treasure found for '${phase.query}'")
                        }
                        else -> ResultsGrid(view, filters.narrowsSearch, resultsState, openHit)
                    }
                }

                is SearchPhase.Idle ->
                    if (state.query.isBlank() && filters.isActive) {
                        // New filters start at the top; coming back from a title keeps the place.
                        key(browse.request) { BrowseGrid(browse, viewModel::loadMoreBrowse, openHit) }
                    } else if (state.query.isBlank()) {
                        Column {
                            genres?.let { GenreRow(it.names(null), viewModel::browseGenre) }
                            RecentSearchList(
                                recents = recents,
                                onSearch = viewModel::searchRecent,
                                onRemove = viewModel::removeRecent,
                                onClear = viewModel::clearRecents
                            )
                        }
                    } else {
                        Text(
                            "Type at least ${SearchRules.MIN_LENGTH} characters.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
            }
        }
    }

    if (sheetOpen) {
        FilterSheet(
            // The sheet opens on the type being looked at.
            initial = filters.effective(state.filter),
            genres = genresState,
            onRetryGenres = viewModel::loadGenres,
            onApply = {
                sheetOpen = false
                viewModel.applyFilters(it)
            },
            onDismiss = { sheetOpen = false }
        )
    }
}

@Composable
private fun ResultsGrid(view: SearchView, filtered: Boolean, state: LazyGridState, onOpen: (SearchHit) -> Unit) {
    // Lines up with the grid's item indices: null for the notices and headers.
    val urls = remember(view, filtered) {
        buildList<String?> {
            if (filtered) add(null)
            if (view.notice != null) add(null)
            view.groups.forEach { group ->
                if (group.title != null) add(null)
                group.hits.forEach { add(it.imageUrl) }
            }
        }
    }
    PrefetchPosters(urls) { state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
    LazyVerticalGrid(
        state = state,
        columns = GridCells.Adaptive(tileSize().gridMinDp.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (filtered) {
            item(key = "filtered", span = { GridItemSpan(maxLineSpan) }) { Notice("Filtered results") }
        }
        view.notice?.let { notice ->
            item(key = "notice", span = { GridItemSpan(maxLineSpan) }) { Notice(notice) }
        }
        view.groups.forEach { group ->
            group.title?.let { title ->
                item(key = "header-$title", span = { GridItemSpan(maxLineSpan) }) {
                    Text(title, style = sectionTitleStyle())
                }
            }
            // The same number can be a movie, a show and an anime, so the kind is part of the key.
            items(group.hits, key = { "${it.kind}-${it.id}" }) { hit ->
                PosterTile(
                    poster = Poster(hit.id, hit.title, hit.subtitle, hit.imageUrl),
                    onClick = { onOpen(hit) },
                    fill = true
                )
            }
        }
    }
}

@Composable
private fun Notice(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

@Composable
private fun MessageWithRetry(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(message, color = MaterialTheme.colorScheme.error)
        Spacer(modifier = Modifier.padding(4.dp))
        Button(onClick = onRetry) { Text("Retry") }
    }
}

@Composable
private fun RecentSearchList(
    recents: List<String>,
    onSearch: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit
) {
    if (recents.isEmpty()) {
        Text(
            "Search movies, TV shows and anime.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(16.dp)
        )
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        item(key = "recent-header") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Recent searches", style = sectionTitleStyle(), modifier = Modifier.weight(1f))
                TextButton(onClick = onClear) { Text("Clear", fontSize = 13.sp) }
            }
        }
        items(recents, key = { "recent-$it" }) { query ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSearch(query) }
                    .padding(start = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Default.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.width(16.dp))
                Text(query, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                IconButton(onClick = { onRemove(query) }) {
                    Icon(Icons.Default.Close, contentDescription = "Remove $query")
                }
            }
        }
    }
}
