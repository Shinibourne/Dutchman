package com.shinibourne.dutchman.data.debrid

import android.content.Context
import android.util.Log
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.settings.SettingsStore
import com.shinibourne.dutchman.data.torrent.ExternalStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The app's debrid state: the provider for the saved key, cache-check results and fallback notices. */
object DebridSession {
    const val TAG = "Debrid"
    private const val LOOKUP_TIMEOUT_MS = 8_000L
    private const val RESOLVE_TIMEOUT_MS = 60_000L
    private val SHOW_DETAIL =
        setOf("ACTIVE_LIMIT", "MONTHLY_LIMIT", "COOLDOWN_LIMIT", "PLAN_RESTRICTED_FEATURE", "BAD_TOKEN", "NO_AUTH", "AUTH_ERROR")

    private val cache = CachedFilesCache()
    private val _known = MutableStateFlow<Map<String, List<DebridFile>>>(emptyMap())

    /** Checked hashes; an empty list means not cached. */
    val known: StateFlow<Map<String, List<DebridFile>>> = _known.asStateFlow()

    private val noticeChannel = Channel<String>(Channel.BUFFERED)

    /** One-off messages for a snackbar. */
    val notices: Flow<String> = noticeChannel.receiveAsFlow()

    private var current: Pair<DebridConfig, DebridProvider>? = null

    /** Null when debrid is off or there is no key. */
    suspend fun provider(context: Context): DebridProvider? = withContext(Dispatchers.IO) {
        val config = SettingsStore.get(context).debridConfig.first()
        if (!config.enabled) return@withContext null
        val key = config.key?.let(DebridKeyCipher::decrypt) ?: return@withContext null
        synchronized(this@DebridSession) {
            current?.takeIf { it.first == config }?.second ?: config.service.create(key).also {
                current = config to it
                clear()
            }
        }
    }

    /** Forgets everything tied to the key. */
    @Synchronized
    fun reset() {
        current = null
        clear()
    }

    private fun clear() {
        cache.clear()
        _known.value = emptyMap()
    }

    /** Checks the hashes not checked in the last 30 minutes. Failures are logged and otherwise ignored. */
    suspend fun check(context: Context, hashes: List<String>) {
        try {
            val provider = provider(context) ?: return
            val missing = HashBatches.of(hashes).flatten().filter { cache.get(it) == null }
            _known.value = cache.snapshot()
            if (missing.isNotEmpty()) fetch(provider, missing)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log("check failed ${codeOf(e)}")
        }
    }

    private suspend fun fetch(provider: DebridProvider, hashes: List<String>) {
        val startedAt = System.currentTimeMillis()
        val found = provider.checkCached(hashes)
        synchronized(this) {
            // The provider may have been switched while it was answering.
            if (current?.second !== provider) return
            hashes.forEach { cache.put(it, found[it.lowercase()].orEmpty()) }
            _known.value = cache.snapshot()
        }
        log("checked ${hashes.size}, cached ${found.size}, ${System.currentTimeMillis() - startedAt} ms")
    }

    /** True when [hash] is already known not to be cached, so the torrent engine can start right away. */
    fun knownUncached(hash: String): Boolean = cache.get(hash)?.isEmpty() == true

    /**
     * The debrid stream for [option], or null when the service doesn't have it. [onCached] is called before the link is
     * requested. Throws on any other failure.
     */
    suspend fun open(provider: DebridProvider, option: TorrentOption, onCached: () -> Unit): ExternalStream? {
        val hash = option.infoHash.lowercase()
        val startedAt = System.currentTimeMillis()
        return try {
            if (cache.get(hash) == null) {
                withTimeoutOrNull(LOOKUP_TIMEOUT_MS) { fetch(provider, listOf(hash)) }
                    ?: throw DebridException("TIMEOUT", "${provider.name} timed out")
            }
            if (!DebridFiles.offers(cache.get(hash).orEmpty(), option.fileIdx, option.target)) return null
            onCached()
            val link = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) { provider.resolve(option, option.target) }
                ?: throw DebridException("TIMEOUT", "${provider.name} timed out")
            val source = HttpRangeStreamSource(
                link.url,
                link.fileName,
                newUrl = { runBlocking { provider.refresh(link).url } }
            )
            try {
                source.open()
            } catch (e: Throwable) {
                source.close()
                throw e
            }
            log("${hash.take(8)} ready in ${System.currentTimeMillis() - startedAt} ms")
            source
        } catch (e: DebridException) {
            if (e.code != TorBoxErrors.NOT_CACHED) throw e
            cache.put(hash, emptyList())
            _known.value = cache.snapshot()
            null
        }
    }

    /** Called when [open] failed and playback falls back to peers. */
    fun failed(service: String, hash: String, error: Throwable) {
        log("${hash.take(8)} failed ${codeOf(error)}")
        val detail = (error as? DebridException)?.takeIf { it.code in SHOW_DETAIL }?.message
        noticeChannel.trySend(listOfNotNull("$service couldn't start it – streaming from peers", detail).joinToString(". "))
    }

    /** Codes and class names only: exception messages of HTTP clients can hold URLs. */
    private fun codeOf(error: Throwable): String = (error as? DebridException)?.code ?: error.javaClass.simpleName

    private fun log(message: String) {
        // android.util.Log is not available in local unit tests.
        runCatching { Log.i(TAG, message) }
    }
}
