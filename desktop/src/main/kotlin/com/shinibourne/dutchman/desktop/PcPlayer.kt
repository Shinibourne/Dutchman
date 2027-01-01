package com.shinibourne.dutchman.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.shinibourne.dutchman.data.AppStores
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.playback.AutoplayPolicy
import com.shinibourne.dutchman.data.playback.GeneralTrackPolicy
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.resumeEntry
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.data.playback.TrackMemory
import com.shinibourne.dutchman.data.settings.LanguagePrefs
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.data.torrent.StreamStatus
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.ui.player.AspectMode
import com.shinibourne.dutchman.ui.player.BufferingState
import com.shinibourne.dutchman.ui.player.NextEpisodeButton
import com.shinibourne.dutchman.ui.player.PlayerTitles
import com.shinibourne.dutchman.ui.player.TransferPills
import com.shinibourne.dutchman.ui.player.UpNextCard
import com.shinibourne.dutchman.ui.screens.PlayerPolicy
import com.shinibourne.dutchman.ui.screens.SlowSourcePolicy
import kotlinx.coroutines.delay
import java.io.File

private const val SAVE_EVERY_MS = 10_000L

/** The player: the phone's rules for resuming, history, languages and the next episode, with controls for a mouse. */
@Composable
internal fun PcPlayer(
    streamUrl: String,
    engine: StreamStatus,
    /** What is playing; null for a file of the viewer's own, which is not remembered. */
    item: PlaybackItem?,
    /** The language settings, read when this playback was started. */
    languages: LanguagePrefs,
    window: PcWindow,
    onBack: () -> Unit,
    onTryAnotherSource: () -> Unit,
    onStopStream: () -> Unit,
    onNextEpisode: (NextEpisode) -> Unit
) {
    val resumeStore = AppStores.resume
    val library = AppStores.library
    var error by remember { mutableStateOf<String?>(null) }

    // Playback waits until the resume question, if there is one, is answered.
    var resumeOffer by remember(item?.key) { mutableStateOf<ResumeEntry?>(null) }
    var startAt by remember(item?.key) { mutableStateOf(if (item == null) 0L else null) }
    var speed by remember { mutableFloatStateOf(1f) }
    var aspect by remember { mutableStateOf(AspectMode.FIT) }

    // One key per show or movie: a track the viewer picks is kept for its next episodes.
    val showKey = item?.let { it.anilistId?.let { id -> "anilist:$id" } ?: "tmdb:${it.tmdbId}" }
    val backend = remember(streamUrl) {
        VlcBackend(
            GeneralTrackPolicy.forTitle(item?.anilistId != null, item?.asian == true, item?.originalLanguage, showKey, languages),
            isFetching = { TorrentEngine.status.value.let { it.seekPending || it.state == StreamState.STALLED } },
            volume = PcMemory.volume
        )
    }
    val buffering by backend.bufferingState.collectAsState()
    val playing by backend.isPlaying.collectAsState()

    // The episode was finished by hand with "Next": the position saved on leaving must not undo that.
    var saveOff by remember(item?.key) { mutableStateOf(false) }

    fun save() {
        val title = item ?: return
        if (startAt == null || saveOff) return
        val position = backend.position.value
        val duration = backend.duration.value
        val decision = ResumePolicy.evaluate(position, duration)
        when (decision) {
            ResumePolicy.Decision.SAVE ->
                resumeStore.saveAsync(title.key, resumeEntry(title, position, duration))
            ResumePolicy.Decision.CLEAR -> resumeStore.clearAsync(title.key)
            ResumePolicy.Decision.SKIP -> Unit
        }
        LibraryLogic.candidate(title, position, duration, System.currentTimeMillis())
            ?.let { library.recordPlaybackAsync(decision, it, title.guide) }
    }

    /** Counts this episode as watched, wherever it was. */
    fun playNext(next: NextEpisode) {
        if (item != null && startAt != null) {
            saveOff = true
            resumeStore.clearAsync(item.key)
            LibraryLogic.candidate(item, backend.position.value, backend.duration.value, System.currentTimeMillis())
                ?.let { library.recordPlaybackAsync(ResumePolicy.Decision.CLEAR, it, item.guide) }
        }
        onNextEpisode(next)
    }

    LaunchedEffect(item?.key) {
        val title = item ?: return@LaunchedEffect
        val saved = resumeStore.get(title.key)?.takeIf(ResumePolicy::shouldOffer)
        // The small window has no room for the question.
        if (saved != null && !window.mini) resumeOffer = saved else startAt = saved?.positionMs ?: 0L
    }
    LaunchedEffect(backend, startAt) {
        val from = startAt ?: return@LaunchedEffect
        backend.prepare(streamUrl, from)
        backend.play()
        while (true) {
            delay(SAVE_EVERY_MS)
            if (backend.isPlaying.value) save()
        }
    }
    LaunchedEffect(backend, speed) { backend.setSpeed(speed) }
    LaunchedEffect(backend, aspect) { backend.setAspect(aspect) }
    LaunchedEffect(playing) { ScreenAwake.set(playing) }

    val latestSave by rememberUpdatedState(::save)
    DisposableEffect(backend) {
        backend.onFatalError = { failure -> error = failure.message }
        window.beforeClosing = { latestSave() }
        onDispose {
            latestSave()
            window.beforeClosing = null
            backend.onFatalError = {}
            backend.release()
            ScreenAwake.set(false)
        }
    }

    // Read on first sight: stopping the stream resets the engine's status.
    LaunchedEffect(engine.state) {
        if (engine.state == StreamState.ERROR && error == null) error = engine.error ?: "Stream error"
    }
    LaunchedEffect(error) {
        if (error != null) {
            backend.pause()
            onStopStream()
        }
    }

    // "This source is slow": judged anew for each time it waits.
    val waiting = PlayerPolicy.showBuffering(buffering, error != null, resumeOffer != null) && startAt != null
    val latestEngine by rememberUpdatedState(engine)
    var slow by remember(backend) { mutableStateOf(false) }
    var keepWaiting by remember(backend) { mutableStateOf(false) }
    LaunchedEffect(backend, waiting) {
        slow = false
        keepWaiting = false
        if (!waiting || item == null) return@LaunchedEffect
        val since = System.nanoTime()
        while (true) {
            delay(1_000)
            slow = !keepWaiting && SlowSourcePolicy.isSlow(
                bufferingForMs = (System.nanoTime() - since) / 1_000_000,
                downloadBytesPerSec = latestEngine.downloadSpeedBps,
                estimatedBytesPerSec = item.estimatedBytesPerSec
            )
        }
    }

    // Read live, so turning autoplay off during an episode counts.
    val autoplay by remember { AppStores.settings.autoplayNext }.collectAsState(initial = true)
    var autoplayCancelled by remember(backend) { mutableStateOf(false) }
    val position by backend.position.collectAsState()
    val duration by backend.duration.collectAsState()
    val ended = AutoplayPolicy.isEnded(
        endReported = buffering == BufferingState.ENDED, positionMs = position, durationMs = duration,
        playing = playing, buffering = buffering == BufferingState.BUFFERING
    )
    LaunchedEffect(ended) { if (!ended) autoplayCancelled = false }
    val blocked = error != null || resumeOffer != null
    val countingDown = AutoplayPolicy.shouldCountDown(ended, item?.nextEpisode != null, autoplay, blocked, autoplayCancelled)

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        backend.Surface(Modifier.fillMaxSize())

        PcControls(
            backend = backend,
            window = window,
            title = PlayerTitles.title(item?.libraryTitle, if (item?.isPack == true) engine.fileName ?: item.title else item?.title)
                ?: File(streamUrl).name,
            subtitle = item?.let { PlayerTitles.subtitle(it.libraryKind, it.season, it.episode, it.episodeTitle, it.releaseYear) },
            transfer = if (item == null) null else TransferPills.of(
                engine.state, waiting, engine.peers, engine.downloadSpeedBps, engine.debridName
            ),
            enabled = !blocked,
            speed = speed,
            onSpeedChange = { speed = it },
            aspect = aspect,
            onAspectChange = { aspect = it },
            onTrackPicked = { audio, track ->
                if (audio) track?.let { TrackMemory.rememberAudio(showKey, it) }
                else TrackMemory.rememberSubtitle(showKey, track)
            },
            nextEpisode = item?.nextEpisode,
            onNextEpisode = ::playNext,
            onBack = onBack
        )

        val next = item?.nextEpisode
        val corner = Modifier.align(Alignment.BottomEnd)
            .then(if (window.mini) Modifier.padding(8.dp) else Modifier.padding(end = 28.dp, bottom = 124.dp))
        if (next != null && countingDown) {
            UpNextCard(next, corner, onPlayNow = { playNext(next) }, onCancel = { autoplayCancelled = true }, small = window.mini)
        } else if (next != null && !blocked && !window.mini) {
            NextEpisodeButton(backend, next, corner) { playNext(next) }
        }

        if (waiting) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.onSurface)
            if (window.mini) return@Column
            if (item != null) {
                Spacer(Modifier.height(12.dp))
                Text(if (engine.debrid) "Buffering…" else "Buffering ${engine.bufferedPercent}%", color = MaterialTheme.colorScheme.onSurface)
                Text(
                    engine.debridName?.let { PlayerPolicy.debridSummary(it, engine.downloadSpeedBps) }
                        ?: PlayerPolicy.transferSummary(engine.peers, engine.downloadSpeedBps),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (slow) {
                Spacer(Modifier.height(16.dp))
                Text("This source is slow", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(8.dp))
                Row {
                    Button(onClick = onTryAnotherSource) { Text("Try another source") }
                    Spacer(Modifier.width(16.dp))
                    OutlinedButton(onClick = { keepWaiting = true }) { Text("Keep waiting", color = MaterialTheme.colorScheme.onSurface) }
                }
            }
        }

        error?.let { message ->
            Column(
                Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.9f)).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(message, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(24.dp))
                Row {
                    if (item != null) {
                        Button(onClick = onTryAnotherSource) { Text("Try another source") }
                        Spacer(Modifier.width(16.dp))
                    }
                    OutlinedButton(onClick = onBack) { Text("Back", color = MaterialTheme.colorScheme.onSurface) }
                }
            }
        }
    }

    resumeOffer?.let { saved ->
        AlertDialog(
            // Escape leaves the player, as from the player itself.
            onDismissRequest = onBack,
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text("Continue watching?") },
            confirmButton = {
                Button(
                    onClick = {
                        resumeOffer = null
                        startAt = saved.positionMs
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary
                    )
                ) { Text("Resume from ${ResumePolicy.formatPosition(saved.positionMs)}") }
            },
            dismissButton = {
                TextButton(onClick = {
                    item?.let { resumeStore.clearAsync(it.key) }
                    TorrentEngine.jumpedTo(0L, 0L) // it was fetching at the resume position
                    resumeOffer = null
                    startAt = 0L
                }) { Text("Start over") }
            }
        )
    }
}
