package com.shinibourne.dutchman.data.cast

import android.content.Context
import android.net.wifi.WifiManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * Finds MediaRenderers with SSDP. Results are kept for the process; [refresh] searches again.
 * Searching takes about 4 s: three M-SEARCH packets 300 ms apart, then listening until the time is up.
 */
object CastDiscovery {
    private const val SEND_COUNT = 3
    private const val SEND_GAP_MS = 300L
    private const val LISTEN_MS = 4_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private var searchedOnce = false

    private val _devices = MutableStateFlow<List<CastDevice>>(emptyList())
    val devices: StateFlow<List<CastDevice>> = _devices.asStateFlow()

    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    /** Why the list is empty and no search runs (no Wi-Fi), or null. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val http = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    /**
     * The first call of the session searches; later calls keep the cached list. A search that found no Wi-Fi is
     * not cached: the phone may be connected by now.
     */
    @Synchronized
    fun ensureSearched(context: Context) {
        if (!searchedOnce || _message.value != null) refresh(context)
    }

    /** Restarts the search; a search already running is cancelled. */
    @Synchronized
    fun refresh(context: Context) {
        searchedOnce = true
        job?.cancel()
        val app = context.applicationContext
        job = scope.launch { search(app) }
    }

    private suspend fun search(context: Context) {
        val localAddress = WifiAddress.find(context)
        if (localAddress == null) {
            _devices.value = emptyList()
            _message.value = CastText.NO_WIFI
            _searching.value = false
            CastLog.i("Discovery: no Wi-Fi")
            return
        }
        _message.value = null
        _devices.value = emptyList()
        _searching.value = true
        val wifi = context.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val lock = wifi?.createMulticastLock("cast-discovery")?.apply { setReferenceCounted(false) }
        try {
            lock?.acquire()
            val found = HashMap<String, CastDevice>() // by UDN
            val seen = HashSet<String>() // locations
            coroutineScope {
                listen(localAddress) { location ->
                    if (seen.add(location)) {
                        launch {
                            val device = describe(location) ?: return@launch
                            synchronized(found) {
                                if (found.putIfAbsent(device.udn, device) == null) {
                                    _devices.value = found.values.sortedBy { it.friendlyName.lowercase() }
                                    CastLog.i(
                                        "Found ${device.friendlyName} (${device.manufacturer}) " +
                                            "control host ${CastLog.host(device.avTransportControlUrl)}"
                                    )
                                }
                            }
                        }
                    }
                }
            }
            CastLog.i("Discovery done: ${found.size} device(s)")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            CastLog.w("Discovery failed", e)
        } finally {
            runCatching { if (lock?.isHeld == true) lock.release() }
            _searching.value = false
        }
    }

    /** Sends the M-SEARCH [SEND_COUNT] times and calls [onLocation] for every answer, for [LISTEN_MS]. */
    private suspend fun listen(local: InetAddress, onLocation: (String) -> Unit) = withContext(Dispatchers.IO) {
        val socket = MulticastSocket(InetSocketAddress(local, 0))
        try {
            // Send out of the Wi-Fi interface even when mobile data is up as well.
            NetworkInterface.getByInetAddress(local)?.let { runCatching { socket.networkInterface = it } }
            socket.soTimeout = 100
            val target = InetSocketAddress(InetAddress.getByName(Ssdp.ADDRESS), Ssdp.PORT)
            val request = Ssdp.searchRequest().toByteArray(Charsets.US_ASCII)
            val buffer = ByteArray(4096)
            val start = System.nanoTime()
            var sent = 0
            while ((System.nanoTime() - start) / 1_000_000 < LISTEN_MS) {
                currentCoroutineContext().ensureActive()
                val elapsed = (System.nanoTime() - start) / 1_000_000
                if (sent < SEND_COUNT && elapsed >= sent * SEND_GAP_MS) {
                    runCatching { socket.send(DatagramPacket(request, request.size, target)) }
                    sent++
                }
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length, Charsets.ISO_8859_1)
                    Ssdp.parse(text)?.let { onLocation(it.location) }
                } catch (_: SocketTimeoutException) {
                    // nothing yet; loop
                }
            }
        } finally {
            runCatching { socket.close() }
        }
    }

    private suspend fun describe(location: String): CastDevice? = withContext(Dispatchers.IO) {
        try {
            http.newCall(Request.Builder().url(location).build()).execute().use { response ->
                if (!response.isSuccessful) return@use null
                DeviceDescription.parse(response.body?.string().orEmpty(), location)
            }
        } catch (e: IOException) {
            CastLog.d("Description failed for host ${CastLog.host(location)}: ${e.javaClass.simpleName}")
            null
        } catch (e: IllegalArgumentException) {
            null // not a usable URL
        }
    }
}
