package com.shinibourne.dutchman.data.debrid

import com.shinibourne.dutchman.data.torrent.ExternalStream
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.Callable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class RangeResponse(val status: Int, val contentRange: String?, val contentLength: Long, val body: ByteArray)

interface RangeFetcher {
    /** Reads bytes [start]..[endInclusive] of [url]; [onBytes] is told as they arrive. */
    fun fetch(url: String, start: Long, endInclusive: Long, onBytes: (Int) -> Unit): RangeResponse

    fun cancelAll() {}
}

/** Range requests over OkHttp; its pool keeps the connections alive. No logging: the URL is signed. */
class OkHttpRangeFetcher : RangeFetcher {
    // One client per stream (its own dispatcher, so cancelAll only stops this stream), sharing one process-wide
    // connection pool: closed streams don't leave their own idle sockets behind.
    private val client = sharedClient.newBuilder().dispatcher(okhttp3.Dispatcher()).build()

    private companion object {
        val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .connectionPool(okhttp3.ConnectionPool(4, 1, TimeUnit.MINUTES))
                .build()
        }
    }

    override fun fetch(url: String, start: Long, endInclusive: Long, onBytes: (Int) -> Unit): RangeResponse {
        val request = Request.Builder().url(url).header("Range", HttpRanges.header(start, endInclusive)).build()
        client.newCall(request).execute().use { response ->
            val body = response.body
            val length = body?.contentLength() ?: -1L
            var bytes = ByteArray(0)
            if (body != null && (response.code == 206 || (response.code == 200 && start == 0L))) {
                val buffer = ByteArray((endInclusive - start + 1).toInt())
                val input = body.byteStream()
                var read = 0
                while (read < buffer.size) {
                    val n = input.read(buffer, read, buffer.size - read)
                    if (n < 0) break
                    read += n
                    onBytes(n)
                }
                bytes = if (read == buffer.size) buffer else buffer.copyOf(read)
            }
            return RangeResponse(response.code, response.header("Content-Range"), length, bytes)
        }
    }

    override fun cancelAll() {
        client.dispatcher.cancelAll()
        client.dispatcher.executorService.shutdown()
    }
}

/**
 * A file on a CDN as a seekable [ExternalStream]: fixed-size chunks fetched with Range requests, [readAhead] of them
 * ahead of the latest read. An expired link (403/410) is replaced once through [newUrl].
 */
class HttpRangeStreamSource(
    url: String,
    override val fileName: String,
    private val newUrl: () -> String,
    private val fetcher: RangeFetcher = OkHttpRangeFetcher(),
    private val chunkSize: Int = 1 shl 20,
    private val readAhead: Int = 8,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }
) : ExternalStream {
    @Volatile private var url = url
    @Volatile private var closed = false

    @Volatile override var length: Long = 0L
        private set

    private val lock = Any()
    private val urlLock = Any()
    private val chunks = LinkedHashMap<Long, FutureTask<ByteArray>>(32, 0.75f, true) // guarded by lock
    private var lastChunk = 0L // guarded by lock
    private val queue = LinkedBlockingQueue<Runnable>()
    private val pool = ThreadPoolExecutor(THREADS, THREADS, 0, TimeUnit.MILLISECONDS, queue) { r ->
        Executors.defaultThreadFactory().newThread(r).apply { isDaemon = true }
    }
    private val received = ArrayDeque<Pair<Long, Int>>() // guarded by itself
    private val waiting = ConcurrentHashMap<Any, Long>()

    /** Fetches the first chunk, which also gives the length. Blocking; throws when the link doesn't work. */
    fun open() {
        val first = request(0, chunkSize - 1L)
        length = HttpRanges.parseContentRange(first.contentRange)?.total
            ?: first.contentLength.takeIf { first.status == 200 && it > 0 }
            ?: throw IOException("The server gave no file length")
        if (first.body.size.toLong() != minOf(chunkSize.toLong(), length)) throw IOException("Short read")
        synchronized(lock) { chunks[0L] = FutureTask(Callable { first.body }).also { it.run() } }
    }

    override fun downloadSpeedBps(): Long = synchronized(received) {
        trim(nowMs())
        received.sumOf { it.second.toLong() } * 1000 / RATE_WINDOW_MS
    }

    override val stalled: Boolean get() = waiting.values.any { nowMs() - it > STALL_AFTER_MS }

    override fun readAt(offset: Long, len: Int, isCancelled: () -> Boolean): ByteArray {
        if (offset < 0 || offset >= length || len <= 0) return ByteArray(0)
        val out = ByteArray(minOf(len.toLong(), length - offset, chunkSize - offset % chunkSize).toInt())
        readInto(offset, out, out.size, isCancelled)
        return out
    }

    override fun readInto(offset: Long, dest: ByteArray, len: Int, isCancelled: () -> Boolean): Int {
        if (offset < 0 || offset >= length || len <= 0) return 0
        if (closed) throw IOException("Stream stopped")
        if (isCancelled()) throw IOException("Client closed")
        val index = offset / chunkSize
        val task = plan(index)
        val key = Any()
        waiting[key] = nowMs()
        try {
            task.run() // does nothing if a pool thread already has it
            while (true) {
                if (closed) throw IOException("Stream stopped")
                try {
                    val data = task.get(200, TimeUnit.MILLISECONDS)
                    val from = (offset - index * chunkSize).toInt()
                    val n = minOf(len, dest.size, data.size - from)
                    System.arraycopy(data, from, dest, 0, n)
                    return n
                } catch (_: TimeoutException) {
                    if (isCancelled()) throw IOException("Client closed")
                } catch (e: ExecutionException) {
                    synchronized(lock) { if (chunks[index] === task) chunks.remove(index) }
                    throw IOException("Download failed")
                }
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IOException("Interrupted")
        } finally {
            waiting.remove(key)
        }
    }

    override fun close() {
        closed = true
        pool.shutdownNow()
        fetcher.cancelAll()
        synchronized(lock) { chunks.clear() }
    }

    /** The task for chunk [index], with the read-ahead after it queued. */
    private fun plan(index: Long): FutureTask<ByteArray> = synchronized(lock) {
        if (index < lastChunk || index > lastChunk + readAhead) {
            // A seek: queued chunks of the old position would only delay the new one.
            val dropped = ArrayList<Runnable>().also { queue.drainTo(it) }
            chunks.values.removeAll { task -> !task.isDone && dropped.any { it === task } }
        }
        lastChunk = index
        // A read-ahead that failed earlier (network drop) is fetched again rather than failing this read.
        chunks.values.removeAll { it.isDone && runCatching { it.get() }.isFailure }
        val wanted = chunks[index] ?: newChunk(index).also { chunks[index] = it }
        val last = (length - 1) / chunkSize
        for (next in index + 1..minOf(last, index + readAhead)) {
            if (next !in chunks && !closed) {
                val task = newChunk(next)
                chunks[next] = task
                pool.execute(task)
            }
        }
        val oldest = chunks.entries.iterator()
        while (chunks.size > readAhead * 2 + 2 && oldest.hasNext()) {
            val entry = oldest.next()
            if (entry.value.isDone && entry.key !in index..index + readAhead) oldest.remove()
        }
        wanted
    }

    private fun newChunk(index: Long): FutureTask<ByteArray> = FutureTask(Callable<ByteArray> {
        val start = index * chunkSize
        val end = minOf(start + chunkSize, length) - 1
        var attempt = 0
        var data: ByteArray? = null
        while (data == null) {
            try {
                val response = request(start, end)
                if (response.status != 206 && !(response.status == 200 && start == 0L)) {
                    throw IOException("HTTP ${response.status}")
                }
                if (response.body.size.toLong() != end - start + 1) throw IOException("Short read")
                data = response.body
            } catch (e: IOException) {
                if (closed || ++attempt >= ATTEMPTS) throw e
                Thread.sleep(500L * attempt)
            }
        }
        data!!
    })

    private fun request(start: Long, end: Long): RangeResponse {
        val used = url
        val response = fetcher.fetch(used, start, end, ::count)
        if (response.status != 403 && response.status != 410) return response
        // Readers that hit the same expired link share one refresh.
        synchronized(urlLock) { if (url == used) url = newUrl() }
        return fetcher.fetch(url, start, end, ::count)
    }

    private fun count(bytes: Int) = synchronized(received) {
        val now = nowMs()
        received.addLast(now to bytes)
        trim(now)
    }

    private fun trim(now: Long) {
        while (received.isNotEmpty() && now - received.first().first > RATE_WINDOW_MS) received.removeFirst()
    }

    private companion object {
        const val THREADS = 3
        const val ATTEMPTS = 3
        const val RATE_WINDOW_MS = 3_000L
        const val STALL_AFTER_MS = 1_000L
    }
}
