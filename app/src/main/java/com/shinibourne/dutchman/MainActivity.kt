package com.shinibourne.dutchman

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.shinibourne.dutchman.data.cast.CastSession
import com.shinibourne.dutchman.data.cast.CastText
import com.shinibourne.dutchman.data.cast.MiniBarPolicy
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.update.UpdateChecker
import com.shinibourne.dutchman.ui.screens.UpdateDialog
import com.shinibourne.dutchman.data.network.MobileData
import com.shinibourne.dutchman.data.settings.LanguagePrefs
import com.shinibourne.dutchman.ui.screens.LicencesScreen
import com.shinibourne.dutchman.ui.screens.MobileDataDialog
import com.shinibourne.dutchman.ui.screens.playedFileSize
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.presentation.viewmodel.CastRemoteViewModel
import com.shinibourne.dutchman.ui.image.ImageUrls
import com.shinibourne.dutchman.ui.player.CastMiniBar
import com.shinibourne.dutchman.ui.player.CastRemoteActions
import com.shinibourne.dutchman.ui.player.CastRemoteScreen
import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.Alignment
import com.shinibourne.dutchman.data.debrid.DebridSession
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.runtime.mutableLongStateOf
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.asia.AsianOrigin
import com.shinibourne.dutchman.presentation.state.AnimeDetails
import com.shinibourne.dutchman.presentation.state.UiState
import com.shinibourne.dutchman.data.device.DeviceCodecSupport
import com.shinibourne.dutchman.data.model.TmdbEpisodeDto
import com.shinibourne.dutchman.data.model.TvShowDto
import com.shinibourne.dutchman.data.playback.EpisodeGuide
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumeOption
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.data.playback.ResumeStore
import com.shinibourne.dutchman.data.playback.SeasonSize
import com.shinibourne.dutchman.data.playback.SourcesRequest
import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.BuildConfig
import com.shinibourne.dutchman.data.settings.SettingsStore
import com.shinibourne.dutchman.data.torrent.StreamPlan
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.service.TorrentStreamService
import com.shinibourne.dutchman.ui.screens.StreamStartDialog
import com.shinibourne.dutchman.ui.screens.TMDB_IMAGE_BASE_URL
import com.shinibourne.dutchman.ui.player.PlayerMode
import com.shinibourne.dutchman.ui.player.VlcWarmUp
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.shinibourne.dutchman.presentation.viewmodel.MovieDetailViewModel
import com.shinibourne.dutchman.presentation.viewmodel.TvDetailViewModel
import com.shinibourne.dutchman.ui.navigation.Screen
import com.shinibourne.dutchman.ui.navigation.canPop
import com.shinibourne.dutchman.ui.screens.HomeScreen
import com.shinibourne.dutchman.ui.screens.AnimeDetailScreen
import com.shinibourne.dutchman.presentation.viewmodel.AnimeDetailViewModel
import com.shinibourne.dutchman.ui.screens.MovieDetailScreen
import com.shinibourne.dutchman.ui.screens.PlayerScreen
import com.shinibourne.dutchman.ui.screens.SearchScreen
import com.shinibourne.dutchman.ui.screens.SettingsScreen
import com.shinibourne.dutchman.ui.screens.TvDetailScreen
import com.shinibourne.dutchman.ui.theme.DutchmanTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    /** While casting, the phone's volume keys change the TV volume (±5) instead of the phone's. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val key = event.keyCode
        if ((key == KeyEvent.KEYCODE_VOLUME_UP || key == KeyEvent.KEYCODE_VOLUME_DOWN) &&
            CastSession.phase.value == CastSession.Phase.CASTING
        ) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                CastSession.adjustVolume(if (key == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1)
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Before super: it swaps the splash theme for the app's. The logo stays until the first screen is drawn.
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            DutchmanTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    DutchmanApp()
                }
            }
        }
    }
}

@Composable
fun DutchmanApp() {
    val navController = rememberNavController()
    val context = LocalContext.current
    val engineStatus by TorrentEngine.status.collectAsState()
    var starting by remember { mutableStateOf(false) }
    var playbackItem by remember { mutableStateOf<PlaybackItem?>(null) }
    // The arguments of the current playback, so "Next" can start the following episode of the same pack.
    var currentPlay by remember { mutableStateOf<PlayCall?>(null) }
    // The "Default player" setting as it was when the current playback started; later changes apply to the next one.
    var playerMode by remember { mutableStateOf(PlayerMode.AUTO) }
    // The language settings, likewise.
    var languages by remember { mutableStateOf(LanguagePrefs()) }
    // A stream waiting for the mobile-data dialog to be answered.
    var pendingStart by remember { mutableStateOf<PendingStart?>(null) }
    val scope = rememberCoroutineScope()
    // The cast remote's state, shared by the player screen, the remote's own route and the mini bar.
    val castRemote: CastRemoteViewModel = viewModel()
    val castState by castRemote.state.collectAsState()
    val currentEntry by navController.currentBackStackEntryAsState()
    val route = currentEntry?.destination?.route
    val miniBarVisible = MiniBarPolicy.visible(castState.casting, route)
    // Where the player opens after "Stop casting" on the remote's own route.
    var playerStartPositionMs by remember { mutableLongStateOf(0L) }
    val openRemote: () -> Unit = { navController.navigate(Screen.CastRemote.route) { launchSingleTop = true } }
    var startJob by remember { mutableStateOf<Job?>(null) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* the service runs either way; the notification is just hidden if denied */ }

    // Set while a stream starts without the sources sheet (Resume, or Next in a pack); failing that opens the sheet.
    var directResume by remember { mutableStateOf<SourcesRequest?>(null) }
    var sourcesRequest by remember { mutableStateOf<SourcesRequest?>(null) }
    // The stream on screen was started that way, so there is no sources sheet behind the player to go back to.
    var startedDirectly by remember { mutableStateOf(false) }

    fun play(
        option: TorrentOption, tmdbId: Int, season: Int?, episode: Int?, anilistId: Int?, originCountry: List<String>?,
        originalLanguage: String?, libraryTitle: String?, posterUrl: String?, guide: EpisodeGuide?, releaseYear: Int?,
        backdropUrl: String? = null
    ) {
        directResume = null
        val start: () -> Unit = {
            currentPlay = PlayCall(
                option, tmdbId, originCountry, originalLanguage, libraryTitle, posterUrl, releaseYear, backdropUrl
            )
            val item = PlaybackItem(
                tmdbId, season, episode, option.infoHash, option.fileIdx,
                title = option.label,
                exoCanPlay = DeviceCodecSupport.caps.canPlay(option),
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
            playbackItem = item
            // While a TV plays, the engine swapping runs cuts its stream: that stop is expected, not the viewer's.
            CastSession.beginNext()
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            TorrentEngine.markStarting() // no stale READY while the resume position is read
            starting = true
            startJob?.cancel()
            startJob = scope.launch {
                val mode = runCatching { SettingsStore.get(context).playerMode.first() }.getOrDefault(PlayerMode.AUTO)
                ensureActive()
                playerMode = mode
                val chosen = runCatching { SettingsStore.get(context).languagePrefs.first() }.getOrDefault(LanguagePrefs())
                ensureActive()
                languages = chosen
                // Anime opens in VLC: initialise it and libass while the torrent buffers.
                if (anilistId != null && mode == PlayerMode.AUTO) VlcWarmUp.start(context)
                // The engine fetches the resume position's pieces along with the head and tail.
                val saved = runCatching { ResumeStore.get(context).get(item.key) }.getOrNull()
                ensureActive()
                val resume = saved?.takeIf(ResumePolicy::shouldOffer)
                TorrentStreamService.start(context, option, resume?.positionMs, resume?.durationMs)
            }
        }
        // Every start (sources sheet, Resume, Next episode, autoplay) comes through here.
        if (MobileData.shouldAsk(context)) {
            pendingStart = PendingStart(playedFileSize(option), start)
        } else {
            pendingStart = null
            start()
        }
    }

    val cancelStream: () -> Unit = {
        starting = false
        startJob?.cancel()
        TorrentStreamService.stop(context)
    }

    // After a failed direct Resume (or "Back to sources"), the title's sources sheet opens to pick another source.
    val leaveStartDialog: (Boolean) -> Unit = { openSources ->
        val fallback = directResume
        directResume = null
        cancelStream()
        if (openSources && fallback != null) sourcesRequest = fallback
    }

    /** Resume tapped: play the saved torrent without the sources sheet; no usable hash opens the sheet instead. */
    fun resumeDirect(
        entry: ResumeEntry, label: String, tmdbId: Int, season: Int?, episode: Int?, anilistId: Int?,
        originCountry: List<String>?, originalLanguage: String?, libraryTitle: String?, posterUrl: String?,
        guide: EpisodeGuide?, releaseYear: Int?, backdropUrl: String? = null
    ) {
        val option = ResumeOption.from(entry, label, season, episode, anilistId)
        if (option == null) {
            sourcesRequest = SourcesRequest(season, episode)
        } else {
            play(
                option, tmdbId, season, episode, anilistId, originCountry, originalLanguage, libraryTitle, posterUrl, guide,
                releaseYear, backdropUrl
            )
            directResume = SourcesRequest(season, episode)
        }
    }

    LaunchedEffect(starting, engineStatus.state, engineStatus.streamUrl) {
        val url = engineStatus.streamUrl
        if (starting && engineStatus.state == StreamState.READY && url != null) {
            starting = false
            startedDirectly = directResume != null
            directResume = null
            val next = playbackItem
            if (next != null && CastSession.phase.value == CastSession.Phase.CASTING) {
                // The TV is playing: the stream goes to it (same session, no disconnect) and the remote stays up.
                CastSession.loadNext(next, CastText.title(next.libraryTitle, next.title, next.season, next.episode))
                if (!MiniBarPolicy.remoteOnScreen(navController.currentDestination?.route)) openRemote()
            } else {
                playerStartPositionMs = 0L
                navController.navigate(Screen.Player.createRoute(url))
            }
        }
    }

    // The TV ended, stopped or was lost while no player is on screen (the remote's own route, or any other screen):
    // there is nothing to resume locally, so say what happened and let the stream go.
    LaunchedEffect(Unit) {
        CastSession.events.collect { event ->
            val current = navController.currentDestination?.route
            if (current?.startsWith("player/") == true) return@collect // the player resumes locally
            val message = when (event) {
                is CastSession.Event.Lost -> "Lost connection to the TV"
                is CastSession.Event.Failed -> event.message
                is CastSession.Event.Stopped -> null
            }
            message?.let { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
            TorrentStreamService.stop(context)
            if (current == Screen.CastRemote.route) navController.popBackStack()
        }
    }

    /**
     * "Next episode". On the phone: the same pack's next file (fast path), or the detail screen's sources for it. While
     * a TV plays: the same, but the player screen is swapped for the remote's own route and the TV keeps its session;
     * the new stream is put on it when the engine reports READY (see above).
     */
    fun playNextEpisode(next: NextEpisode, owner: NavBackStackEntry, hostIsPlayer: Boolean, leave: () -> Unit) {
        val call = currentPlay
        val item = playbackItem
        val casting = CastSession.phase.value == CastSession.Phase.CASTING
        if (call != null && item != null && item.isPack) {
            // Fast path: the same pack, the next file. The player leaves without stopping the service, and the
            // engine replaces its run. If the pack has no such episode the start fails, and "Back to sources"
            // (directResume) opens this show's sources for it.
            if (!casting) {
                navController.popFrom(owner)
            } else if (hostIsPlayer) {
                navController.popFrom(owner)
                openRemote()
            }
            val previous = call.option.target
            val target = previous?.copy(episode = next.episode, season = next.season ?: previous.season)
                ?: next.target
            play(
                call.option.copy(fileIdx = null, target = target), call.tmdbId, next.season, next.episode,
                item.anilistId, call.originCountry, call.originalLanguage, call.libraryTitle, call.posterUrl,
                item.guide, call.releaseYear, call.backdropUrl
            )
            directResume = SourcesRequest(next.season, next.episode)
        } else {
            // The detail screen opens its sources for that episode.
            sourcesRequest = SourcesRequest(next.season, next.episode)
            leave()
            if (casting && item != null) {
                val anilistId = item.anilistId
                val detail = when {
                    anilistId != null -> Screen.AnimeDetail.createRoute(anilistId)
                    item.libraryKind == LibraryKind.TV -> Screen.TvDetail.createRoute(item.tmdbId)
                    else -> null
                }
                detail?.let { navController.navigate(it) { launchSingleTop = true } }
            }
        }
    }

    val debridNotices = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        DebridSession.notices.collect { debridNotices.showSnackbar(it, duration = SnackbarDuration.Long) }
    }

    // Not in debug builds: a release has another app ID, so it would install next to this one. "Check now" still works.
    LaunchedEffect(Unit) {
        if (!BuildConfig.DEBUG) UpdateChecker.checkDaily(context)
    }
    val update by UpdateChecker.prompt.collectAsState()
    // Only where nothing is playing or being picked.
    if (route == Screen.Home.route || route == Screen.Settings.route) update?.let { offered ->
        fun answered() {
            UpdateChecker.close()
            scope.launch { SettingsStore.get(context).setUpdateDismissed(offered.version) }
        }
        UpdateDialog(
            update = offered,
            onDownload = {
                // Stays on offer until it is installed: the download may fail.
                UpdateChecker.close()
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(offered.url))) }
            },
            onLater = { answered() }
        )
    }

    pendingStart?.let { pending ->
        MobileDataDialog(
            sizeBytes = pending.sizeBytes,
            onAccept = {
                pendingStart = null
                MobileData.accept()
                pending.start()
            },
            onCancel = {
                pendingStart = null
                directResume = null
                // "Next" in a pack leaves the player before starting: end that stream. A cast is left alone.
                if (CastSession.phase.value == CastSession.Phase.IDLE) TorrentStreamService.stop(context)
            }
        )
    }

    if (starting) {
        StreamStartDialog(
            status = engineStatus,
            playing = playbackItem?.let { CastText.title(it.libraryTitle, it.title, it.season, it.episode) },
            onCancel = { leaveStartDialog(engineStatus.state == StreamState.ERROR) },
            onBackToSources = { leaveStartDialog(true) }
        )
    }

    // The mini casting bar sits under every screen except Home (its own bottom navigation holds the bar above it) and
    // the remote. It takes its height from the screen, so nothing scrolls behind it.
    val barBelow = miniBarVisible && route != Screen.Home.route
    Box(modifier = Modifier.fillMaxSize()) {
    Column(modifier = Modifier.fillMaxSize()) {
    NavHost(
        navController = navController,
        startDestination = Screen.Home.route,
        modifier = Modifier
            .weight(1f)
            .then(if (barBelow) Modifier.consumeWindowInsets(WindowInsets.navigationBars) else Modifier),
        // No fades: a leaving screen would stay on top for 700 ms and swallow taps meant for the one below.
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None }
    ) {
        composable(Screen.Home.route) {
            HomeScreen(
                castBar = { if (miniBarVisible) CastMiniBar(castRemote, onOpen = openRemote) },
                onMovieClick = { movieId ->
                    navController.navigate(Screen.MovieDetail.createRoute(movieId))
                },
                onTvClick = { tvId ->
                    navController.navigate(Screen.TvDetail.createRoute(tvId))
                },
                onAnimeClick = { anilistId ->
                    navController.navigate(Screen.AnimeDetail.createRoute(anilistId))
                },
                onPlay = { kind, id ->
                    val route = when (kind) {
                        LibraryKind.MOVIE -> Screen.MovieDetail.createRoute(id, play = true)
                        LibraryKind.TV -> Screen.TvDetail.createRoute(id, play = true)
                        LibraryKind.ANIME -> Screen.AnimeDetail.createRoute(id, play = true)
                    }
                    navController.navigate(route) { launchSingleTop = true }
                },
                onSettings = {
                    navController.navigate(Screen.Settings.route) { launchSingleTop = true }
                },
                onSearch = { filter ->
                    navController.navigate(Screen.Search.createRoute(filter)) { launchSingleTop = true }
                }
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
                onBack = { navController.popFrom(entry) },
                onMovieClick = { navController.navigate(Screen.MovieDetail.createRoute(it)) },
                onTvClick = { navController.navigate(Screen.TvDetail.createRoute(it)) },
                onAnimeClick = { navController.navigate(Screen.AnimeDetail.createRoute(it)) }
            )
        }

        composable(Screen.Settings.route) { entry ->
            SettingsScreen(
                onBack = { navController.popFrom(entry) },
                onLicences = { navController.navigate(Screen.Licences.route) { launchSingleTop = true } }
            )
        }

        composable(Screen.Licences.route) { entry ->
            LicencesScreen(onBack = { navController.popFrom(entry) })
        }

        composable(
            route = Screen.MovieDetail.route,
            arguments = listOf(
                navArgument("movieId") { type = NavType.IntType },
                navArgument("play") { type = NavType.BoolType; defaultValue = false }
            )
        ) { entry ->
            val viewModel: MovieDetailViewModel = viewModel()
            MovieDetailScreen(
                viewModel = viewModel,
                playOnOpen = entry.arguments?.getBoolean("play") == true,
                onBackClick = { navController.popFrom(entry) },
                onStreamClick = { option ->
                    val movie = (viewModel.detailState.value as? UiState.Success)?.data
                    play(
                        option, viewModel.movieId, null, null, null, movie?.originCountry, movie?.originalLanguage,
                        movie?.title, movie?.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" }, null,
                        yearOf(movie?.releaseDate),
                        backdropUrl = movie?.backdropPath?.let { "${ImageUrls.BACKDROP}$it" }
                    )
                },
                onResumeClick = { entry ->
                    val movie = (viewModel.detailState.value as? UiState.Success)?.data
                    resumeDirect(
                        entry, movie?.title.orEmpty(), viewModel.movieId, null, null, null,
                        movie?.originCountry, movie?.originalLanguage,
                        movie?.title, movie?.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" }, null,
                        yearOf(movie?.releaseDate),
                        backdropUrl = movie?.backdropPath?.let { "${ImageUrls.BACKDROP}$it" }
                    )
                },
                onMovieClick = { navController.navigate(Screen.MovieDetail.createRoute(it)) },
                closeSources = directResume != null,
                sourcesRequest = sourcesRequest,
                onSourcesRequestHandled = { sourcesRequest = null }
            )
        }

        composable(
            route = Screen.TvDetail.route,
            arguments = listOf(
                navArgument("tvId") { type = NavType.IntType },
                navArgument("play") { type = NavType.BoolType; defaultValue = false }
            )
        ) { entry ->
            val viewModel: TvDetailViewModel = viewModel()
            TvDetailScreen(
                viewModel = viewModel,
                playOnOpen = entry.arguments?.getBoolean("play") == true,
                onBackClick = { navController.popFrom(entry) },
                onStreamClick = { option ->
                    // The sources on screen were resolved for this season/episode, which may differ from the dropdowns.
                    val (season, episode) = viewModel.resolvedSeasonEpisode
                        ?: (viewModel.selectedSeason.value to viewModel.selectedEpisode.value)
                    val show = (viewModel.detailState.value as? UiState.Success)?.data
                    play(
                        option, viewModel.tvId, season, episode, null, show?.originCountry, show?.originalLanguage,
                        show?.name, show?.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" },
                        show?.let { tvGuide(it, viewModel.episodes.value) }, null,
                        backdropUrl = show?.backdropPath?.let { "${ImageUrls.BACKDROP}$it" }
                    )
                },
                onResumeClick = { entry, season, episode ->
                    val show = (viewModel.detailState.value as? UiState.Success)?.data
                    resumeDirect(
                        entry, show?.name.orEmpty(), viewModel.tvId, season, episode, null,
                        show?.originCountry, show?.originalLanguage,
                        show?.name, show?.posterPath?.let { "$TMDB_IMAGE_BASE_URL$it" },
                        show?.let { tvGuide(it, viewModel.episodes.value) }, null,
                        backdropUrl = show?.backdropPath?.let { "${ImageUrls.BACKDROP}$it" }
                    )
                },
                onTvClick = { navController.navigate(Screen.TvDetail.createRoute(it)) },
                closeSources = directResume != null,
                sourcesRequest = sourcesRequest,
                onSourcesRequestHandled = { sourcesRequest = null }
            )
        }

        composable(
            route = Screen.AnimeDetail.route,
            arguments = listOf(
                navArgument("anilistId") { type = NavType.IntType },
                navArgument("play") { type = NavType.BoolType; defaultValue = false }
            )
        ) { entry ->
            val viewModel: AnimeDetailViewModel = viewModel()
            AnimeDetailScreen(
                viewModel = viewModel,
                playOnOpen = entry.arguments?.getBoolean("play") == true,
                onBackClick = { navController.popFrom(entry) },
                onStreamClick = { option ->
                    val anime = (viewModel.detail.value as? UiState.Success)?.data
                    play(
                        option, 0, null, viewModel.resolvedEpisode, viewModel.anilistId, null, null,
                        anime?.title, anime?.cover, anime?.let(::animeGuide), null,
                        backdropUrl = anime?.banner
                    )
                },
                onResumeClick = { entry, episode ->
                    val anime = (viewModel.detail.value as? UiState.Success)?.data
                    resumeDirect(
                        entry, anime?.title.orEmpty(), 0, null, episode, viewModel.anilistId, null, null,
                        anime?.title, anime?.cover, anime?.let(::animeGuide), null,
                        backdropUrl = anime?.banner
                    )
                },
                onAnimeClick = { navController.navigate(Screen.AnimeDetail.createRoute(it)) },
                closeSources = directResume != null,
                sourcesRequest = sourcesRequest,
                onSourcesRequestHandled = { sourcesRequest = null }
            )
        }

        composable(
            route = Screen.Player.route,
            arguments = listOf(
                navArgument("streamUrl") { type = NavType.StringType }
            )
        ) { backStackEntry ->
            val encodedStreamUrl = backStackEntry.arguments?.getString("streamUrl") ?: ""
            val decodedStreamUrl = Screen.Player.decodeUrl(encodedStreamUrl)

            val leavePlayer: () -> Unit = {
                // A cast in progress outlives the player screen: the service and the TV keep going.
                val keepCast = CastSession.phase.value != CastSession.Phase.IDLE
                navController.popFrom(backStackEntry) { if (!keepCast) TorrentStreamService.stop(context) }
            }
            BackHandler(onBack = leavePlayer)
            PlayerScreen(
                streamUrl = decodedStreamUrl,
                engineStatus = engineStatus,
                item = playbackItem,
                mode = playerMode,
                onBackClick = leavePlayer,
                // The source list is usually open behind the player; after a direct start it is opened for this episode.
                onTryAnotherSource = {
                    val item = playbackItem
                    if (startedDirectly && item != null) sourcesRequest = SourcesRequest(item.season, item.episode)
                    leavePlayer()
                },
                onStopStream = { TorrentStreamService.stop(context) },
                onNextEpisode = { next -> playNextEpisode(next, backStackEntry, hostIsPlayer = true, leave = leavePlayer) },
                castRemote = castRemote,
                startPositionMs = playerStartPositionMs,
                languages = languages
            )
        }

        // The remote on its own: opened from the mini bar, or after "Next" while a TV plays.
        composable(Screen.CastRemote.route) { entry ->
            val phase by CastSession.phase.collectAsState()
            var leaving by remember { mutableStateOf(false) }
            LaunchedEffect(phase) {
                if (phase == CastSession.Phase.IDLE && !leaving) navController.popFrom(entry)
            }
            CastRemoteScreen(
                viewModel = castRemote,
                actions = CastRemoteActions(
                    onBack = { navController.popFrom(entry) },
                    onStopCasting = {
                        // Stop the TV and carry on on the phone from where the TV was.
                        leaving = true
                        val position = CastSession.stop()
                        val url = TorrentEngine.status.value.streamUrl
                        navController.popBackStack()
                        if (url != null) {
                            playerStartPositionMs = position
                            navController.navigate(Screen.Player.createRoute(url))
                        } else {
                            TorrentStreamService.stop(context)
                        }
                    },
                    onDisconnect = {
                        leaving = true
                        CastSession.stop()
                        TorrentStreamService.stop(context)
                        navController.popBackStack()
                    },
                    onNextEpisode = { next ->
                        playNextEpisode(next, entry, hostIsPlayer = false, leave = { navController.popFrom(entry) })
                    }
                )
            )
        }
    }
    if (barBelow) CastMiniBar(castRemote, onOpen = openRemote, modifier = Modifier.navigationBarsPadding())
    }
    SnackbarHost(debridNotices, modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding())
    }
}

/** A `play` call held back until the viewer agrees to use mobile data. */
private class PendingStart(val sizeBytes: Long?, val start: () -> Unit)

/** The arguments of one `play` call; "Next" replays them with another episode. */
private data class PlayCall(
    val option: TorrentOption,
    val tmdbId: Int,
    val originCountry: List<String>?,
    val originalLanguage: String?,
    val libraryTitle: String?,
    val posterUrl: String?,
    val releaseYear: Int?,
    val backdropUrl: String? = null
)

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

/** AniList's episode count for [anime], plus the names of its streaming episodes where AniList lists them. */
private fun animeGuide(anime: AnimeMedia): EpisodeGuide =
    EpisodeGuide.Anime(
        episodeCount = anime.episodes,
        titles = AnimeDetails.streamingByNumber(anime.streamingEpisodes)
            .mapNotNull { (number, info) -> info.title?.let { number to it } }
            .toMap()
    )

private fun yearOf(date: String?): Int? = date?.take(4)?.toIntOrNull()

/** Pops [owner]'s screen once; [beforePop] runs only when it does. See [canPop]. */
private fun NavHostController.popFrom(owner: NavBackStackEntry, beforePop: () -> Unit = {}) {
    if (canPop(owner.id, currentBackStackEntry?.id, previousBackStackEntry != null)) {
        beforePop()
        popBackStack()
    }
}
