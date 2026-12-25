package com.shinibourne.dutchman.data.cast

import android.content.Context
import android.net.wifi.WifiManager
import android.os.PowerManager
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.LibraryStore
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.data.playback.ResumeStore
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.data.torrent.TorrentHttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/**
 * The one cast session of the process. The torrent run stays in [com.shinibourne.dutchman.service.TorrentStreamService]
 * (a foreground service), so the phone's screen can turn off while the TV plays.
 */
object CastSession {
    enum class Phase { IDLE, STARTING, CASTING }

    /** What ended or failed the session; the player screen turns each into local playback again. */
    sealed interface Event {
        /** The TV stopped answering. [positionMs] is the last position it reported. */
        data class Lost(val positionMs: Long) : Event

        /** Playback ended on the TV (its own remote, or the end of the video). */
        data class Stopped(val positionMs: Long) : Event

        /** Casting could not start. */
        data class Failed(val message: String) : Event
    }

    /** What the TV is playing, for the remote, the mini bar and the lock screen. */
    data class Media(
        val title: String,
        val subtitle: String?,
        val posterUrl: String?,
        val backdropUrl: String?,
        val season: Int?,
        val episode: Int?,
        val next: NextEpisode?
    )

    private const val SEEK_MIN_MS = 5_000L
    private const val SAVE_INTERVAL_MS = 10_000L
    private const val STOPPED_POLLS_TO_END = 2
    private const val START_SEEK_DELAY_MS = 1_500L
    private const val START_SEEK_CHECK_MS = 4_000L
    private const val START_SEEK_TRIES = 3
    private const val STOP_TIMEOUT_MS = 3_000L
    private const val START_TIMEOUT_MS = 45_000L
    private const val TRANSITION_RETRY_MS = 1_000L
    private const val WAKE_LOCK_MAX_MS = 6 * 60 * 60 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = OkHttpClient()

    private val _phase = MutableStateFlow(Phase.IDLE)
    val phase: StateFlow<Phase> = _phase.asStateFlow()

    private val _device = MutableStateFlow<CastDevice?>(null)

    /** The TV being cast to; null when idle. */
    val device: StateFlow<CastDevice?> = _device.asStateFlow()

    private val _playback = MutableStateFlow(CastPlaybackState())
    val playback: StateFlow<CastPlaybackState> = _playback.asStateFlow()

    private val _events = MutableSharedFlow<Event>(extraBufferCapacity = 8)
    val events: SharedFlow<Event> = _events.asSharedFlow()

    private val _media = MutableStateFlow<Media?>(null)

    /** The episode on the TV now; follows [loadNext]. Null when idle. */
    val media: StateFlow<Media?> = _media.asStateFlow()

    private val _ended = MutableStateFlow(false)

    /** The TV reported the end of the episode (see [TvEndDetector]) and there is a next one; the session stays up. */
    val ended: StateFlow<Boolean> = _ended.asStateFlow()

    private val _loadingNext = MutableStateFlow(false)

    /** The next episode is being put on the TV. */
    val loadingNext: StateFlow<Boolean> = _loadingNext.asStateFlow()

    private val _notices = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** One-line messages for whichever screen shows the session ("Couldn't play the next episode on the TV."). */
    val notices: SharedFlow<String> = _notices.asSharedFlow()

    /** What the poll loop tracks per episode; replaced by [loadNext]. */
    private class EpisodeLoop(val startPositionMs: Long) {
        var seeked = startPositionMs <= SEEK_MIN_MS
        var settled = seeked
        /** When the TV was first seen PLAYING; the start seek waits a moment after it. */
        var playingSinceNanos = 0L
        var seekAtNanos = 0L
        var seekTries = 0
        var stoppedPolls = 0
        var lastSaveAt = System.nanoTime()
        val detector = TvEndDetector()
    }

    @Volatile private var loop = EpisodeLoop(0L)

    @Volatile private var controller: DlnaController? = null
    private var castTitle: String? = null
    private var runJob: Job? = null
    private var appContext: Context? = null
    private var item: PlaybackItem? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /** Bumped by every [start], so a timer of an earlier session can tell it is not about the current one. */
    @Volatile private var sessionId = 0

    /** The TV has reported PLAYING at least once in this session. */
    @Volatile private var everPlayed = false

    /** Last position the TV reported after the start seek had landed; what local playback resumes from. */
    @Volatile private var lastGoodPositionMs = 0L

    /**
     * Starts casting [item] to [device] from [positionMs]. Returns at once; [phase] goes STARTING, then CASTING.
     * A failure ends in [Event.Failed] and [Phase.IDLE]. The caller pauses its local player.
     */
    @Synchronized
    fun start(context: Context, device: CastDevice, item: PlaybackItem, title: String, positionMs: Long) {
        if (_phase.value != Phase.IDLE) return
        val app = context.applicationContext
        appContext = app
        this.item = item
        castTitle = title
        lastGoodPositionMs = positionMs
        _device.value = device
        _playback.value = CastPlaybackState()
        _media.value = mediaOf(item, title)
        _ended.value = false
        _loadingNext.value = false
        loop = EpisodeLoop(positionMs)
        _phase.value = Phase.STARTING
        CastLog.i("Start casting to ${device.friendlyName} at $positionMs ms")
        everPlayed = false
        val id = ++sessionId
        runJob = scope.launch {
            try {
                runSession(id, app, device, item, title, positionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CastLog.w("Cast session failed", e)
                finish(Event.Failed("Couldn't cast to the TV."), stopTv = true)
            }
        }
    }

    /**
     * Stops the TV, puts the stream server back to local-only and returns where the TV was, so the caller can
     * resume local playback there. Safe to call when idle (returns 0).
     */
    fun stop(): Long {
        if (_phase.value == Phase.IDLE) return 0L
        val last = lastGoodPositionMs
        finish(event = null, stopTv = true)
        return last
    }

    /**
     * Ends the session on the TV like [stop], but tells the screens with an [Event.Stopped], so a player on screen
     * carries on locally. For the lock-screen and notification Stop.
     */
    fun stopFromOutside() {
        if (_phase.value == Phase.IDLE) return
        finish(Event.Stopped(lastGoodPositionMs), stopTv = true)
    }

    // --- Controls (the player's buttons while casting) ---

    fun play() = command(update = { it.copy(state = CastTransportState.PLAYING) }) { this.play() }

    fun pause() = command(update = { it.copy(state = CastTransportState.PAUSED) }) { this.pause() }

    fun seekTo(positionMs: Long) = command(update = { it.copy(positionMs = positionMs) }) { this.seek(positionMs) }

    /** Moves the cast to [device]: stops the TV it is on and starts the same episode on the new one, from where it was. */
    @Synchronized
    fun switchDevice(context: Context, device: CastDevice) {
        val playing = item ?: return
        val title = castTitle ?: return
        if (_phase.value == Phase.IDLE || device.udn == _device.value?.udn) return
        val position = lastGoodPositionMs
        finish(event = null, stopTv = true)
        start(context, device, playing, title, position)
    }

    /** The next episode's stream is starting: the TV loses the current one when the engine swaps runs, so a stop is expected. */
    fun beginNext() {
        if (_phase.value == Phase.CASTING) _loadingNext.value = true
    }

    /** ±10 s from where the TV is, kept inside the video. */
    fun skipBy(deltaMs: Long) {
        val state = _playback.value
        val moved = (state.positionMs + deltaMs).coerceAtLeast(0L)
        seekTo(if (state.durationMs > 0) moved.coerceAtMost(state.durationMs) else moved)
    }

    /** Volume keys, the remote's − / + and its swipe: one [CastVolume.STEP] up ([direction] > 0) or down. */
    fun adjustVolume(direction: Int) {
        val c = controller ?: return
        scope.launch {
            val current = _playback.value.volume ?: fetchVolume(c) ?: return@launch
            applyVolume(c, CastVolume.step(current, direction))
        }
    }

    /** Sets the TV volume to [percent] (clamped to 0..100). */
    fun setVolume(percent: Int) {
        val c = controller ?: return
        scope.launch { applyVolume(c, CastVolume.clamp(percent)) }
    }

    private suspend fun applyVolume(c: DlnaController, target: Int) {
        c.publishLocal { it.copy(volume = target) }
        try {
            c.setVolume(target)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CastLog.w("SetVolume failed: ${e.message}")
        }
    }

    /**
     * Puts [next] (its stream already READY in the engine) on the TV that is already connected: SetAVTransportURI and
     * Play, with no disconnect. Fails with a notice and leaves the session up.
     */
    fun loadNext(next: PlaybackItem, title: String) {
        val c = controller
        val app = appContext
        if (c == null || app == null || _phase.value != Phase.CASTING) return
        val id = sessionId
        _loadingNext.value = true
        scope.launch {
            try {
                val ip = WifiAddress.find(app)?.hostAddress
                val source = if (ip != null) TorrentEngine.setCastMode(enabled = true, host = ip) else null
                if (source == null) {
                    notice("Couldn't play the next episode on the TV.")
                    return@launch
                }
                val mime = TorrentHttpServer.mimeTypeFor(source.fileName)
                try {
                    c.setAvTransportUri(source.url, title, mime)
                } catch (e: CastError) {
                    if (e.code != DlnaController.FAULT_TRANSITION_NOT_AVAILABLE) throw e
                    delay(TRANSITION_RETRY_MS)
                    runCatching { c.stop() }
                    delay(TRANSITION_RETRY_MS)
                    c.setAvTransportUri(source.url, title, mime)
                }
                if (sessionId != id || _phase.value != Phase.CASTING) return@launch
                // A title watched before (a movie resumed, an episode half seen) starts where it was left.
                val resumeAt = runCatching { ResumeStore.get(app).get(next.key) }.getOrNull()
                    ?.takeIf(ResumePolicy::shouldOffer)?.positionMs ?: 0L
                CastLog.i("Next on the TV at $resumeAt ms")
                // From here the position, saves and the end check are about the new episode.
                this@CastSession.item = next
                castTitle = title
                lastGoodPositionMs = resumeAt
                everPlayed = false
                loop = EpisodeLoop(resumeAt)
                _ended.value = false
                _media.value = mediaOf(next, title)
                c.publishLocal { it.copy(positionMs = 0L, durationMs = -1L, state = CastTransportState.BUFFERING) }
                try {
                    c.play()
                } catch (e: CastError) {
                    if (e.code != null) throw e
                    CastLog.i("Play not answered yet; waiting for the TV")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CastLog.w("Next episode failed: ${e.message}")
                notice("Couldn't play the next episode on the TV.")
            } finally {
                _loadingNext.value = false
            }
        }
    }

    private fun notice(message: String) {
        _notices.tryEmit(message)
    }

    private fun mediaOf(item: PlaybackItem, title: String): Media {
        val subtitle = when {
            item.season != null && item.episode != null -> "S${item.season} · E${item.episode}"
            item.episode != null -> "E${item.episode}"
            else -> null
        }
        return Media(
            title = item.libraryTitle?.takeIf { it.isNotBlank() } ?: title,
            subtitle = subtitle,
            posterUrl = item.posterUrl,
            backdropUrl = item.backdropUrl,
            season = item.season,
            episode = item.episode,
            next = item.nextEpisode
        )
    }

    private suspend fun fetchVolume(c: DlnaController): Int? = try {
        c.getVolume()
    } catch (_: Exception) {
        null
    }

    private fun command(update: (CastPlaybackState) -> CastPlaybackState, block: suspend DlnaController.() -> Unit) {
        val c = controller ?: return
        scope.launch {
            c.publishLocal(update)
            try {
                c.block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                CastLog.w("Command failed: ${e.message}")
            }
        }
    }

    // --- Run ---

    private suspend fun runSession(id: Int, app: Context, device: CastDevice, item: PlaybackItem, title: String, positionMs: Long) {
        val ip = WifiAddress.find(app)?.hostAddress
        if (ip == null) {
            abort(CastText.NO_WIFI)
            return
        }
        val source = TorrentEngine.setCastMode(enabled = true, host = ip)
        if (source == null) {
            abort("The stream isn't ready yet.")
            return
        }
        val c = DlnaController(device, http)
        controller = c
        acquireLocks(app)
        // A TV left busy by an earlier attempt answers 701 "Transition not available": stop it first.
        try {
            c.stop()
        } catch (e: CastError) {
            CastLog.i("Pre-start stop ignored: ${e.code ?: e.description}")
        }
        val mime = TorrentHttpServer.mimeTypeFor(source.fileName)
        try {
            try {
                c.setAvTransportUri(source.url, title, mime)
            } catch (e: CastError) {
                if (e.code != DlnaController.FAULT_TRANSITION_NOT_AVAILABLE) throw e
                delay(TRANSITION_RETRY_MS)
                runCatching { c.stop() }
                delay(TRANSITION_RETRY_MS)
                c.setAvTransportUri(source.url, title, mime)
            }
        } catch (e: CastError) {
            abort("Couldn't start casting: ${e.description ?: e.message}")
            return
        }
        try {
            c.play()
        } catch (e: CastError) {
            // A timeout here usually means the TV is still opening the video, not that it failed: polling and the
            // start timeout decide. A real fault (the TV refused) still ends it.
            if (e.code != null) {
                abort("Couldn't start casting: ${e.description ?: e.message}")
                return
            }
            CastLog.i("Play not answered yet; waiting for the TV")
        }
        c.startPolling(scope)
        _phase.value = Phase.CASTING
        // A TV that never starts (format it can't play, stream it can't reach) must not leave the phone "casting".
        scope.launch {
            delay(START_TIMEOUT_MS)
            if (sessionId == id && !everPlayed && _phase.value == Phase.CASTING) {
                finish(Event.Failed("The TV couldn't play this video."), stopTv = true)
            }
        }

        c.playback.collect { s ->
            _playback.value = s
            val ep = loop
            // LG ends an episode in NO_MEDIA or back at 00:00 PAUSED, not only STOPPED.
            val atEnd = ep.detector.onPoll(s.state, s.positionMs, s.durationMs)
            val stoppedLike = s.state == CastTransportState.STOPPED || s.state == CastTransportState.NO_MEDIA || atEnd
            when {
                stoppedLike && s.state != CastTransportState.LOST -> {
                    // The engine replacing its run (next episode) cuts the stream: that stop is ours.
                    if (!_loadingNext.value && everPlayed && ++ep.stoppedPolls >= STOPPED_POLLS_TO_END) {
                        if (onTvStopped(ep, s)) return@collect
                    } else if (ep.stoppedPolls == 0) {
                        CastLog.i("Stop ignored: loadingNext=${_loadingNext.value} everPlayed=$everPlayed state=${s.state}")
                    }
                }
                else -> when (s.state) {
                CastTransportState.LOST -> {
                    finish(Event.Lost(lastGoodPositionMs), stopTv = false)
                    return@collect
                }
                CastTransportState.PLAYING -> {
                    everPlayed = true
                    c.starting = false
                    ep.stoppedPolls = 0
                    _ended.value = false
                    if (ep.playingSinceNanos == 0L) ep.playingSinceNanos = System.nanoTime()
                    startSeekStep(ep, s, c)
                }
                // Paused right after the start (the viewer saw 0:00): the start seek still has to happen.
                CastTransportState.PAUSED -> {
                    ep.stoppedPolls = 0
                    if (ep.playingSinceNanos != 0L) startSeekStep(ep, s, c)
                }
                else -> ep.stoppedPolls = 0
                }
            }
            if (!ep.settled && ep.seeked && s.positionMs >= ep.startPositionMs - 5_000L) ep.settled = true
            if (ep.settled && everPlayed) {
                if (!stoppedLike) lastGoodPositionMs = s.positionMs
                val now = System.nanoTime()
                if ((now - ep.lastSaveAt) / 1_000_000 >= SAVE_INTERVAL_MS &&
                    !stoppedLike && (s.state == CastTransportState.PLAYING || s.state == CastTransportState.PAUSED)
                ) {
                    ep.lastSaveAt = now
                    persist(s.positionMs, s.durationMs)
                }
            }
        }
    }

    /**
     * The start seek, while the TV plays or is paused: LG answers a seek sent right as it starts with 200 and then plays
     * from 0:00 anyway. Seek once it has played a moment, check it landed, and try again (up to START_SEEK_TRIES).
     */
    private suspend fun startSeekStep(ep: EpisodeLoop, s: CastPlaybackState, c: DlnaController) {
        val now = System.nanoTime()
        val playedMs = (now - ep.playingSinceNanos) / 1_000_000
        val sinceSeekMs = (now - ep.seekAtNanos) / 1_000_000
        val due = if (!ep.seeked) {
            playedMs >= START_SEEK_DELAY_MS
        } else {
            !ep.settled && ep.seekTries < START_SEEK_TRIES && sinceSeekMs >= START_SEEK_CHECK_MS &&
                s.positionMs < ep.startPositionMs - 5_000L
        }
        if (due) {
            ep.seeked = true
            ep.seekTries++
            ep.seekAtNanos = now
            CastLog.i("Start seek try ${ep.seekTries} to ${ep.startPositionMs} ms (TV at ${s.positionMs} ms)")
            try {
                c.seek(ep.startPositionMs)
            } catch (e: CastError) {
                CastLog.w("Start seek failed: ${e.message}")
                if (ep.seekTries >= START_SEEK_TRIES) ep.settled = true
            }
        } else if (ep.seeked && !ep.settled && ep.seekTries >= START_SEEK_TRIES && sinceSeekMs >= START_SEEK_CHECK_MS) {
            CastLog.w("Start seek never landed; saving from where the TV is")
            ep.settled = true
        }
    }

    /**
     * The TV has been STOPPED for two polls. At the end of an episode that has a next one the session stays up and
     * [ended] tells the remote to offer it (and count down when autoplay is on). Anything else - the viewer pressed
     * Stop on the TV's remote, or the last episode finished - ends the session. Returns true when it ended.
     */
    private fun onTvStopped(ep: EpisodeLoop, s: CastPlaybackState): Boolean {
        val endedHere = ep.detector.onPoll(s.state, s.positionMs, s.durationMs)
        CastLog.i(
            "End check: state=${s.state} pos=${s.positionMs} furthest=${ep.detector.furthestPositionMs} " +
                "duration=${s.durationMs} ended=$endedHere next=${item?.nextEpisode != null}"
        )
        if (endedHere && item?.nextEpisode != null) {
            if (!_ended.value) {
                // The episode counts as watched: the resume entry is cleared, the library history follows.
                persist(s.durationMs, s.durationMs)
                _ended.value = true
            }
            return false
        }
        finish(Event.Stopped(lastGoodPositionMs), stopTv = false)
        return true
    }

    private fun abort(message: String) {
        finish(Event.Failed(message), stopTv = controller != null)
    }

    /** Ends the session once: saves the position, cancels polling, closes the server to the Wi-Fi, frees locks. */
    @Synchronized
    private fun finish(event: Event?, stopTv: Boolean) {
        if (_phase.value == Phase.IDLE) return
        val c = controller
        val last = lastGoodPositionMs
        val duration = _playback.value.durationMs
        if (c != null && _phase.value == Phase.CASTING) persist(last, duration)
        controller = null
        runJob?.cancel()
        runJob = null
        c?.stopPolling()
        TorrentEngine.setCastMode(false)
        releaseLocks()
        _phase.value = Phase.IDLE
        _device.value = null
        _playback.value = CastPlaybackState()
        _media.value = null
        _ended.value = false
        _loadingNext.value = false
        item = null
        CastLog.i("Casting ended (${event?.javaClass?.simpleName ?: "stop"})")
        if (stopTv && c != null) {
            scope.launch {
                withTimeoutOrNull(STOP_TIMEOUT_MS) {
                    try {
                        c.stop()
                    } catch (e: CastError) {
                        CastLog.w("Stop failed: ${e.message}")
                    }
                }
            }
        }
        event?.let { _events.tryEmit(it) }
    }

    /** Same rules as the local player: save, clear (watched) or skip; the library history follows. */
    private fun persist(positionMs: Long, durationMs: Long) {
        val playing = item ?: return
        val app = appContext ?: return
        val decision = ResumePolicy.evaluate(positionMs, durationMs)
        val resume = ResumeStore.get(app)
        when (decision) {
            ResumePolicy.Decision.SAVE ->
                resume.saveAsync(playing.key, ResumeEntry(positionMs, durationMs, playing.infoHash, playing.fileIdx))
            ResumePolicy.Decision.CLEAR -> resume.clearAsync(playing.key)
            ResumePolicy.Decision.SKIP -> Unit
        }
        LibraryLogic.candidate(playing, positionMs, durationMs, System.currentTimeMillis())
            ?.let { LibraryStore.get(app).recordPlaybackAsync(decision, it, playing.guide) }
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks(app: Context) {
        // Keeps Wi-Fi and the CPU awake with the screen off: the TV fetches the stream from this phone.
        runCatching {
            val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wifiLock = wifi?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "dutchman:cast")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        runCatching {
            val power = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dutchman:cast")?.apply {
                setReferenceCounted(false)
                acquire(WAKE_LOCK_MAX_MS)
            }
        }
    }

    private fun releaseLocks() {
        runCatching { if (wifiLock?.isHeld == true) wifiLock?.release() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wifiLock = null
        wakeLock = null
    }
}
