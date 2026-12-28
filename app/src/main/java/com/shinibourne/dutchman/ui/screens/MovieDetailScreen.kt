package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.isTwoPane
import com.shinibourne.dutchman.ui.theme.Background
import androidx.compose.foundation.background
import com.shinibourne.dutchman.ui.image.ImageUrls
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.asia.AsianOrigin
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.LibraryStore
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.data.playback.ResumeStore
import com.shinibourne.dutchman.data.playback.SourcesRequest
import com.shinibourne.dutchman.presentation.state.DetailsMeta
import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import com.shinibourne.dutchman.presentation.state.UiState
import com.shinibourne.dutchman.presentation.viewmodel.MovieDetailViewModel

@Composable
fun MovieDetailScreen(
    viewModel: MovieDetailViewModel,
    onBackClick: () -> Unit,
    onStreamClick: (TorrentOption) -> Unit,
    onResumeClick: (ResumeEntry) -> Unit = {},
    onMovieClick: (Int) -> Unit = {},
    /** Acts as if Play was pressed once the page has loaded ("Set sail"). */
    playOnOpen: Boolean = false,
    /**
     * A stream is starting without the sources sheet (Resume, Next in a pack). A sheet left open from the episode before
     * would cover the "Starting stream" dialog.
     */
    closeSources: Boolean = false,
    sourcesRequest: SourcesRequest? = null,
    onSourcesRequestHandled: () -> Unit = {}
) {
    val twoPane = isTwoPane()
    val pageScroll = rememberScrollState()
    val detailState by viewModel.detailState.collectAsState()
    val streamState by viewModel.streamState.collectAsState()
    val context = LocalContext.current
    // Null until the store has been read.
    val resumeEntries by remember { ResumeStore.get(context).entries }
        .collectAsState(initial = null as Map<String, ResumeEntry>?)
    val library = remember { LibraryStore.get(context) }
    val stash by library.stash.collectAsState(initial = emptyList())
    // Saved, so coming back from the player lands on the source list again.
    var showSources by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(closeSources) { if (closeSources) showSources = false }
    // Saved, so it happens once: not again after coming back from the player.
    var playPending by rememberSaveable { mutableStateOf(playOnOpen) }
    LaunchedEffect(sourcesRequest) {
        if (sourcesRequest != null) {
            viewModel.resolveStream()
            showSources = true
            onSourcesRequestHandled()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Background)) {
        when (val state = detailState) {
            is UiState.Idle, is UiState.Loading -> {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            }
            is UiState.Error -> {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(text = state.message, color = MaterialTheme.colorScheme.error)
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(onClick = { viewModel.loadMovieDetails() }) {
                        Text("Retry")
                    }
                }
            }
            is UiState.Success -> {
                val movie = state.data
                val resume = resumeEntries.orEmpty()[viewModel.movieId.toString()]?.takeIf(ResumePolicy::shouldOffer)
                val play = {
                    if (resume != null && resume.infoHash.isNotBlank()) {
                        onResumeClick(resume)
                    } else {
                        viewModel.resolveStream()
                        showSources = true
                    }
                }
                LaunchedEffect(resumeEntries != null) {
                    if (playPending && resumeEntries != null) {
                        playPending = false
                        play()
                    }
                }
                val header: @Composable () -> Unit = {
                    DetailsHeader(
                        title = movie.title,
                        originalTitle = movie.originalTitle
                            ?.takeIf { it != movie.title && AsianOrigin.isAsian(movie.originCountry) },
                        backdropUrl = ImageUrls.tmdbBackdrop(movie.backdropPath, LocalConfiguration.current.screenWidthDp),
                        rating = movie.voteAverage,
                        meta = DetailsMeta.line(
                            movie.releaseDate,
                            DetailsMeta.runtime(movie.runtime),
                            movie.genres?.firstOrNull()?.name
                        ),
                        overview = movie.overview,
                        // Under a minute has no "1h 12m" form.
                        // formatPosition, not whole minutes: under a minute in, the minutes label was null -> "Play".
                        playLabel = resume?.let { "Resume ${ResumePolicy.formatPosition(it.positionMs)}" } ?: "Play",
                        onPlay = play,
                        stashed = LibraryLogic.isStashed(stash, LibraryKind.MOVIE, viewModel.movieId),
                        onToggleStash = {
                            library.toggleStashAsync(
                                StashEntry(
                                    LibraryKind.MOVIE, viewModel.movieId, movie.title,
                                    movie.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" }, System.currentTimeMillis()
                                )
                            )
                        }
                    )
                }
                DetailsPanes(twoPane, header) { pane ->
                    Column(modifier = pane.verticalScroll(pageScroll).padding(bottom = 24.dp)) {
                        if (!twoPane) header()
                        MovieExtrasBlock(viewModel.extras, onMovieClick)
                    }
                }
                if (showSources && !closeSources) {
                    SourcesSheet(
                        subtitle = listOfNotNull(movie.title, DetailsMeta.year(movie.releaseDate))
                            .joinToString(" · "),
                        streams = streamState,
                        probe = viewModel.sourceProbe,
                        emptyState = { allFailed ->
                            SourceEmptyState.of(null, "MOVIE", movie.releaseDate, SourceEmptyState.today(), allFailed)
                        },
                        onRetry = viewModel::resolveStream,
                        onStreamClick = onStreamClick,
                        onDismiss = { showSources = false }
                    )
                }
            }
        }
        DetailsTopBar(
            title = (detailState as? UiState.Success)?.data?.title,
            scrolled = !twoPane && titleScrolledAway(pageScroll),
            onBackClick = onBackClick
        )
    }
}
