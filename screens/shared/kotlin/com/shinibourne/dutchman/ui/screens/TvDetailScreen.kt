package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.SideRow
import com.shinibourne.dutchman.ui.screenWidthDp
import com.shinibourne.dutchman.data.AppStores
import com.shinibourne.dutchman.ui.isTwoPane
import java.util.Locale
import java.text.SimpleDateFormat
import java.text.DateFormat
import androidx.compose.ui.draw.alpha
import com.shinibourne.dutchman.presentation.state.EpisodeList
import com.shinibourne.dutchman.ui.image.PictureOrWheel
import com.shinibourne.dutchman.ui.theme.Background
import com.shinibourne.dutchman.ui.image.ImageUrls
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.asia.AsianOrigin
import com.shinibourne.dutchman.data.model.TmdbEpisodeDto
import com.shinibourne.dutchman.data.model.TvShowDto
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.SourcesRequest
import com.shinibourne.dutchman.presentation.state.DetailsMeta
import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import com.shinibourne.dutchman.presentation.state.TvResume
import com.shinibourne.dutchman.presentation.state.UiState
import com.shinibourne.dutchman.presentation.viewmodel.TvDetailViewModel
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Outline
import com.shinibourne.dutchman.ui.theme.Red

@Composable
fun TvDetailScreen(
    viewModel: TvDetailViewModel,
    onBackClick: () -> Unit,
    onStreamClick: (TorrentOption) -> Unit,
    onResumeClick: (ResumeEntry, Int, Int) -> Unit = { _, _, _ -> },
    onTvClick: (Int) -> Unit = {},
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
    val asCards = showEpisodeCards()
    val artBehind = showArtBehind()
    val cardColumns = episodeCardColumns()
    val listState = rememberLazyListState()
    ShowHeaderAgain(listState, twoPane)
    val detailState by viewModel.detailState.collectAsState()
    val selectedSeason by viewModel.selectedSeason.collectAsState()
    val selectedEpisode by viewModel.selectedEpisode.collectAsState()
    val streamState by viewModel.streamState.collectAsState()
    val episodesBySeason by viewModel.episodes.collectAsState()
    // Null until the store has been read.
    val resumeEntries by remember { AppStores.resume.entries }
        .collectAsState(initial = null as Map<String, ResumeEntry>?)
    val library = AppStores.library
    val stash by library.stash.collectAsState(initial = emptyList())
    // Null until the history has been read.
    val history by remember { library.history }.collectAsState(initial = null as List<HistoryEntry>?)
    // Saved, so coming back from the player lands on the source list again.
    var showSources by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(closeSources) { if (closeSources) showSources = false }
    var tab by rememberSaveable { mutableStateOf(DetailTab.EPISODES) }
    var seasonPreselected by rememberSaveable { mutableStateOf(false) }
    // Saved, so it happens once: not again after coming back from the player.
    var playPending by rememberSaveable { mutableStateOf(playOnOpen) }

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
                    Button(onClick = { viewModel.loadTvDetails() }) {
                        Text("Retry")
                    }
                }
            }
            is UiState.Success -> {
                val tvShow = state.data
                val seasons = seasonChoices(tvShow)
                val resumes = TvResume.episodes(viewModel.tvId, resumeEntries.orEmpty())
                val resumeAt = TvResume.latest(resumes)
                // The episode after the one just finished ("Up next" in Continue), if it is the latest thing watched.
                val upNext = history.orEmpty()
                    .firstOrNull { it.kind == LibraryKind.TV && it.id == viewModel.tvId && it.upNext }
                    ?.let { entry -> entry.season?.let { season -> entry.episode?.let { season to it } } }

                // Open on the season being watched, else the first one TMDB lists.
                LaunchedEffect(resumeEntries != null && history != null) {
                    if (resumeEntries != null && history != null && !seasonPreselected) {
                        seasonPreselected = true
                        val season = (upNext ?: resumeAt)?.first
                            ?: selectedSeason.takeIf { it in seasons } ?: seasons.first()
                        viewModel.setSeason(season)
                    }
                }
                LaunchedEffect(selectedSeason) { viewModel.loadEpisodes(selectedSeason) }

                fun openSources(season: Int, episode: Int) {
                    viewModel.setSeason(season)
                    viewModel.setEpisode(episode)
                    viewModel.resolveStream()
                    showSources = true
                }

                val next = upNext ?: resumeAt ?: (seasons.first() to 1)
                val resuming = upNext == null && resumeAt != null
                fun play() {
                    val saved = resumes[next]
                    if (resuming && saved != null && saved.infoHash.isNotBlank()) {
                        onResumeClick(saved, next.first, next.second)
                    } else {
                        openSources(next.first, next.second)
                    }
                }
                LaunchedEffect(resumeEntries != null && history != null) {
                    if (playPending && resumeEntries != null && history != null) {
                        playPending = false
                        play()
                    }
                }

                LaunchedEffect(sourcesRequest) {
                    val season = sourcesRequest?.season
                    val episode = sourcesRequest?.episode
                    if (season != null && episode != null) openSources(season, episode)
                    if (sourcesRequest != null) onSourcesRequestHandled()
                }

                val seasonRow = rememberLazyListState()
                LaunchedEffect(selectedSeason) {
                    val index = seasons.indexOf(selectedSeason)
                    if (index >= 0) seasonRow.animateScrollToItem(index)
                }

                val loaded = episodesBySeason[selectedSeason]
                // Numbered rows when TMDB gives no episode list, so every episode stays playable.
                val episodes = (loaded as? UiState.Success)?.data?.takeIf { it.isNotEmpty() }
                    ?: if (loaded is UiState.Success || loaded is UiState.Error) {
                        episodeChoices(tvShow, selectedSeason).map { TmdbEpisodeDto(episodeNumber = it) }
                    } else {
                        emptyList()
                    }

                // Long seasons in parts of 50; opens on the one holding the episode being watched.
                val pages = episodes.chunked(EpisodeList.PER_PAGE)
                var pickedPage by rememberSaveable(selectedSeason) { mutableStateOf<Int?>(null) }
                val watching = (upNext ?: resumeAt)?.takeIf { it.first == selectedSeason }?.second
                val shownPage = (pickedPage ?: pages.indexOfFirst { page -> page.any { it.episodeNumber == watching } })
                    .coerceIn(0, (pages.size - 1).coerceAtLeast(0))
                val newestSeason = !tvShow.seasons.isNullOrEmpty() && seasons.size > 1 && selectedSeason == seasons.last()
                val today = remember { SourceEmptyState.today() }

                val header: @Composable () -> Unit = {
                    DetailsHeader(
                        title = tvShow.name,
                        originalTitle = tvShow.originalName
                            ?.takeIf { it != tvShow.name && AsianOrigin.isAsian(tvShow.originCountry) },
                        backdropUrl = ImageUrls.tmdbBackdrop(tvShow.backdropPath, screenWidthDp()),
                        rating = tvShow.voteAverage,
                        meta = tvMeta(tvShow),
                        overview = tvShow.overview,
                        playLabel = (if (resuming) "Resume " else "Play ") +
                            "S${next.first} · E${next.second}",
                        overArt = artBehind,
                        onPlay = { play() },
                        stashed = LibraryLogic.isStashed(stash, LibraryKind.TV, viewModel.tvId),
                        onToggleStash = {
                            library.toggleStashAsync(
                                StashEntry(
                                    LibraryKind.TV, viewModel.tvId, tvShow.name,
                                    tvShow.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" }, System.currentTimeMillis()
                                )
                            )
                        }
                    )
                }

                if (artBehind) ArtBehind(ImageUrls.tmdbBackdrop(tvShow.backdropPath, screenWidthDp()))
                DetailsPanes(twoPane, header) { pane ->
                    LazyColumn(
                        state = listState,
                        modifier = pane,
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        if (!twoPane) item(key = "details") { header() }
                        item(key = "tabs") { DetailTabs(tab) { tab = it } }
                        if (tab == DetailTab.MORE) {
                            item(key = "extras") { TvExtrasBlock(viewModel.extras, onTvClick) }
                        }
                        if (tab == DetailTab.EPISODES) item(key = "seasons") {
                            SideRow(
                                state = seasonRow,
                                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(seasons, key = { it }) { season ->
                                    val selected = season == selectedSeason
                                    PillChip(
                                        label = "Season $season",
                                        onClick = { viewModel.setSeason(season) },
                                        background = if (selected) Gold else idleChip(),
                                        content = if (selected) OnGold else Color(0xFFC9C1B0),
                                        border = if (selected) Gold else Outline,
                                        height = 36
                                    )
                                }
                            }
                        }
                        if (tab == DetailTab.EPISODES && (loaded == null || loaded is UiState.Loading)) {
                            item(key = "episodes-loading") {
                                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            }
                        }
                        if (tab == DetailTab.EPISODES && loaded is UiState.Error) {
                            item(key = "episodes-error") {
                                Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(loaded.message, color = Muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { viewModel.loadEpisodes(selectedSeason) }) { Text("Retry") }
                                }
                            }
                        }
                        if (tab == DetailTab.EPISODES && pages.size > 1) {
                            item(key = "ranges-$selectedSeason") {
                                EpisodeRangeRow(
                                    ranges = pages.map { it.first().episodeNumber..it.last().episodeNumber },
                                    shown = shownPage,
                                    onPick = { pickedPage = it }
                                ) { openSources(selectedSeason, it) }
                            }
                        }
                        val shown = pages.getOrNull(shownPage).orEmpty()
                        if (tab == DetailTab.EPISODES && asCards) items(
                            shown.chunked(cardColumns),
                            key = { "cards-$selectedSeason-${it.first().episodeNumber}" }
                        ) { row ->
                            val cards = row.map { episode ->
                                val at = selectedSeason to episode.episodeNumber
                                EpisodeCard(
                                    number = episode.episodeNumber,
                                    name = EpisodeList.name(episode.episodeNumber, episode.name),
                                    length = DetailsMeta.runtime(episode.runtime),
                                    overview = episode.overview,
                                    picture = episode.stillPath?.let { "$TMDB_STILL_BASE_URL$it" },
                                    progress = resumes[at]?.takeIf { it.durationMs > 0 }
                                        ?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) },
                                    current = at == (upNext ?: resumeAt),
                                    upcoming = EpisodeList.upcoming(episode, newestSeason, today)?.let(::upcomingText)
                                )
                            }
                            EpisodeCardRow(cards, cardColumns) { openSources(selectedSeason, it) }
                        }
                        if (tab == DetailTab.EPISODES && !asCards) items(
                            shown,
                            key = { "episode-$selectedSeason-${it.episodeNumber}" }
                        ) { episode ->
                            val at = selectedSeason to episode.episodeNumber
                            val upcoming = EpisodeList.upcoming(episode, newestSeason, today)
                            EpisodeRow(episode, resumes[at], current = at == (upNext ?: resumeAt), upcoming = upcoming) {
                                openSources(at.first, at.second)
                            }
                        }
                    }
                }

                if (showSources && !closeSources) {
                    // The listed sources' own episode, so the label can't disagree with what plays.
                    val (season, episode) = viewModel.resolvedSeasonEpisode
                        ?.takeIf { streamState is UiState.Success }
                        ?: (selectedSeason to selectedEpisode)
                    SourcesSheet(
                        subtitle = "${tvShow.name} · S$season · E$episode",
                        streams = streamState,
                        probe = viewModel.sourceProbe,
                        emptyState = { allFailed ->
                            val date = if (allFailed) tvShow.firstAirDate
                            else viewModel.resolvedAirDate ?: tvShow.firstAirDate
                            SourceEmptyState.of(null, "TV", date, SourceEmptyState.today(), allFailed)
                        },
                        onRetry = viewModel::resolveStream,
                        onStreamClick = onStreamClick,
                        onDismiss = { showSources = false }
                    )
                }
            }
        }
        DetailsTopBar(
            title = (detailState as? UiState.Success)?.data?.name,
            scrolled = !twoPane && titleScrolledAway(listState),
            onBackClick = onBackClick
        )
    }
}

private fun tvMeta(show: TvShowDto): String = DetailsMeta.line(
    show.firstAirDate,
    // TMDB's own seasons, not the 1..10 fallback of the chips.
    DetailsMeta.seasons(show.seasons.orEmpty().count { it.seasonNumber > 0 }),
    show.genres?.firstOrNull()?.name
)

@Composable
private fun EpisodeRow(
    episode: TmdbEpisodeDto,
    resume: ResumeEntry?,
    current: Boolean,
    upcoming: EpisodeList.Upcoming?,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (current) Red.copy(alpha = 0.08f) else Color.Transparent)
            // Still opens: TMDB's dates are sometimes wrong, and the source list says when there is nothing yet.
            .clickable(onClick = onClick)
            .padding(8.dp)
            .alpha(if (upcoming != null) 0.6f else 1f),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(width = 110.dp, height = 62.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            PictureOrWheel(
                url = episode.stillPath?.let { "$TMDB_STILL_BASE_URL$it" },
                wheelSize = 28.dp,
                modifier = Modifier.fillMaxSize()
            )
            if (resume != null && resume.durationMs > 0) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth((resume.positionMs.toFloat() / resume.durationMs).coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(Red)
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            val number = "Episode ${episode.episodeNumber}"
            val name = EpisodeList.name(episode.episodeNumber, episode.name)
            // An unnamed episode has its number as the title, so not above it as well.
            val small = listOfNotNull(number.takeIf { name != null }, DetailsMeta.runtime(episode.runtime))
            if (small.isNotEmpty()) Text(small.joinToString(" · "), fontSize = 12.sp, color = Muted)
            Text(
                name ?: number,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            upcoming?.let { Text(upcomingText(it), fontSize = 12.sp, color = Gold) }
        }
    }
}

private fun upcomingText(upcoming: EpisodeList.Upcoming): String = when (upcoming) {
    is EpisodeList.Upcoming.On -> "Out ${shortDate(upcoming.date)}"
    EpisodeList.Upcoming.NoDate -> "Not out yet"
}

/** "5 Jan 2027" in the phone's own style; the date as it is when it can't be read. */
private fun shortDate(date: String): String = runCatching {
    DateFormat.getDateInstance(DateFormat.MEDIUM).format(SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).parse(date)!!)
}.getOrDefault(date)

/** Seasons from TMDB (Season 0 "Specials" skipped); 1..10 only when TMDB lists none. */
internal fun seasonChoices(show: TvShowDto): List<Int> =
    show.seasons.orEmpty()
        .filter { it.seasonNumber > 0 }
        .map { it.seasonNumber }
        .distinct()
        .sorted()
        .ifEmpty { (1..10).toList() }

/** Episode numbers for [season] from TMDB's episode count; 1..24 when the count is missing or 0. */
internal fun episodeChoices(show: TvShowDto, season: Int): List<Int> {
    val count = show.seasons.orEmpty().firstOrNull { it.seasonNumber == season }?.episodeCount ?: 0
    return if (count > 0) (1..count).toList() else (1..24).toList()
}
