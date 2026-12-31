package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.data.AppStores
import com.shinibourne.dutchman.ui.isLowScreen
import com.shinibourne.dutchman.ui.isBigScreen
import com.shinibourne.dutchman.ui.isTwoPane
import com.shinibourne.dutchman.presentation.state.EpisodeList
import com.shinibourne.dutchman.ui.image.PictureOrWheel
import com.shinibourne.dutchman.ui.theme.Background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.presentation.state.AnimeAction
import com.shinibourne.dutchman.presentation.state.AnimeDetails
import com.shinibourne.dutchman.presentation.state.AnimeEpisodeInfo
import com.shinibourne.dutchman.ui.theme.Gold
import com.shinibourne.dutchman.ui.theme.Muted
import com.shinibourne.dutchman.ui.theme.OnGold
import com.shinibourne.dutchman.ui.theme.Outline
import com.shinibourne.dutchman.ui.theme.Red
import androidx.compose.foundation.lazy.rememberLazyListState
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
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.AnimeResume
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.SourcesRequest
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.anime.AnimeRowKind
import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import com.shinibourne.dutchman.presentation.state.UiState
import com.shinibourne.dutchman.presentation.viewmodel.AnimeDetailViewModel
import com.shinibourne.dutchman.presentation.viewmodel.AnimeHomeViewModel
import com.shinibourne.dutchman.presentation.viewmodel.AnimeRowState
import java.text.DateFormat
import java.util.Date

@Composable
fun AnimeTab(onAnimeClick: (Int) -> Unit, onPlay: (Int) -> Unit, viewModel: AnimeHomeViewModel = viewModel { AnimeHomeViewModel() }) {
    val home by viewModel.home.collectAsState()
    val rows by viewModel.rows.collectAsState()
    var seeAll by rememberSaveable { mutableStateOf<AnimeRowKind?>(null) }
    // "See all" replaces the rows; this keeps how far each one was swiped for the way back.
    val views = rememberSaveableStateHolder()
    val listState = rememberLazyListState()

    seeAll?.let { kind ->
        PosterGrid(
            title = kind.label,
            row = rows[kind].toPosterRow(),
            onClick = onAnimeClick,
            onLoadMore = { viewModel.loadMore(kind) },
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
            (home as? UiState.Success)?.let {
                item(key = "hero") {
                    val trending = rows[AnimeRowKind.TRENDING]
                    val featured = HeroPick.of(trending?.items.orEmpty()) { it.banner != null }
                    HeroSlot(
                        hero = featured?.let { HeroTitle(it.title, it.banner ?: it.coverXl ?: it.cover) },
                        loading = trending == null,
                        onPlay = { featured?.let { onPlay(it.id) } },
                        onOpen = { featured?.let { onAnimeClick(it.id) } }
                    )
                }
            }
            when (val state = home) {
                is UiState.Success -> AnimeRowKind.entries.forEach { kind ->
                    item(key = kind.name) {
                        PosterRowSection(
                            title = kind.label,
                            row = rows[kind].toPosterRow(),
                            onClick = onAnimeClick,
                            onLoadMore = { viewModel.loadMore(kind) },
                            onSeeAll = { seeAll = kind }
                        )
                    }
                }
                is UiState.Error -> item(key = "home-error") { ErrorRetry(state.message, viewModel::loadHome) }
                else -> item(key = "home-loading") { Loading() }
            }
        }
    }
}

private fun AnimeRowState?.toPosterRow(): PosterRow = PosterRow(
    posters = this?.items.orEmpty().map { Poster(it.id, it.title, null, it.cover, it.score?.let { score -> score / 10.0 }) },
    page = this?.page ?: 0,
    loading = this?.loading ?: false,
    error = this?.error,
    hasMore = this?.hasMore ?: false
)

@Composable
private fun Loading() {
    Box(modifier = Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

@Composable
private fun ErrorRetry(message: String, onRetry: () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = MaterialTheme.colorScheme.error)
        Button(onClick = onRetry) { Text("Retry") }
    }
}

@Composable
fun AnimeDetailScreen(
    viewModel: AnimeDetailViewModel,
    onBackClick: () -> Unit,
    onStreamClick: (TorrentOption) -> Unit,
    onResumeClick: (ResumeEntry, Int?) -> Unit = { _, _ -> },
    onAnimeClick: (Int) -> Unit = {},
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
    val columns = if (isBigScreen() || isLowScreen()) EpisodeList.GRID_COLUMNS_WIDE else EpisodeList.GRID_COLUMNS
    val listState = rememberLazyListState()
    ShowHeaderAgain(listState, twoPane)
    val detail by viewModel.detail.collectAsState()
    val streams by viewModel.streams.collectAsState()
    val selected by viewModel.selectedEpisode.collectAsState()
    val related by viewModel.related.collectAsState()
    val similar by viewModel.similar.collectAsState()
    val filler by viewModel.filler.collectAsState()
    val hideFiller by viewModel.hideFiller.collectAsState()
    val library = AppStores.library
    val stash by library.stash.collectAsState(initial = emptyList())
    // Null until the store has been read.
    val resumeEntries by remember { AppStores.resume.entries }
        .collectAsState(initial = null as Map<String, ResumeEntry>?)
    val history by remember { library.history }.collectAsState(initial = null as List<HistoryEntry>?)
    // Saved, so coming back from the player lands on the source list again.
    var showSources by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(closeSources) { if (closeSources) showSources = false }
    var page by rememberSaveable { mutableStateOf(0) }
    var tab by rememberSaveable { mutableStateOf(DetailTab.EPISODES) }
    var pagePreselected by rememberSaveable { mutableStateOf(false) }
    // Saved, so it happens once: not again after coming back from the player.
    var playPending by rememberSaveable { mutableStateOf(playOnOpen) }

    fun openSources(episode: Int?) {
        viewModel.resolve(episode)
        showSources = true
    }

    // Waits for the details: resolve() needs them.
    val loaded = detail is UiState.Success
    LaunchedEffect(sourcesRequest, loaded) {
        if (sourcesRequest != null && loaded) {
            openSources(sourcesRequest.episode)
            onSourcesRequestHandled()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Background)) {
        when (val state = detail) {
            is UiState.Idle, is UiState.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            is UiState.Error -> Box(Modifier.align(Alignment.Center)) {
                ErrorRetry(state.message, viewModel::loadDetail)
            }
            is UiState.Success -> {
                val anime = state.data
                val entry = history.orEmpty().firstOrNull { it.kind == LibraryKind.ANIME && it.id == anime.id }
                val resumes = AnimeResume.episodes(anime.id, resumeEntries.orEmpty())
                val action = AnimeDetails.action(anime, entry, resumes)
                val current = action.currentEpisode
                val watched = AnimeDetails.watchedEpisode(entry, if (hideFiller) filler else emptySet())
                val streaming = remember(anime) { AnimeDetails.streamingByNumber(anime.streamingEpisodes) }
                val count = if (anime.isMovie) 0 else anime.episodeCount

                // Open on the range holding the episode being watched.
                LaunchedEffect(resumeEntries != null && history != null) {
                    if (resumeEntries != null && history != null && !pagePreselected) {
                        pagePreselected = true
                        page = AnimeDetails.pageOf(current, count)
                    }
                }

                fun play() {
                    when (action) {
                        is AnimeAction.UpNext -> openSources(action.episode)
                        is AnimeAction.Resume ->
                            if (action.entry.infoHash.isNotBlank()) {
                                onResumeClick(action.entry, action.episode)
                            } else {
                                openSources(action.episode)
                            }
                        is AnimeAction.Start -> openSources(action.episode)
                        AnimeAction.NotAired -> {}
                    }
                }
                LaunchedEffect(resumeEntries != null && history != null) {
                    if (playPending && resumeEntries != null && history != null) {
                        playPending = false
                        play()
                    }
                }

                val ranges = AnimeDetails.ranges(count)
                val shownPage = page.coerceIn(0, (ranges.size - 1).coerceAtLeast(0))

                val showOverArt = artBehind && !anime.isMovie
                val header: @Composable () -> Unit = {
                    DetailsHeader(
                        title = anime.title,
                        originalTitle = anime.nativeTitle?.takeIf { it != anime.title },
                        backdropUrl = anime.banner ?: anime.coverXl ?: anime.cover,
                        rating = anime.score?.let { it / 10.0 },
                        meta = AnimeDetails.meta(anime),
                        overview = anime.description,
                        playLabel = action.label,
                        playEnabled = action !is AnimeAction.NotAired,
                        note = nextAiring(anime),
                        overArt = showOverArt,
                        onPlay = { play() },
                        stashed = LibraryLogic.isStashed(stash, LibraryKind.ANIME, anime.id),
                        onToggleStash = {
                            library.toggleStashAsync(
                                StashEntry(LibraryKind.ANIME, anime.id, anime.title, anime.cover, System.currentTimeMillis())
                            )
                        }
                    )
                }

                if (showOverArt) ArtBehind(anime.banner ?: anime.coverXl ?: anime.cover)
                DetailsPanes(twoPane, header) { pane ->
                    LazyColumn(
                        state = listState,
                        modifier = pane,
                        contentPadding = PaddingValues(bottom = 24.dp)
                    ) {
                        if (!twoPane) item(key = "details") { header() }
                        // Tabs only when there is an episode list to put on one of them.
                        val showTabs = !anime.isMovie && count > 0
                        val showEpisodes = !showTabs || tab == DetailTab.EPISODES
                        if (showTabs) item(key = "tabs") { DetailTabs(tab) { tab = it } }
                        if (!anime.isMovie && count == 0) {
                            item(key = "no-episodes") {
                                Text(
                                    if (anime.status == "NOT_YET_RELEASED") SourceEmptyState.NOT_RELEASED.message
                                    else "No episodes yet.",
                                    color = Muted,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                                )
                            }
                        }
                        if (showEpisodes && ranges.size > 1) {
                            item(key = "ranges") {
                                EpisodeRangeRow(ranges, shownPage, onPick = { page = it }) { episode ->
                                    page = AnimeDetails.pageOf(episode, count)
                                    openSources(episode)
                                }
                            }
                        }
                        if (showEpisodes && filler.isNotEmpty()) {
                            item(key = "filler") {
                                Box(Modifier.padding(horizontal = 20.dp, vertical = 6.dp)) {
                                    PillChip(
                                        label = if (hideFiller) "Filler hidden (${filler.size})" else "Hide filler (${filler.size})",
                                        onClick = { viewModel.setHideFiller(!hideFiller) },
                                        background = if (hideFiller) Gold else idleChip(),
                                        content = if (hideFiller) OnGold else Gold,
                                        border = if (hideFiller) Gold else Gold.copy(alpha = 0.5f),
                                        height = 36
                                    )
                                }
                            }
                        }
                        val inRange = if (showEpisodes) ranges.getOrNull(shownPage)?.toList().orEmpty() else emptyList()
                        // The one being watched stays, whatever it is.
                        val episodes = if (hideFiller) inRange.filter { it !in filler || it == current } else inRange
                        if (inRange.isNotEmpty() && episodes.isEmpty()) {
                            item(key = "all-filler") {
                                Text(
                                    "Episodes ${inRange.first()} to ${inRange.last()} are all filler.",
                                    color = Muted,
                                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                                )
                            }
                        }
                        // On a big screen also a short list without a single picture: bare rows would leave it empty.
                        val grid = EpisodeList.asGrid(episodes, streaming.keys) ||
                            (asCards && episodes.none { it in streaming })
                        if (grid) {
                            items(episodes.chunked(columns), key = { "episodes-${it.first()}" }) { row ->
                                EpisodeGridRow(row, columns, current, watched, resumes, filler) { openSources(it) }
                            }
                        }
                        val cards = asCards && !grid
                        if (cards) items(episodes.chunked(cardColumns), key = { "cards-${it.first()}" }) { row ->
                            val shown = row.map { episode ->
                                val info = streaming[episode]
                                EpisodeCard(
                                    number = episode,
                                    name = info?.title,
                                    picture = info?.thumbnail,
                                    progress = resumes[episode]?.takeIf { it.durationMs > 0 }
                                        ?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) },
                                    current = episode == current,
                                    watched = episode == watched,
                                    filler = episode in filler
                                )
                            }
                            EpisodeCardRow(shown, cardColumns) { openSources(it) }
                        }
                        if (!grid && !cards) items(episodes, key = { "episode-$it" }) { episode ->
                            AnimeEpisodeRow(
                                episode = episode,
                                info = streaming[episode],
                                resume = resumes[episode],
                                watched = episode == watched,
                                current = episode == current,
                                filler = episode in filler,
                                onClick = { openSources(episode) }
                            )
                        }
                        if (!showTabs || tab == DetailTab.MORE) {
                            item(key = "extras") { AnimeExtrasBlock(related, similar, onAnimeClick) }
                        }
                    }
                }

                if (showSources && !closeSources) {
                    SourcesSheet(
                        subtitle = AnimeDetails.sheetSubtitle(anime, selected),
                        streams = streams,
                        probe = viewModel.sourceProbe,
                        emptyState = { allFailed -> emptyState(anime, allFailed) },
                        onRetry = { viewModel.resolve(selected) },
                        onStreamClick = onStreamClick,
                        onDismiss = { showSources = false }
                    )
                }
            }
        }
        DetailsTopBar(
            title = (detail as? UiState.Success)?.data?.title,
            scrolled = !twoPane && titleScrolledAway(listState),
            onBackClick = onBackClick
        )
    }
}

private fun emptyState(anime: AnimeMedia, allFailed: Boolean): SourceEmptyState =
    // The start date is the first episode's, which is what matters for movies; episodes listed here have aired.
    SourceEmptyState.of(anime.status, anime.format, anime.startDate, SourceEmptyState.today(), allFailed)

private fun nextAiring(anime: AnimeMedia): String? {
    val next = anime.nextAiringEpisode ?: return null
    val at = anime.nextAiringAtSeconds ?: return null
    val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(at * 1000))
    return "Episode $next airs $date"
}

/** A TV-style row with a thumbnail when AniList has one for this episode, else a compact one. */
@Composable
private fun AnimeEpisodeRow(
    episode: Int,
    info: AnimeEpisodeInfo?,
    resume: ResumeEntry?,
    watched: Boolean,
    current: Boolean,
    filler: Boolean,
    onClick: () -> Unit
) {
    val progress = resume?.takeIf { it.durationMs > 0 }
        ?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (current) Red.copy(alpha = 0.08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (info != null) {
            Box(
                modifier = Modifier
                    .size(width = 110.dp, height = 62.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                PictureOrWheel(info.thumbnail, wheelSize = 28.dp, modifier = Modifier.fillMaxSize())
                progress?.let {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(it).height(3.dp).background(Red))
                }
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val title = info?.title
            if (title != null) {
                Text(if (filler) "Episode $episode · Filler" else "Episode $episode", fontSize = 12.sp, color = Muted)
                Text(
                    title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text("Episode $episode", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                if (filler) Text("Filler", fontSize = 12.sp, color = Muted)
            }
            // Without a thumbnail there is nowhere else to draw the progress.
            if (info == null) {
                progress?.let {
                    Box(Modifier.width(110.dp).height(3.dp).background(Outline)) {
                        Box(Modifier.fillMaxWidth(it).height(3.dp).background(Red))
                    }
                }
            }
        }
        if (watched) Text("Watched", fontSize = 12.sp, color = Muted)
    }
}
