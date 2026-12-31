package com.shinibourne.dutchman.ui.navigation

import androidx.compose.runtime.Composable
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.savedstate.read
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.asia.AsianOrigin
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.model.MovieDto
import com.shinibourne.dutchman.data.model.TmdbEpisodeDto
import com.shinibourne.dutchman.data.model.TvShowDto
import com.shinibourne.dutchman.data.playback.EpisodeGuide
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.SeasonSize
import com.shinibourne.dutchman.data.playback.SourcesRequest
import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.data.torrent.StreamPlan
import com.shinibourne.dutchman.presentation.state.AnimeDetails
import com.shinibourne.dutchman.presentation.state.UiState
import com.shinibourne.dutchman.presentation.viewmodel.AnimeDetailViewModel
import com.shinibourne.dutchman.presentation.viewmodel.MovieDetailViewModel
import com.shinibourne.dutchman.presentation.viewmodel.TvDetailViewModel
import com.shinibourne.dutchman.ui.image.ImageUrls
import com.shinibourne.dutchman.ui.screens.AnimeDetailScreen
import com.shinibourne.dutchman.ui.screens.HomeScreen
import com.shinibourne.dutchman.ui.screens.LicencesScreen
import com.shinibourne.dutchman.ui.screens.MovieDetailScreen
import com.shinibourne.dutchman.ui.screens.SearchScreen
import com.shinibourne.dutchman.ui.screens.SettingsScreen
import com.shinibourne.dutchman.ui.screens.TMDB_IMAGE_BASE_URL
import com.shinibourne.dutchman.ui.screens.TvDetailScreen

/** What a source is played as: the title or episode, and what its details page knew about it. */
data class PlayTitle(
    val tmdbId: Int = 0,
    val season: Int? = null,
    val episode: Int? = null,
    val anilistId: Int? = null,
    val originCountry: List<String>? = null,
    val originalLanguage: String? = null,
    val libraryTitle: String? = null,
    val posterUrl: String? = null,
    val guide: EpisodeGuide? = null,
    val releaseYear: Int? = null,
    val backdropUrl: String? = null
) {
    fun item(option: TorrentOption, exoCanPlay: Boolean) = PlaybackItem(
        tmdbId, season, episode, option.infoHash, option.fileIdx,
        title = option.label,
        exoCanPlay = exoCanPlay,
        estimatedBytesPerSec = StreamPlan.bytesPerSec(option.sizeBytes ?: 0L, option.runtimeSeconds),
        anilistId = anilistId,
        asian = anilistId == null && AsianOrigin.isAsian(originCountry),
        originalLanguage = originalLanguage,
        libraryTitle = libraryTitle,
        posterUrl = posterUrl,
        guide = guide,
        isPack = option.isPack,
        // The guide carries the episode names the detail screen had loaded, the next episode's included.
        episodeTitle = guide?.episodeTitle(season, episode),
        releaseYear = releaseYear,
        backdropUrl = backdropUrl
    )
}

/**
 * Every page but the player's: Home, search, settings, licences and the three details pages.
 * [onResume] gets the saved position, a name for it, and the title.
 */
fun NavGraphBuilder.titlePages(
    nav: NavHostController,
    onPlay: (TorrentOption, PlayTitle) -> Unit,
    onResume: (ResumeEntry, String, PlayTitle) -> Unit,
    /** True once a source was started without the sources sheet: an open one closes. */
    closeSources: () -> Boolean,
    /** The episode whose sources should open. */
    sourcesRequest: () -> SourcesRequest?,
    onSourcesRequestHandled: () -> Unit,
    /** Drawn above Home's bottom menu. */
    castBar: @Composable () -> Unit = {}
) {
    composable(Screen.Home.route) {
        HomeScreen(
            castBar = castBar,
            onMovieClick = { nav.navigate(Screen.MovieDetail.createRoute(it)) },
            onTvClick = { nav.navigate(Screen.TvDetail.createRoute(it)) },
            onAnimeClick = { nav.navigate(Screen.AnimeDetail.createRoute(it)) },
            onPlay = { kind, id ->
                val route = when (kind) {
                    LibraryKind.MOVIE -> Screen.MovieDetail.createRoute(id, play = true)
                    LibraryKind.TV -> Screen.TvDetail.createRoute(id, play = true)
                    LibraryKind.ANIME -> Screen.AnimeDetail.createRoute(id, play = true)
                }
                nav.navigate(route) { launchSingleTop = true }
            },
            onSettings = { nav.navigate(Screen.Settings.route) { launchSingleTop = true } },
            onSearch = { filter -> nav.navigate(Screen.Search.createRoute(filter)) { launchSingleTop = true } }
        )
    }

    composable(
        route = Screen.Search.route,
        arguments = listOf(
            navArgument("filter") {
                type = NavType.StringType
                defaultValue = SearchFilter.ALL.routeValue
            }
        )
    ) { entry ->
        SearchScreen(
            onBack = { nav.popFrom(entry) },
            onMovieClick = { nav.navigate(Screen.MovieDetail.createRoute(it)) },
            onTvClick = { nav.navigate(Screen.TvDetail.createRoute(it)) },
            onAnimeClick = { nav.navigate(Screen.AnimeDetail.createRoute(it)) }
        )
    }

    composable(Screen.Settings.route) { entry ->
        SettingsScreen(
            onBack = { nav.popFrom(entry) },
            onLicences = { nav.navigate(Screen.Licences.route) { launchSingleTop = true } }
        )
    }

    composable(Screen.Licences.route) { entry ->
        LicencesScreen(onBack = { nav.popFrom(entry) })
    }

    composable(
        route = Screen.MovieDetail.route,
        arguments = listOf(
            navArgument("movieId") { type = NavType.IntType },
            navArgument("play") { type = NavType.BoolType; defaultValue = false }
        )
    ) { entry ->
        val viewModel = viewModel { MovieDetailViewModel(createSavedStateHandle()) }
        fun title(): PlayTitle {
            val movie: MovieDto? = (viewModel.detailState.value as? UiState.Success)?.data
            return PlayTitle(
                viewModel.movieId,
                originCountry = movie?.originCountry,
                originalLanguage = movie?.originalLanguage,
                libraryTitle = movie?.title,
                posterUrl = movie?.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" },
                releaseYear = movie?.releaseDate?.take(4)?.toIntOrNull(),
                backdropUrl = movie?.backdropPath?.let { "${ImageUrls.BACKDROP}$it" }
            )
        }
        MovieDetailScreen(
            viewModel = viewModel,
            playOnOpen = entry.playOnOpen(),
            onBackClick = { nav.popFrom(entry) },
            onStreamClick = { option -> onPlay(option, title()) },
            onResumeClick = { saved -> title().let { onResume(saved, it.libraryTitle.orEmpty(), it) } },
            onMovieClick = { nav.navigate(Screen.MovieDetail.createRoute(it)) },
            closeSources = closeSources(),
            sourcesRequest = sourcesRequest(),
            onSourcesRequestHandled = onSourcesRequestHandled
        )
    }

    composable(
        route = Screen.TvDetail.route,
        arguments = listOf(
            navArgument("tvId") { type = NavType.IntType },
            navArgument("play") { type = NavType.BoolType; defaultValue = false }
        )
    ) { entry ->
        val viewModel = viewModel { TvDetailViewModel(createSavedStateHandle()) }
        fun title(season: Int?, episode: Int?): PlayTitle {
            val show: TvShowDto? = (viewModel.detailState.value as? UiState.Success)?.data
            return PlayTitle(
                viewModel.tvId, season, episode,
                originCountry = show?.originCountry,
                originalLanguage = show?.originalLanguage,
                libraryTitle = show?.name,
                posterUrl = show?.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" },
                guide = show?.let { tvGuide(it, viewModel.episodes.value) },
                backdropUrl = show?.backdropPath?.let { "${ImageUrls.BACKDROP}$it" }
            )
        }
        TvDetailScreen(
            viewModel = viewModel,
            playOnOpen = entry.playOnOpen(),
            onBackClick = { nav.popFrom(entry) },
            onStreamClick = { option ->
                // The sources on screen were resolved for this season/episode, which may differ from the dropdowns.
                val (season, episode) = viewModel.resolvedSeasonEpisode
                    ?: (viewModel.selectedSeason.value to viewModel.selectedEpisode.value)
                onPlay(option, title(season, episode))
            },
            onResumeClick = { saved, season, episode ->
                title(season, episode).let { onResume(saved, it.libraryTitle.orEmpty(), it) }
            },
            onTvClick = { nav.navigate(Screen.TvDetail.createRoute(it)) },
            closeSources = closeSources(),
            sourcesRequest = sourcesRequest(),
            onSourcesRequestHandled = onSourcesRequestHandled
        )
    }

    composable(
        route = Screen.AnimeDetail.route,
        arguments = listOf(
            navArgument("anilistId") { type = NavType.IntType },
            navArgument("play") { type = NavType.BoolType; defaultValue = false }
        )
    ) { entry ->
        val viewModel = viewModel { AnimeDetailViewModel(createSavedStateHandle()) }
        fun title(episode: Int?): PlayTitle {
            val anime: AnimeMedia? = (viewModel.detail.value as? UiState.Success)?.data
            return PlayTitle(
                episode = episode,
                anilistId = viewModel.anilistId,
                libraryTitle = anime?.title,
                posterUrl = anime?.cover,
                guide = anime?.let { animeGuide(it, viewModel.skipped) },
                backdropUrl = anime?.banner
            )
        }
        AnimeDetailScreen(
            viewModel = viewModel,
            playOnOpen = entry.playOnOpen(),
            onBackClick = { nav.popFrom(entry) },
            onStreamClick = { option -> onPlay(option, title(viewModel.resolvedEpisode)) },
            onResumeClick = { saved, episode ->
                title(episode).let { onResume(saved, it.libraryTitle.orEmpty(), it) }
            },
            onAnimeClick = { nav.navigate(Screen.AnimeDetail.createRoute(it)) },
            closeSources = closeSources(),
            sourcesRequest = sourcesRequest(),
            onSourcesRequestHandled = onSourcesRequestHandled
        )
    }
}

private fun NavBackStackEntry.playOnOpen(): Boolean = arguments?.read { contains("play") && getBoolean("play") } == true

/**
 * TMDB's season sizes for [show], enough to tell what follows an episode, plus the names of the episodes in the seasons
 * the detail screen has loaded ([loaded]), so the player can show them.
 */
private fun tvGuide(show: TvShowDto, loaded: Map<Int, UiState<List<TmdbEpisodeDto>>>): EpisodeGuide =
    EpisodeGuide.Tv(
        seasons = show.seasons.orEmpty().map { SeasonSize(it.seasonNumber, it.episodeCount) },
        titles = loaded.flatMap { (season, state) ->
            (state as? UiState.Success)?.data.orEmpty().mapNotNull { episode ->
                episode.name?.takeIf { it.isNotBlank() }?.let { (season to episode.episodeNumber) to it }
            }
        }.toMap()
    )

/** AniList's episode count for [anime], the names of its streaming episodes where it lists them, and what to [skip]. */
private fun animeGuide(anime: AnimeMedia, skip: Set<Int>): EpisodeGuide =
    EpisodeGuide.Anime(
        episodeCount = anime.episodes,
        titles = AnimeDetails.streamingByNumber(anime.streamingEpisodes)
            .mapNotNull { (number, info) -> info.title?.let { number to it } }
            .toMap(),
        skip = skip
    )

/** Pops [owner]'s screen once; [beforePop] runs only when it does. See [canPop]. */
fun NavHostController.popFrom(owner: NavBackStackEntry, beforePop: () -> Unit = {}) {
    if (canPop(owner.id, currentBackStackEntry?.id, previousBackStackEntry != null)) {
        beforePop()
        popBackStack()
    }
}
