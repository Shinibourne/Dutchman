package com.shinibourne.dutchman.desktop

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import androidx.savedstate.read
import com.shinibourne.dutchman.data.AppStores
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.cast.CastText
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumeOption
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.data.playback.SourcesRequest
import com.shinibourne.dutchman.data.settings.LanguagePrefs
import com.shinibourne.dutchman.data.torrent.StreamStarter
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.ui.navigation.PlayTitle
import com.shinibourne.dutchman.ui.navigation.popFrom
import com.shinibourne.dutchman.data.update.UpdateChecker
import com.shinibourne.dutchman.ui.screens.StreamStartDialog
import com.shinibourne.dutchman.ui.screens.UpdateDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.shinibourne.dutchman.data.debrid.DebridSession
import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.ui.BackKey
import com.shinibourne.dutchman.ui.navigation.Screen
import com.shinibourne.dutchman.ui.player.PipNotice
import com.shinibourne.dutchman.ui.navigation.titlePages
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.AWTEvent
import java.awt.Toolkit
import java.awt.event.AWTEventListener
import java.awt.event.MouseEvent
import java.io.File

/** Escape and the mouse's back button. */
internal class BackPress {
    var goBack: () -> Boolean = { false }

    /** Whatever is open on the page closes first, then the page. False on Home, which stays. */
    fun press(): Boolean = BackKey.press() || goBack()

    /** Compose only knows the back button by its Windows number, so this listens below it. */
    private val mouse = AWTEventListener { event ->
        if (event is MouseEvent && event.id == MouseEvent.MOUSE_PRESSED && event.button > MouseEvent.BUTTON3) {
            AppLog.i("Mouse", "button ${event.button}")
            if (event.button == if (onWindows) WINDOWS_BACK else LINUX_BACK) press()
        }
    }

    fun listen() = Toolkit.getDefaultToolkit().addAWTEventListener(mouse, AWTEvent.MOUSE_EVENT_MASK)

    private companion object {
        const val WINDOWS_BACK = 4

        /** Java counts two more for sideways scrolling. */
        const val LINUX_BACK = 6
    }
}

private const val OWN_FILE = "file"

/** Between "ready" and the player being on screen. */
private const val PAGE_CHANGE_MS = 500L

/** The source and title of one playback; "Next" plays them again with another episode. */
private data class PlayCall(val option: TorrentOption, val title: PlayTitle, val item: PlaybackItem, val languages: LanguagePrefs)

@Composable
internal fun PcApp(
    back: BackPress,
    window: PcWindow,
    /** A video of the viewer's own, given when the app was started. */
    openFile: String?
) {
    val nav = rememberNavController()
    val scope = rememberCoroutineScope()
    val notices = remember { SnackbarHostState() }
    val engine by TorrentEngine.status.collectAsState()
    var call by remember { mutableStateOf<PlayCall?>(null) }
    var starting by remember { mutableStateOf(false) }
    var startJob by remember { mutableStateOf<Job?>(null) }
    // Set while a stream starts without the sources sheet (Resume, or Next in a pack); failing that opens the sheet.
    var direct by remember { mutableStateOf<SourcesRequest?>(null) }
    var sourcesRequest by remember { mutableStateOf<SourcesRequest?>(null) }
    // The stream on screen was started that way, so there is no sources sheet behind the player to go back to.
    var startedDirectly by remember { mutableStateOf(false) }

    DisposableEffect(nav) {
        back.goBack = { nav.previousBackStackEntry != null && nav.popBackStack() }
        onDispose { back.goBack = { false } }
    }
    LaunchedEffect(Unit) { DebridSession.notices.collect { notices.showSnackbar(it) } }
    LaunchedEffect(Unit) { UpdateChecker.checkDaily() }
    LaunchedEffect(openFile) { if (openFile != null) nav.navigate(Screen.Player.createRoute(OWN_FILE)) }

    fun play(option: TorrentOption, title: PlayTitle) {
        direct = null
        // VLC plays everything here.
        val item = title.item(option, exoCanPlay = true)
        TorrentEngine.markStarting() // no stale READY while the resume position is read
        starting = true
        startJob?.cancel()
        startJob = scope.launch {
            val languages = runCatching { AppStores.settings.languagePrefs.first() }.getOrDefault(LanguagePrefs())
            // The engine fetches the pieces at the resume position along with the start.
            val resume = runCatching { AppStores.resume.get(item.key) }.getOrNull()?.takeIf(ResumePolicy::shouldOffer)
            ensureActive()
            call = PlayCall(option, title, item, languages)
            StreamStarter.start(option, resume?.positionMs, resume?.durationMs)
        }
    }

    fun stopStream() {
        starting = false
        startJob?.cancel()
        TorrentEngine.stop()
    }

    /** [openSources]: to pick another source, where none are open behind the dialog. */
    fun leaveStart(openSources: Boolean) {
        val request = direct
        direct = null
        stopStream()
        if (openSources && request != null) sourcesRequest = request
    }

    /** Plays the source it was left with; without a usable one the sources open. */
    fun resume(entry: ResumeEntry, label: String, title: PlayTitle) {
        val option = ResumeOption.from(entry, label, title.season, title.episode, title.anilistId)
        if (option == null) {
            sourcesRequest = SourcesRequest(title.season, title.episode)
        } else {
            play(option, title)
            direct = SourcesRequest(title.season, title.episode)
        }
    }

    LaunchedEffect(starting, engine.state, engine.streamUrl) {
        val url = engine.streamUrl
        if (starting && engine.state == StreamState.READY && url != null) {
            starting = false
            startedDirectly = direct != null
            direct = null
            nav.navigate(Screen.Player.createRoute(url))
        }
    }

    val page by nav.currentBackStackEntryAsState()
    val inPlayer = page?.destination?.route == Screen.Player.route
    // The small window is for a video, or the wait for the next episode; anything else needs the room.
    val loading = starting && engine.state != StreamState.ERROR
    LaunchedEffect(window.mini, inPlayer, loading) {
        if (window.mini && !inPlayer && !loading) {
            delay(PAGE_CHANGE_MS)
            window.grow(stillPlaying = false)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            NavHost(
                navController = nav,
                startDestination = Screen.Home.route,
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None }
            ) {
                titlePages(
                    nav,
                    onPlay = { option, title -> play(option, title) },
                    onResume = { entry, label, title -> resume(entry, label, title) },
                    closeSources = { direct != null },
                    sourcesRequest = { sourcesRequest },
                    onSourcesRequestHandled = { sourcesRequest = null }
                )

                composable(
                    route = Screen.Player.route,
                    arguments = listOf(navArgument("streamUrl") { type = NavType.StringType })
                ) { entry ->
                    val address = remember { Screen.Player.decodeUrl(entry.arguments?.read { getString("streamUrl") }.orEmpty()) }
                    // A file of the viewer's own has nothing to do with the last title.
                    val playing = remember { call.takeIf { address != OWN_FILE } }
                    val url = if (address == OWN_FILE) File(openFile.orEmpty()).absolutePath else address
                    val leave = { nav.popFrom(entry) { stopStream() } }
                    PcPlayer(
                        streamUrl = url,
                        engine = engine,
                        item = playing?.item,
                        languages = playing?.languages ?: remember { LanguagePrefs() },
                        window = window,
                        onBack = leave,
                        onTryAnotherSource = {
                            val item = playing?.item
                            if (startedDirectly && item != null) sourcesRequest = SourcesRequest(item.season, item.episode)
                            leave()
                        },
                        onStopStream = { stopStream() },
                        onNextEpisode = { next ->
                            val sameTorrent = playing?.let { StreamStarter.nextInPack(it.option, next) }
                            if (playing != null && sameTorrent != null) {
                                // The same pack, its next file. Should the start fail, it offers this show's sources.
                                nav.popFrom(entry)
                                play(sameTorrent, playing.title.copy(season = next.season, episode = next.episode))
                                direct = SourcesRequest(next.season, next.episode)
                            } else {
                                sourcesRequest = SourcesRequest(next.season, next.episode)
                                leave()
                            }
                        }
                    )
                }
            }
            if (window.mini && !inPlayer) PipNotice(null)
            SnackbarHost(notices, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }

    val update by UpdateChecker.prompt.collectAsState()
    // Only where nothing is playing or being picked.
    if (!starting && page?.destination?.route in listOf(Screen.Home.route, Screen.Settings.route)) update?.let { offered ->
        UpdateDialog(
            update = offered,
            onDownload = {
                // Stays on offer until it is installed: the download may fail.
                UpdateChecker.close()
                PcLinks.openUri(offered.url)
            },
            onLater = {
                UpdateChecker.close()
                scope.launch { AppStores.settings.setUpdateDismissed(offered.version) }
            }
        )
    }

    if (starting && !window.mini) {
        StreamStartDialog(
            status = engine,
            playing = call?.item?.let { CastText.title(it.libraryTitle, it.title, it.season, it.episode) },
            onCancel = { leaveStart(engine.state == StreamState.ERROR) },
            onBackToSources = { leaveStart(true) }
        )
    }
}
