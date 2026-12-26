package com.shinibourne.dutchman.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.media.VolumeProviderCompat
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.MainActivity
import com.shinibourne.dutchman.data.cast.CastAction
import com.shinibourne.dutchman.data.cast.CastDevice
import com.shinibourne.dutchman.data.cast.CastMediaSessionState
import com.shinibourne.dutchman.data.cast.CastNotificationActions
import com.shinibourne.dutchman.data.cast.CastPlaybackState
import com.shinibourne.dutchman.data.cast.CastSession
import com.shinibourne.dutchman.data.cast.CastTransportState
import com.shinibourne.dutchman.data.debrid.DebridSession
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.data.torrent.StreamStatus
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class TorrentStreamService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Media session, volume provider and notification updates run on the main thread. */
    private val castScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSessionCompat? = null
    private var volumeProvider: VolumeProviderCompat? = null
    private var shownDurationMs = -2L
    private var startJob: Job? = null
    private val art = MutableStateFlow<Pair<String, Bitmap>?>(null)
    private var castView: CastView? = null
    private val imageLoader by lazy { ImageLoader(applicationContext) }

    /** What the cast notification is built from; a new value rebuilds it. */
    private data class CastView(
        val device: CastDevice,
        val media: CastSession.Media,
        val playing: Boolean,
        val art: Bitmap?
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A tap on the lock-screen or notification buttons: the service is already running in the foreground.
        castActionOf(intent?.action)?.let { action ->
            when (action) {
                CastAction.REWIND -> CastSession.skipBy(-CastNotificationActions.SKIP_MS)
                CastAction.FORWARD -> CastSession.skipBy(CastNotificationActions.SKIP_MS)
                CastAction.PLAY -> CastSession.play()
                CastAction.PAUSE -> CastSession.pause()
                CastAction.STOP -> CastSession.stopFromOutside()
            }
            return START_NOT_STICKY
        }
        createChannel()
        // A next episode starts through here while a TV plays: keep the cast notification instead of the stream one.
        val initial = castView?.let { buildCastNotification(it) } ?: buildNotification(TorrentEngine.status.value)
        if (Build.VERSION.SDK_INT >= 29) {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }

        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val startIntent = intent
        val infoHash = startIntent?.getStringExtra(EXTRA_INFO_HASH)
        if (startIntent == null || infoHash == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val fileIdx = startIntent.getIntExtra(EXTRA_FILE_IDX, -1).takeIf { it >= 0 }
        val trackers = startIntent.getStringArrayListExtra(EXTRA_TRACKERS).orEmpty()
        val runtimeSeconds = startIntent.getIntExtra(EXTRA_RUNTIME_SECONDS, -1).takeIf { it > 0 }
        val startPositionMs = startIntent.getLongExtra(EXTRA_START_POSITION_MS, -1L).takeIf { it > 0 }
        val resumeDurationMs = startIntent.getLongExtra(EXTRA_RESUME_DURATION_MS, -1L).takeIf { it > 0 }
        val target = startIntent.getIntExtra(EXTRA_TARGET_EPISODE, -1).takeIf { it >= 0 }?.let { episode ->
            EpisodeTarget(
                episode,
                startIntent.getIntExtra(EXTRA_TARGET_SEASON, -1).takeIf { it >= 0 },
                startIntent.getBooleanExtra(EXTRA_TARGET_TV, false)
            )
        }
        val appContext = applicationContext

        val option = TorrentOption(
            infoHash = infoHash,
            fileIdx = fileIdx,
            quality = "",
            sizeBytes = null,
            seeders = 0,
            label = "",
            source = null,
            trackers = trackers,
            addonBaseUrl = "",
            target = target
        )
        val startTorrent = {
            TorrentEngine.start(
                appContext, infoHash, fileIdx, trackers, runtimeSeconds, startPositionMs, resumeDurationMs, target
            )
        }
        startJob?.cancel()
        startJob = serviceScope.launch {
            val provider = runCatching { DebridSession.provider(appContext) }.getOrNull()
            ensureActive()
            if (provider == null || DebridSession.knownUncached(infoHash)) {
                startTorrent()
            } else {
                TorrentEngine.startExternal(
                    appContext,
                    provider.name,
                    open = { onCached -> DebridSession.open(provider, option, onCached) },
                    onFailure = { DebridSession.failed(provider.name, infoHash, it) },
                    fallback = startTorrent
                )
            }
        }
        observeCast()
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
    }

    private val notifyLock = Any()
    private var destroyed = false

    /** Updates the notification, unless the service is gone: nothing would ever remove it then. */
    private fun post(notification: Notification) = synchronized(notifyLock) {
        if (!destroyed) getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    override fun onDestroy() {
        // Android removes the notification before it calls this. A status update in between puts it back, showing
        // "Streaming" with nothing running, so it is removed once more after the last update.
        synchronized(notifyLock) { destroyed = true }
        clearNotification(this)
        castScope.cancel()
        releaseSession()
        serviceScope.cancel()
        CastSession.stop() // the stream is going away: the TV must not be left pointing at it
        TorrentEngine.stopAsync() // delete cache, stop seeding
        super.onDestroy()
    }

    private var castObserved = false

    /**
     * Notification and media session follow the cast: while a TV plays, a MediaStyle notification (title, "Casting to
     * {TV}", poster, -10 / play-pause / +10 / Stop) backed by a MediaSession whose PlaybackState carries the TV's
     * position, so the lock screen shows a seekable bar; when it ends the session is released and the normal stream
     * notification returns.
     */
    private fun observeCast() {
        if (castObserved) return
        castObserved = true
        castScope.launch {
            val playing = CastSession.playback.map { it.state == CastTransportState.PLAYING }.distinctUntilChanged()
            combine(CastSession.device, CastSession.media, playing, art, CastSession.phase) { device, media, isPlaying, image, phase ->
                if (device != null && media != null && phase == CastSession.Phase.CASTING) {
                    CastView(device, media, isPlaying, image?.takeIf { it.first == media.posterUrl }?.second)
                } else {
                    null
                }
            }.distinctUntilChanged().collect { view ->
                castView = view
                if (view != null) {
                    ensureSession()
                    publishMetadata(view)
                    post(buildCastNotification(view))
                } else {
                    releaseSession()
                    post(buildNotification(TorrentEngine.status.value, CastSession.device.value))
                }
            }
        }
        castScope.launch {
            CastSession.playback.collect { publishPlaybackState(it) }
        }
        castScope.launch {
            // The poster for the large icon and the lock screen, loaded once per episode.
            CastSession.media.map { it?.posterUrl }.distinctUntilChanged().collect { url ->
                if (url == null) {
                    art.value = null
                    return@collect
                }
                val result = imageLoader.execute(
                    ImageRequest.Builder(applicationContext).data(url).allowHardware(false).size(512).build()
                )
                (result as? SuccessResult)?.drawable?.toBitmap()?.let { art.value = url to it }
            }
        }
        serviceScope.launch {
            TorrentEngine.status.collect { status ->
                if (CastSession.phase.value != CastSession.Phase.CASTING) {
                    post(buildNotification(status, CastSession.device.value))
                }
            }
        }
    }

    private fun ensureSession() {
        if (session != null) return
        val created = MediaSessionCompat(this, "DutchmanCast")
        created.setCallback(object : MediaSessionCompat.Callback() {
            override fun onPlay() = CastSession.play()
            override fun onPause() = CastSession.pause()
            override fun onSeekTo(pos: Long) = CastSession.seekTo(pos)
            override fun onRewind() = CastSession.skipBy(-CastNotificationActions.SKIP_MS)
            override fun onFastForward() = CastSession.skipBy(CastNotificationActions.SKIP_MS)
            override fun onStop() = CastSession.stopFromOutside()
        })
        // The system volume slider and the volume keys (screen locked too) now drive the TV, 0..100.
        val provider = object : VolumeProviderCompat(
            VolumeProviderCompat.VOLUME_CONTROL_ABSOLUTE, 100, CastSession.playback.value.volume ?: 50
        ) {
            override fun onSetVolumeTo(volume: Int) {
                CastSession.setVolume(volume)
                currentVolume = volume
            }

            override fun onAdjustVolume(direction: Int) = CastSession.adjustVolume(direction)
        }
        created.setPlaybackToRemote(provider)
        created.isActive = true
        session = created
        volumeProvider = provider
        shownDurationMs = -2L
        publishPlaybackState(CastSession.playback.value)
    }

    private fun releaseSession() {
        val current = session ?: return
        current.isActive = false
        current.release()
        session = null
        volumeProvider = null
    }

    private fun publishMetadata(view: CastView) {
        val current = session ?: return
        shownDurationMs = CastSession.playback.value.durationMs
        val title = listOfNotNull(view.media.title, view.media.subtitle).joinToString(" · ")
        current.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "Casting to ${view.device.friendlyName}")
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, shownDurationMs)
                .apply { view.art?.let { putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, it) } }
                .build()
        )
    }

    private fun publishPlaybackState(state: CastPlaybackState) {
        val current = session ?: return
        current.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(CastMediaSessionState.ACTIONS)
                .setState(
                    CastMediaSessionState.stateOf(state.state),
                    state.positionMs,
                    CastMediaSessionState.speedOf(state.state),
                    SystemClock.elapsedRealtime()
                )
                .build()
        )
        state.volume?.let { volumeProvider?.currentVolume = it }
        // The duration arrives with the first poll: the seekable bar needs it in the metadata.
        if (state.durationMs != shownDurationMs) {
            val media = CastSession.media.value
            val device = CastSession.device.value
            if (media != null && device != null) {
                publishMetadata(CastView(device, media, state.state == CastTransportState.PLAYING, art.value?.second))
            }
        }
    }

    private fun buildCastNotification(view: CastView): Notification {
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(listOfNotNull(view.media.title, view.media.subtitle).joinToString(" · "))
            .setContentText("Casting to ${view.device.friendlyName}")
            .setLargeIcon(view.art)
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
        CastNotificationActions.forState(view.playing).forEach { action ->
            builder.addAction(iconOf(action), labelOf(action), actionIntent(action))
        }
        builder.setStyle(
            androidx.media.app.NotificationCompat.MediaStyle()
                .setMediaSession(session?.sessionToken)
                .setShowActionsInCompactView(*CastNotificationActions.COMPACT_INDICES)
        )
        return builder.build()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun actionIntent(action: CastAction): PendingIntent = PendingIntent.getService(
        this, 100 + action.ordinal,
        Intent(this, TorrentStreamService::class.java).setAction(CAST_ACTION_PREFIX + action.name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun iconOf(action: CastAction): Int = when (action) {
        CastAction.REWIND -> android.R.drawable.ic_media_rew
        CastAction.PLAY -> android.R.drawable.ic_media_play
        CastAction.PAUSE -> android.R.drawable.ic_media_pause
        CastAction.FORWARD -> android.R.drawable.ic_media_ff
        CastAction.STOP -> android.R.drawable.ic_menu_close_clear_cancel
    }

    private fun labelOf(action: CastAction): String = when (action) {
        CastAction.REWIND -> "-10 s"
        CastAction.PLAY -> "Play"
        CastAction.PAUSE -> "Pause"
        CastAction.FORWARD -> "+10 s"
        CastAction.STOP -> "Stop"
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val channel = NotificationChannel(CHANNEL_ID, "Torrent streaming", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(status: StreamStatus, castDevice: CastDevice? = CastSession.device.value): Notification {
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, TorrentStreamService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (castDevice != null) "Casting to ${castDevice.friendlyName}" else when (status.state) {
            StreamState.FETCHING_METADATA -> "Fetching metadata"
            StreamState.BUFFERING -> "Buffering ${status.bufferedPercent}%"
            StreamState.READY -> if (status.debrid) "Streaming from ${status.debridName}" else "Streaming"
            StreamState.STALLED -> if (status.debrid) "Streaming from ${status.debridName}" else "Buffering ${status.bufferedPercent}%"
            StreamState.ERROR -> "Stream error"
            StreamState.IDLE -> "Starting stream"
        }
        val text = status.error
            ?: if (status.debrid) formatSpeed(status.downloadSpeedBps)
            else "${formatSpeed(status.downloadSpeedBps)} • ${status.peers} peers"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "torrent_stream"
        private const val NOTIFICATION_ID = 1001
        const val ACTION_STOP = "com.shinibourne.dutchman.action.STOP_STREAM"
        private const val CAST_ACTION_PREFIX = "com.shinibourne.dutchman.action.CAST_"

        /** The cast button an intent action stands for; null for anything else. */
        private fun castActionOf(action: String?): CastAction? =
            if (action != null && action.startsWith(CAST_ACTION_PREFIX)) {
                CastAction.entries.firstOrNull { it.name == action.removePrefix(CAST_ACTION_PREFIX) }
            } else {
                null
            }
        private const val EXTRA_INFO_HASH = "infoHash"
        private const val EXTRA_FILE_IDX = "fileIdx"
        private const val EXTRA_TRACKERS = "trackers"
        private const val EXTRA_RUNTIME_SECONDS = "runtimeSeconds"
        private const val EXTRA_START_POSITION_MS = "startPositionMs"
        private const val EXTRA_RESUME_DURATION_MS = "resumeDurationMs"
        private const val EXTRA_TARGET_EPISODE = "targetEpisode"
        private const val EXTRA_TARGET_SEASON = "targetSeason"
        private const val EXTRA_TARGET_TV = "targetTv"

        fun formatSpeed(bytesPerSec: Long): String = when {
            bytesPerSec >= 1_048_576 -> String.format("%.1f MB/s", bytesPerSec / 1_048_576.0)
            else -> String.format("%d KB/s", bytesPerSec / 1024)
        }

        /** Resets engine status synchronously, then starts the foreground service. */
        fun start(
            context: Context,
            option: TorrentOption,
            startPositionMs: Long? = null,
            resumeDurationMs: Long? = null
        ) {
            TorrentEngine.markStarting()
            val intent = Intent(context, TorrentStreamService::class.java)
                .putExtra(EXTRA_INFO_HASH, option.infoHash)
                .putExtra(EXTRA_FILE_IDX, option.fileIdx ?: -1)
                .putStringArrayListExtra(EXTRA_TRACKERS, ArrayList(option.trackers))
                .putExtra(EXTRA_RUNTIME_SECONDS, option.runtimeSeconds ?: -1)
                .putExtra(EXTRA_START_POSITION_MS, startPositionMs ?: -1L)
                .putExtra(EXTRA_RESUME_DURATION_MS, resumeDurationMs ?: -1L)
                .putExtra(EXTRA_TARGET_EPISODE, option.target?.episode ?: -1)
                .putExtra(EXTRA_TARGET_SEASON, option.target?.season ?: -1)
                .putExtra(EXTRA_TARGET_TV, option.target?.isTv == true)
            try {
                androidx.core.content.ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                TorrentEngine.fail(e.message ?: "Could not start streaming service")
            }
        }

        /** Also called when the app starts: a killed process can leave its notification behind. */
        fun clearNotification(context: Context) {
            context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        }

        fun stop(context: Context) {
            val stopped = context.stopService(Intent(context, TorrentStreamService::class.java))
            if (!stopped) TorrentEngine.stopAsync()
        }
    }
}
