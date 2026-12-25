package com.shinibourne.dutchman.data.cast

import android.os.SystemClock
import com.shinibourne.dutchman.data.torrent.TorrentHttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/** Position and duration as the TV reports them; each is null when the TV doesn't know it. */
data class PositionInfo(val positionMs: Long?, val durationMs: Long?)

/**
 * SOAP control of one MediaRenderer: AVTransport and RenderingControl, plus the 1 s poll that feeds [playback].
 * All calls are suspending and run on the IO dispatcher. Failures throw [CastError].
 */
class DlnaController(
    private val device: CastDevice,
    client: OkHttpClient
) {
    private val http = client.newBuilder()
        .connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    /**
     * For SetAVTransportURI and Play. LG webOS (and others) answer Play only once the video has opened, which takes
     * several seconds on a torrent stream; a 5 s read timeout gave up while the TV was still loading.
     */
    private val slowHttp = http.newBuilder()
        .readTimeout(SLOW_TIMEOUT_S, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(SLOW_TIMEOUT_S + 5, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    /** True until the TV first plays: polls may fail while it is busy opening the video. */
    @Volatile var starting: Boolean = true

    private val _playback = MutableStateFlow(CastPlaybackState())
    val playback: StateFlow<CastPlaybackState> = _playback.asStateFlow()

    private val _errors = MutableSharedFlow<CastError>(extraBufferCapacity = 8)

    /** Faults and HTTP errors, as they happen. */
    val errors: SharedFlow<CastError> = _errors.asSharedFlow()

    private var pollJob: Job? = null

    // --- AVTransport ---

    suspend fun setAvTransportUri(url: String, title: String, mime: String) {
        val didl = Didl.build(title, url, mime, TorrentHttpServer.DLNA_FEATURES)
        call(
            device.avTransportControlUrl, Soap.AV_TRANSPORT, "SetAVTransportURI",
            listOf("InstanceID" to "0", "CurrentURI" to url, "CurrentURIMetaData" to didl),
            slow = true
        )
    }

    suspend fun play() {
        call(device.avTransportControlUrl, Soap.AV_TRANSPORT, "Play", listOf("InstanceID" to "0", "Speed" to "1"), slow = true)
    }

    suspend fun pause() {
        avTransport("Pause", "InstanceID" to "0")
    }

    suspend fun stop() {
        avTransport("Stop", "InstanceID" to "0")
    }

    suspend fun seek(positionMs: Long) {
        avTransport(
            "Seek",
            "InstanceID" to "0", "Unit" to "REL_TIME", "Target" to DlnaTime.format(positionMs)
        )
    }

    suspend fun getPositionInfo(): PositionInfo {
        val v = avTransport("GetPositionInfo", "InstanceID" to "0")
        return PositionInfo(DlnaTime.parse(v["RelTime"]), DlnaTime.parse(v["TrackDuration"]))
    }

    suspend fun getTransportState(): CastTransportState {
        val v = avTransport("GetTransportInfo", "InstanceID" to "0")
        return CastTransportState.fromUpnp(v["CurrentTransportState"])
    }

    // --- RenderingControl ---

    suspend fun getVolume(): Int? {
        val v = rendering("GetVolume", "InstanceID" to "0", "Channel" to "Master")
        return v["CurrentVolume"]?.trim()?.toIntOrNull()?.coerceIn(0, 100)
    }

    suspend fun setVolume(volume: Int) {
        rendering(
            "SetVolume",
            "InstanceID" to "0", "Channel" to "Master", "DesiredVolume" to volume.coerceIn(0, 100).toString()
        )
    }

    suspend fun setMute(muted: Boolean) {
        rendering(
            "SetMute",
            "InstanceID" to "0", "Channel" to "Master", "DesiredMute" to if (muted) "1" else "0"
        )
    }

    // --- Polling ---

    /**
     * Polls GetPositionInfo and GetTransportInfo every second (GetVolume every third time) and publishes [playback].
     * [LOST_AFTER_FAILED_POLLS] failed polls in a row publish [CastTransportState.LOST]; polling then stops.
     */
    fun startPolling(scope: CoroutineScope) {
        pollJob?.cancel()
        pollJob = scope.launch(Dispatchers.IO) {
            var failures = 0
            var tick = 0
            var last: CastTransportState? = null
            while (isActive) {
                try {
                    val info = getPositionInfo()
                    val state = getTransportState()
                    val volume = if (tick % 3 == 0 && device.renderingControlUrl != null) {
                        try {
                            getVolume()
                        } catch (e: CastError) {
                            null
                        }
                    } else {
                        null
                    }
                    failures = 0
                    val previous = _playback.value
                    _playback.value = CastPlaybackState(
                        positionMs = info.positionMs ?: previous.positionMs,
                        durationMs = info.durationMs?.takeIf { it > 0 } ?: previous.durationMs,
                        state = state,
                        volume = volume ?: previous.volume,
                        seq = previous.seq + 1
                    )
                    if (state != last) {
                        CastLog.i("State ${last ?: "-"} -> $state")
                        last = state
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    failures++
                    CastLog.w("Poll failed ($failures/$LOST_AFTER_FAILED_POLLS): ${e.message}")
                    if (failures >= if (starting) LOST_AFTER_FAILED_POLLS_STARTING else LOST_AFTER_FAILED_POLLS) {
                        _playback.value = _playback.value.copy(state = CastTransportState.LOST)
                        CastLog.i("State ${last ?: "-"} -> LOST")
                        return@launch
                    }
                }
                tick++
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    /** Sets what the UI shows right away; the next poll corrects it. */
    fun publishLocal(update: (CastPlaybackState) -> CastPlaybackState) {
        _playback.value = update(_playback.value)
    }

    // --- SOAP ---

    private suspend fun avTransport(action: String, vararg args: Pair<String, String>): Map<String, String> =
        call(device.avTransportControlUrl, Soap.AV_TRANSPORT, action, args.toList())

    private suspend fun rendering(action: String, vararg args: Pair<String, String>): Map<String, String> {
        val url = device.renderingControlUrl ?: throw CastError(null, "This TV has no volume control")
        return call(url, Soap.RENDERING_CONTROL, action, args.toList())
    }

    private suspend fun call(
        url: String,
        service: String,
        action: String,
        args: List<Pair<String, String>>,
        slow: Boolean = false
    ): Map<String, String> = withContext(Dispatchers.IO) {
        val body = Soap.envelope(service, action, args).toRequestBody(CONTENT_TYPE)
        val request = try {
            Request.Builder()
                .url(url)
                .header("SOAPACTION", Soap.actionHeader(service, action))
                .post(body)
                .build()
        } catch (e: IllegalArgumentException) {
            throw CastError(null, "Bad control URL", null, e)
        }
        val started = SystemClock.elapsedRealtime()
        try {
            (if (slow) slowHttp else http).newCall(request).execute().use { response ->
                val text = response.body?.string().orEmpty()
                val took = SystemClock.elapsedRealtime() - started
                when (val result = Soap.parse(text)) {
                    is SoapResult.Fault -> {
                        CastLog.i("SOAP $action -> ${response.code} fault ${result.code} in $took ms")
                        throw fail(CastError(result.code, result.description, response.code))
                    }
                    is SoapResult.Ok -> {
                        if (!response.isSuccessful) {
                            CastLog.i("SOAP $action -> ${response.code} in $took ms")
                            throw fail(CastError(null, response.message.ifBlank { null }, response.code))
                        }
                        CastLog.i("SOAP $action -> ${response.code} in $took ms")
                        result.values
                    }
                    SoapResult.Unreadable -> {
                        CastLog.i("SOAP $action -> ${response.code} unreadable in $took ms")
                        throw fail(CastError(null, "Unreadable answer from the TV", response.code))
                    }
                }
            }
        } catch (e: IOException) {
            val took = SystemClock.elapsedRealtime() - started
            CastLog.i("SOAP $action -> failed (${e.javaClass.simpleName}) in $took ms")
            throw fail(CastError(null, e.message ?: e.javaClass.simpleName, null, e))
        }
    }

    private fun fail(error: CastError): CastError {
        _errors.tryEmit(error)
        return error
    }

    companion object {
        const val POLL_INTERVAL_MS = 1_000L
        const val LOST_AFTER_FAILED_POLLS = 3
        /** Before the first PLAYING, the session's start timeout decides; this only catches a TV that is gone. */
        const val LOST_AFTER_FAILED_POLLS_STARTING = 15
        const val SLOW_TIMEOUT_S = 25L
        /** UPnP "Transition not available": the TV is still busy with a previous URI. */
        const val FAULT_TRANSITION_NOT_AVAILABLE = 701
        private val CONTENT_TYPE = "text/xml; charset=\"utf-8\"".toMediaType()
    }
}
