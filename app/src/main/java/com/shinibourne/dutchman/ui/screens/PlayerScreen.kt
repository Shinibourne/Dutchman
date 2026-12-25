package com.shinibourne.dutchman.ui.screens

import androidx.compose.material3.ButtonDefaults
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.os.SystemClock
import android.view.WindowManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.shinibourne.dutchman.data.settings.LanguagePrefs
import com.shinibourne.dutchman.data.settings.SettingsStore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.shinibourne.dutchman.data.cast.CastDevice
import com.shinibourne.dutchman.data.cast.CastSession
import com.shinibourne.dutchman.data.cast.CastText
import com.shinibourne.dutchman.presentation.viewmodel.CastRemoteViewModel
import com.shinibourne.dutchman.ui.player.CastRemoteActions
import com.shinibourne.dutchman.ui.player.CastRemoteScreen
import com.shinibourne.dutchman.ui.player.CastSheet
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.shinibourne.dutchman.data.playback.AutoplayPolicy
import com.shinibourne.dutchman.data.playback.NextButtonPolicy
import com.shinibourne.dutchman.data.playback.GeneralTrackPolicy
import com.shinibourne.dutchman.data.playback.TrackMemory
import com.shinibourne.dutchman.data.playback.NextButtonState
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.LibraryStore
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.data.playback.ResumeStore
import com.shinibourne.dutchman.data.torrent.StreamPlan
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.data.torrent.StreamStatus
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.ui.player.AspectMode
import com.shinibourne.dutchman.ui.player.BackendKind
import com.shinibourne.dutchman.ui.player.BackendPolicy
import com.shinibourne.dutchman.ui.player.BufferingState
import com.shinibourne.dutchman.ui.player.ExoBackend
import com.shinibourne.dutchman.ui.player.FailureAction
import com.shinibourne.dutchman.ui.player.PlaybackBackend
import com.shinibourne.dutchman.ui.player.PlayerControls
import com.shinibourne.dutchman.ui.player.PlayerMode
import com.shinibourne.dutchman.ui.player.PlayerTitles
import com.shinibourne.dutchman.ui.player.TransferPills
import com.shinibourne.dutchman.ui.player.otherBackend
import com.shinibourne.dutchman.ui.player.VlcWarmUp
import com.shinibourne.dutchman.ui.player.SessionBackendMemory
import com.shinibourne.dutchman.ui.player.VlcBackend
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first

private const val COMPATIBILITY_PLAYER_TOAST = "Switched to compatibility player"

@Composable
fun PlayerScreen(
    streamUrl: String,
    engineStatus: StreamStatus,
    /** What is playing; null disables resume tracking. */
    item: PlaybackItem?,
    /** The "Default player" setting, read when this playback was started. */
    mode: PlayerMode,
    onBackClick: () -> Unit,
    onTryAnotherSource: () -> Unit,
    /** Stops the torrent service. Called as soon as an error overlay appears; leaving the screen stops it too. */
    onStopStream: () -> Unit,
    /** The "Next" button was tapped; the caller starts that episode. Only offered when [item] has a next episode. */
    onNextEpisode: (NextEpisode) -> Unit = {},
    /** State of the cast remote, shown here in place of the video while a TV plays. */
    castRemote: CastRemoteViewModel,
    /**
     * Where local playback starts when this screen opens after "Stop casting" on the remote's own route; the resume
     * prompt is skipped then. 0 for an ordinary start.
     */
    startPositionMs: Long = 0L,
    /** The language settings, read when this playback was started. */
    languages: LanguagePrefs = LanguagePrefs()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val currentItem by rememberUpdatedState(item)
    val resumeStore = remember(context) { ResumeStore.get(context) }
    val libraryStore = remember(context) { LibraryStore.get(context) }

    var errorMessage by remember { mutableStateOf<String?>(null) }
    // Set only when no backend is left to try (ExoPlayer switched to LibVLC already, or the mode forbids it).
    var formatError by remember { mutableStateOf(false) }
    // Captured on first sight: stopping the service resets the engine status to IDLE.
    var engineError by remember { mutableStateOf<String?>(null) }
    var wasPlayingState by remember { mutableStateOf(false) }

    // Playback is held back until the resume prompt (if any) is answered.
    var resumeOffer by remember(item?.key) { mutableStateOf<ResumeEntry?>(null) }
    var resumeResolved by remember(item?.key) { mutableStateOf(item == null) }

    var backendKind by remember(streamUrl, item?.key) {
        mutableStateOf(
            BackendPolicy.initialBackend(
                mode = mode,
                exoCanPlay = item?.exoCanPlay ?: true,
                remembered = item?.let { SessionBackendMemory.get(it.infoHash, it.fileIdx) },
                isAnime = item?.anilistId != null
            )
        )
    }
    // Where the next backend starts: the resume position, or where ExoPlayer was when it handed over to LibVLC.
    var handoffPositionMs by remember(streamUrl) { mutableLongStateOf(startPositionMs) }
    var speed by remember { mutableFloatStateOf(1f) }
    var aspect by remember { mutableStateOf(AspectMode.FIT) }
    // Set once the viewer picks a backend by hand, so ExoPlayer's "prefer VLC" request doesn't bounce them back.
    var backendPickedByUser by remember(streamUrl, item?.key) { mutableStateOf(false) }

    val isAnime = item?.anilistId != null
    val isAsian = item?.asian == true
    // One key per show (or movie): a track the viewer picks is kept for its next episodes this session.
    val trackShowKey = item?.let { it.anilistId?.let { id -> "anilist:$id" } ?: "tmdb:${it.tmdbId}" }
    val trackDefaults = GeneralTrackPolicy.forTitle(isAnime, isAsian, item?.originalLanguage, trackShowKey, languages)
    val backend = remember(context, streamUrl, backendKind) {
        when (backendKind) {
            BackendKind.EXO -> ExoBackend(context, trackDefaults)
            BackendKind.VLC -> VlcBackend(
                context,
                isFetching = {
                    val status = TorrentEngine.status.value
                    status.seekPending || status.state == StreamState.STALLED
                },
                trackDefaults = trackDefaults,
                rendersAss = isAnime
            )
        }
    }
    val currentBackend by rememberUpdatedState(backend)
    val bufferingState by backend.bufferingState.collectAsState()

    // Casting: the TV is driven through [castBackend], which the shared controls use instead of the local backend.
    val castPhase by CastSession.phase.collectAsState()
    val castDevice by CastSession.device.collectAsState()
    val castActive = castPhase != CastSession.Phase.IDLE
    val casting = castPhase == CastSession.Phase.CASTING
    var castSheetOpen by remember { mutableStateOf(false) }
    // From the cast start until local playback is back: the TV's polls save the progress, not the local player.
    var castOwnsProgress by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()

    fun startPlayback() {
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            currentBackend.play()
        } else {
            // Backgrounded while deciding: the lifecycle observer resumes playback.
            wasPlayingState = true
        }
    }

    /** Casting is over: local playback continues at [positionMs] (or where it was paused when null). */
    fun resumeLocal(positionMs: Long?) {
        castOwnsProgress = false
        if (positionMs != null) currentBackend.seekTo(positionMs)
        startPlayback()
    }

    fun startCast(device: CastDevice) {
        val playing = currentItem ?: return
        // Cast while the "Resume from …?" prompt is up: the viewer meant to resume, so the TV starts there.
        val offered = resumeOffer
        val position = offered?.positionMs ?: currentBackend.position.value
        resumeOffer = null
        castSheetOpen = false
        castOwnsProgress = true
        currentBackend.pause()
        CastSession.start(
            context, device, playing,
            CastText.title(playing.libraryTitle, playing.title, playing.season, playing.episode),
            position
        )
    }

    // The session ends by itself when the TV is lost, stops or can't be started; the player carries on locally.
    LaunchedEffect(Unit) {
        CastSession.events.collect { event ->
            when (event) {
                is CastSession.Event.Lost -> {
                    resumeLocal(event.positionMs)
                    uiScope.launch { snackbar.showSnackbar("Lost connection to the TV") }
                }
                is CastSession.Event.Stopped -> resumeLocal(event.positionMs)
                is CastSession.Event.Failed -> {
                    resumeLocal(null)
                    uiScope.launch { snackbar.showSnackbar(event.message) }
                }
            }
        }
    }

    // Leaving the player does not end the cast: the TV keeps playing and the mini bar opens the remote again.

    // Set once "Next" is tapped: the episode was finished by hand, so the position saved on leaving must not undo it.
    var persistenceOff by remember(item?.key) { mutableStateOf(false) }

    fun persistPosition(source: PlaybackBackend) {
        val playing = currentItem ?: return
        if (!resumeResolved || persistenceOff || castOwnsProgress) return
        val duration = source.duration.value
        val position = source.position.value
        val decision = ResumePolicy.evaluate(position, duration)
        when (decision) {
            ResumePolicy.Decision.SAVE ->
                resumeStore.saveAsync(playing.key, ResumeEntry(position, duration, playing.infoHash, playing.fileIdx))
            ResumePolicy.Decision.CLEAR -> resumeStore.clearAsync(playing.key)
            ResumePolicy.Decision.SKIP -> Unit
        }
        // The library history follows the same decision.
        LibraryLogic.candidate(playing, position, duration, System.currentTimeMillis())
            ?.let { libraryStore.recordPlaybackAsync(decision, it, playing.guide) }
    }

    /** "Next" tapped: counts this episode as watched, whatever the position, and hands over to the caller. */
    fun playNext(next: NextEpisode) {
        val playing = currentItem
        if (playing != null && resumeResolved) {
            persistenceOff = true
            resumeStore.clearAsync(playing.key)
            LibraryLogic.candidate(
                playing, currentBackend.position.value, currentBackend.duration.value, System.currentTimeMillis()
            )?.let { libraryStore.recordPlaybackAsync(ResumePolicy.Decision.CLEAR, it, playing.guide) }
        }
        onNextEpisode(next)
    }

    // Loads the stream into each new backend once the resume check is answered, so it opens at the right position
    // instead of reading from 0 and seeking afterwards.
    LaunchedEffect(backend, resumeResolved) {
        if (!resumeResolved) return@LaunchedEffect
        backend.prepare(streamUrl, handoffPositionMs)
        startPlayback()
    }

    LaunchedEffect(backend, speed) { backend.setSpeed(speed) }
    LaunchedEffect(backend, aspect) { backend.setAspect(aspect) }

    // Remember which backend actually worked for this source until the process ends.
    LaunchedEffect(backend) {
        backend.isPlaying.first { it }
        currentItem?.let { SessionBackendMemory.record(it.infoHash, it.fileIdx, backend.kind) }
    }

    LaunchedEffect(bufferingState) {
        if (bufferingState == BufferingState.READY) errorMessage = null
    }

    // "This source is slow": judged per buffering period, on the live engine rate vs. the file's bitrate.
    val latestEngineStatus by rememberUpdatedState(engineStatus)
    var slowSource by remember(backend) { mutableStateOf(false) }
    var keepWaiting by remember(backend) { mutableStateOf(false) }
    val bufferingOverlayWanted =
        PlayerPolicy.showBuffering(bufferingState, formatError || engineError != null || errorMessage != null, resumeOffer != null)
    LaunchedEffect(backend, bufferingOverlayWanted) {
        if (!bufferingOverlayWanted) {
            slowSource = false
            keepWaiting = false // the next buffering period starts fresh
            return@LaunchedEffect
        }
        val startedAt = SystemClock.elapsedRealtime()
        val estimated = currentItem?.estimatedBytesPerSec ?: StreamPlan.DEFAULT_BYTES_PER_SEC
        while (true) {
            delay(1_000)
            slowSource = !keepWaiting && SlowSourcePolicy.isSlow(
                bufferingForMs = SystemClock.elapsedRealtime() - startedAt,
                downloadBytesPerSec = latestEngineStatus.downloadSpeedBps,
                estimatedBytesPerSec = estimated
            )
        }
    }

    LaunchedEffect(item?.key) {
        val playing = item ?: return@LaunchedEffect
        if (startPositionMs > 0) {
            // Back from the TV at its position: no resume prompt.
            resumeResolved = true
            return@LaunchedEffect
        }
        val saved = resumeStore.get(playing.key)
        if (saved != null && ResumePolicy.shouldOffer(saved)) {
            resumeOffer = saved
        } else {
            resumeResolved = true
        }
    }

    // Periodic save so a crash or a killed process still resumes close to where playback was.
    LaunchedEffect(backend, resumeResolved) {
        if (!resumeResolved) return@LaunchedEffect
        while (true) {
            delay(RESUME_SAVE_INTERVAL_MS)
            if (backend.isPlaying.value) persistPosition(backend)
        }
    }

    LaunchedEffect(formatError) {
        if (formatError) {
            currentBackend.pause()
            onStopStream()
        }
    }

    LaunchedEffect(engineStatus.state) {
        if (engineStatus.state == StreamState.ERROR && engineError == null) {
            engineError = engineStatus.error ?: "Stream error"
            currentBackend.pause()
            onStopStream()
        }
    }

    // Full-screen landscape for as long as the player is on screen.
    val activity = remember(context) { context.findActivity() }
    DisposableEffect(activity, castActive) {
        val host = activity ?: return@DisposableEffect onDispose { }
        // The cast remote is laid out for portrait and landscape: the screen is left free while a TV plays.
        if (castActive) return@DisposableEffect onDispose { }
        val window = host.window
        val previousOrientation = host.requestedOrientation
        host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insetsController = WindowInsetsControllerCompat(window, window.decorView)
        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            host.requestedOrientation = previousOrientation
        }
    }

    // Backend failure handling and lifecycle pause/resume. Releases the backend when it is replaced or the screen leaves.
    DisposableEffect(lifecycleOwner, backend) {
        backend.onFatalError = { failure ->
            if (backend === currentBackend) {
                when (BackendPolicy.onFatalError(mode, backend.kind, failure.reason)) {
                    FailureAction.SWITCH_TO_VLC -> {
                        // The rest of this torrent (the pack's other episodes) goes straight to VLC.
                        currentItem?.let { SessionBackendMemory.recordExoCantDecode(it.infoHash) }
                        handoffPositionMs = backend.position.value
                        backendKind = BackendKind.VLC
                        Toast.makeText(context, COMPATIBILITY_PLAYER_TOAST, Toast.LENGTH_SHORT).show()
                    }
                    FailureAction.SHOW_FORMAT_ERROR -> formatError = true
                    FailureAction.SHOW_PLAYBACK_ERROR -> errorMessage = failure.message ?: "Playback error occurred"
                }
            }
        }
        backend.onPreferVlc = {
            if (backend === currentBackend && mode == PlayerMode.AUTO && !backendPickedByUser) {
                handoffPositionMs = maxOf(handoffPositionMs, backend.position.value)
                // Only ExoPlayer asks for this, on finding ASS subtitles.
                if (currentItem?.asian == true) VlcWarmUp.start(context)
                backendKind = BackendKind.VLC
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> {
                    wasPlayingState = backend.playRequested || wasPlayingState
                    backend.pause()
                    persistPosition(backend)
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (wasPlayingState && errorMessage == null && !formatError && engineError == null &&
                        resumeOffer == null && !castOwnsProgress
                    ) {
                        backend.play()
                    }
                    wasPlayingState = false
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            persistPosition(backend)
            backend.onFatalError = {}
            backend.onPreferVlc = {}
            backend.release()
        }
    }

    val blockedByError = formatError || engineError != null || errorMessage != null

    // Autoplay: read live, so turning it off in Settings mid-episode counts.
    val settingsStore = remember(context) { SettingsStore.get(context) }
    val autoplayNext by remember(settingsStore) { settingsStore.autoplayNext }.collectAsState(initial = true)
    var autoplayCancelled by remember(backend) { mutableStateOf(false) }
    val playbackPosition by backend.position.collectAsState()
    val playbackDuration by backend.duration.collectAsState()
    val playbackPlaying by backend.isPlaying.collectAsState()
    val ended = AutoplayPolicy.isEnded(
        endReported = bufferingState == BufferingState.ENDED,
        positionMs = playbackPosition,
        durationMs = playbackDuration,
        playing = playbackPlaying,
        buffering = bufferingState == BufferingState.BUFFERING
    )
    // A seek back after the end (or a replay) arms the countdown again for the next time it ends.
    LaunchedEffect(ended) {
        if (!ended) autoplayCancelled = false
    }
    val countingDown = AutoplayPolicy.shouldCountDown(
        ended = ended,
        hasNext = item?.nextEpisode != null,
        autoplayOn = autoplayNext,
        blocked = blockedByError || resumeOffer != null,
        cancelled = autoplayCancelled
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim)
    ) {
        key(backend) {
            backend.Surface(Modifier.fillMaxSize())
        }

        val showBuffering = !castActive && PlayerPolicy.showBuffering(bufferingState, blockedByError, resumeOffer != null)

        // A pack's label names the episode it was picked for; after "Next" the engine's chosen file is the truth.
        val sourceLabel = if (item?.isPack == true) engineStatus.fileName ?: item.title else item?.title

        if (!castActive) PlayerControls(
            backend = backend,
            title = PlayerTitles.title(item?.libraryTitle, sourceLabel),
            subtitle = item?.let {
                PlayerTitles.subtitle(it.libraryKind, it.season, it.episode, it.episodeTitle, it.releaseYear)
            },
            transfer = TransferPills.of(
                state = engineStatus.state,
                backendBuffering = showBuffering,
                peers = engineStatus.peers,
                downloadBytesPerSec = engineStatus.downloadSpeedBps,
                debridName = engineStatus.debridName
            ),
            enabled = !blockedByError && resumeOffer == null && (castPhase != CastSession.Phase.STARTING),
            onTrackPicked = { audio, track ->
                if (audio) track?.let { TrackMemory.rememberAudio(trackShowKey, it) }
                else TrackMemory.rememberSubtitle(trackShowKey, track)
            },
            speed = speed,
            onSpeedChange = { speed = it },
            aspect = aspect,
            onAspectChange = { aspect = it },
            onSwitchPlayer = {
                // Same hand-over as the ExoPlayer -> LibVLC fallback: the new backend opens at the current position.
                handoffPositionMs = backend.position.value
                backendPickedByUser = true
                backendKind = otherBackend(backend.kind)
            },
            nextEpisode = item?.nextEpisode,
            onNextEpisode = { playNext(it) },
            onBack = onBackClick,
            buffering = showBuffering,
            onCast = if (item != null && resumeResolved && !blockedByError) {
                { castSheetOpen = true }
            } else {
                null
            },
            casting = false
        )

        if (castActive) {
            CastRemoteScreen(
                viewModel = castRemote,
                actions = CastRemoteActions(
                    onBack = onBackClick,
                    onStopCasting = { resumeLocal(CastSession.stop()) },
                    onDisconnect = {
                        // Stops the TV and leaves the phone's player paused where it was.
                        castOwnsProgress = false
                        CastSession.stop()
                    },
                    onNextEpisode = { onNextEpisode(it) }
                )
            )
        }

        SnackbarHost(
            hostState = snackbar,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp)
        )

        // Above the controls' bottom bar, so the two never overlap.
        val nextEpisode = item?.nextEpisode
        if (nextEpisode != null && countingDown && !castActive) {
            UpNextCard(
                next = nextEpisode,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 28.dp, bottom = 124.dp),
                onPlayNow = { playNext(nextEpisode) },
                onCancel = { autoplayCancelled = true }
            )
        } else if (nextEpisode != null && !blockedByError && resumeOffer == null && !castActive) {
            NextEpisodeButton(
                backend = backend,
                next = nextEpisode,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 28.dp, bottom = 124.dp),
                onClick = { playNext(nextEpisode) }
            )
        }

        // The backend is waiting for data; the percentage is the engine's read-ahead window.
        // The engine's STALLED state is deliberately not used here (it's for logs only).
        if (showBuffering) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurface)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = if (engineStatus.debrid) "Buffering…" else "Buffering ${engineStatus.bufferedPercent}%",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = engineStatus.debridName?.let { PlayerPolicy.debridSummary(it, engineStatus.downloadSpeedBps) }
                        ?: PlayerPolicy.transferSummary(engineStatus.peers, engineStatus.downloadSpeedBps),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (slowSource) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = "This source is slow",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row {
                        Button(onClick = onTryAnotherSource) { Text("Try another source") }
                        Spacer(modifier = Modifier.width(16.dp))
                        OutlinedButton(onClick = {
                            keepWaiting = true
                            slowSource = false
                        }) { Text("Keep waiting", color = MaterialTheme.colorScheme.onSurface) }
                    }
                }
            }
        }

        // Unsupported format / engine failure: offer another source.
        val blockingMessage = when {
            formatError -> PlaybackErrors.UNSUPPORTED_FORMAT_MESSAGE
            else -> engineError
        }
        if (blockingMessage != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.9f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = blockingMessage,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Row {
                        Button(onClick = onTryAnotherSource) { Text("Try another source") }
                        Spacer(modifier = Modifier.width(16.dp))
                        OutlinedButton(onClick = onBackClick) { Text("Back", color = MaterialTheme.colorScheme.onSurface) }
                    }
                }
            }
        }

        // Error Overlay (other playback errors)
        errorMessage?.takeIf { blockingMessage == null }?.let { msg ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.85f)),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Playback Failed",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Row {
                        Button(onClick = {
                            errorMessage = null
                            backend.prepare(streamUrl, backend.position.value)
                            backend.play()
                        }) {
                            Text("Retry")
                        }
                        Spacer(modifier = Modifier.width(16.dp))
                        OutlinedButton(onClick = onBackClick) {
                            Text("Go Back", color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }
    }

    if (castSheetOpen) {
        CastSheet(onDismiss = { castSheetOpen = false }, onPick = { startCast(it) })
    }

    resumeOffer?.let { saved ->
        AlertDialog(
            // Back from the prompt leaves the player, same as back from the player itself.
            onDismissRequest = onBackClick,
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text("Continue watching?") },
            confirmButton = {
                Button(
                    onClick = {
                        resumeOffer = null
                        handoffPositionMs = saved.positionMs
                        resumeResolved = true
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) {
                    Text("Resume from ${ResumePolicy.formatPosition(saved.positionMs)}")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    item?.let { resumeStore.clearAsync(it.key) }
                    resumeOffer = null
                    resumeResolved = true
                }) {
                    Text("Start over")
                }
            }
        )
    }
}

/** "Up next · S1 · E6 · Playing in 5", counting down to [onPlayNow]; Cancel keeps the player where it is. */
@Composable
private fun UpNextCard(
    next: NextEpisode,
    modifier: Modifier,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit
) {
    val playNow by rememberUpdatedState(onPlayNow)
    var remaining by remember(next) { mutableIntStateOf(AutoplayPolicy.COUNTDOWN_SECONDS) }
    LaunchedEffect(next) {
        while (remaining > 0) {
            delay(1_000)
            remaining--
        }
        playNow()
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "UP NEXT",
            color = MaterialTheme.colorScheme.primary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp
        )
        Text(
            text = next.label,
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Playing in $remaining",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 12.sp
        )
        Spacer(modifier = Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onPlayNow,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary
                )
            ) { Text("Play now ▶") }
            OutlinedButton(onClick = onCancel) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** "Next: S1 · E6 ▶", shown near the end of the episode and hidden again by a seek back. */
@Composable
private fun NextEpisodeButton(
    backend: PlaybackBackend,
    next: NextEpisode,
    modifier: Modifier,
    onClick: () -> Unit
) {
    var state by remember(backend) { mutableStateOf(NextButtonState()) }
    LaunchedEffect(backend) {
        combine(backend.position, backend.duration) { position, duration -> position to duration }
            .collect { (position, duration) -> state = NextButtonPolicy.update(state, position, duration) }
    }
    if (state.visible) {
        Button(
            onClick = onClick,
            modifier = modifier,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            )
        ) {
            Text("Next: ${next.label} ▶")
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private const val RESUME_SAVE_INTERVAL_MS = 10_000L
