package com.shinibourne.dutchman.data.torrent

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/** Byte source behind the HTTP endpoint. [readAt] may block until data is available. */
interface StreamSource {
    val fileName: String
    val length: Long

    /**
     * Returns up to [len] bytes at [offset]; throws [IOException] on timeout/stop. A blocking implementation polls
     * [isCancelled] and throws once it returns true (the client is gone). Call it only on the calling thread.
     */
    fun readAt(offset: Long, len: Int, isCancelled: () -> Boolean): ByteArray

    /**
     * [readAt] into the caller's [dest] (from index 0, at most [len] <= `dest.size` bytes); returns how many bytes
     * were read (0 = end of source). The server passes one buffer per connection, so a source that can read straight
     * into it saves an array per read. The default copies the result of [readAt].
     */
    fun readInto(offset: Long, dest: ByteArray, len: Int, isCancelled: () -> Boolean): Int {
        val data = readAt(offset, len, isCancelled)
        val n = minOf(data.size, len, dest.size)
        System.arraycopy(data, 0, dest, 0, n)
        return n
    }
}

/** A [StreamSource] the engine only serves and reports on: the bytes come from somewhere other than peers. */
interface ExternalStream : StreamSource {
    fun downloadSpeedBps(): Long

    /** A reader has been waiting for data for a while. */
    val stalled: Boolean

    fun close()
}

/**
 * Minimal single-resource HTTP/1.1 server on a random port.
 * `GET`/`HEAD /stream/{token}` with Range support (200/206/416). Any other path is a 404.
 *
 * One socket on 0.0.0.0 serves both cases. The path carries a random per-run [token], and while [castEnabled] is
 * false only loopback peers are served (anything else is closed unanswered), so normal playback is as private as
 * the old 127.0.0.1 bind. Cast mode lets the TV in; it still needs the token.
 *
 * Every stream response carries the DLNA headers TVs look for.
 *
 * The status line and headers are flushed before any byte is read from the [StreamSource], so a client gets its
 * `206` + `Content-Range` immediately even while the first piece is still downloading.
 *
 * @param logger when set, called once per request with `"<method> range=<header> -> <status> <start>-<end>"`.
 *   The engine only passes one in debug builds.
 */
class TorrentHttpServer(
    private val source: StreamSource,
    private val chunkSize: Int = 64 * 1024,
    private val logger: ((String) -> Unit)? = null,
    /** 32 hex chars, unguessable; part of the only path that is served. */
    val token: String = newToken()
) {
    /** False: only this phone (loopback) is served. True: the TV on the Wi-Fi can connect too. */
    @Volatile var castEnabled: Boolean = false

    /** The path that serves the stream. */
    val streamPath: String get() = "/stream/$token"

    @Volatile private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    private val clients = ConcurrentHashMap.newKeySet<Socket>()

    val port: Int get() = serverSocket?.localPort ?: -1

    @Synchronized
    fun start(): Int {
        check(serverSocket == null) { "Already started" }
        val socket = ServerSocket(0, 32, InetAddress.getByAddress(byteArrayOf(0, 0, 0, 0)))
        val pool = Executors.newCachedThreadPool { r -> Thread(r, "torrent-http").apply { isDaemon = true } }
        serverSocket = socket
        executor = pool
        pool.execute { acceptLoop(socket, pool) }
        return socket.localPort
    }

    @Synchronized
    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        clients.forEach { runCatching { it.close() } }
        clients.clear()
        executor?.shutdownNow()
        executor = null
    }

    private fun acceptLoop(socket: ServerSocket, pool: ExecutorService) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: IOException) {
                if (socket.isClosed) return
                continue // a failed accept (e.g. a connection reset before it was accepted) must not end the server
            }
            if (!castEnabled && client.inetAddress?.isLoopbackAddress != true) {
                runCatching { client.close() }
                debug("refused a non-local client while not casting")
                continue
            }
            clients.add(client)
            try {
                pool.execute { serve(client) }
            } catch (e: Exception) {
                runCatching { client.close() }
                clients.remove(client)
                return
            }
        }
    }

    private fun serve(client: Socket) {
        try {
            client.soTimeout = 30_000
            client.tcpNoDelay = true
            val request = readRequest(client.getInputStream()) ?: return
            val out = BufferedOutputStream(client.getOutputStream(), chunkSize)
            handle(request, out) { isGone(client) }
            out.flush()
        } catch (e: IOException) {
            // The TV closes sockets abruptly and opens several at once: never fatal for the run.
            debug("connection ended: ${e.javaClass.simpleName}")
        } catch (e: Exception) {
            debug("connection failed: ${e.javaClass.simpleName}")
        } finally {
            clients.remove(client)
            runCatching { client.close() }
        }
    }

    /**
     * True once the client has closed or reset the connection. `Socket.isClosed` only reflects our side, so this
     * peeks at the input for 1 ms; the request is already read and the connection is `close`, so nothing is lost.
     */
    private fun isGone(client: Socket): Boolean {
        if (client.isClosed || client.isInputShutdown) return true
        return try {
            client.soTimeout = 1
            client.getInputStream().read() < 0
        } catch (_: SocketTimeoutException) {
            false
        } catch (_: IOException) {
            true
        }
    }

    private class Request(val method: String, val path: String, val headers: Map<String, String>)

    private fun readRequest(input: InputStream): Request? {
        val requestLine = readLine(input) ?: return null
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        val headers = HashMap<String, String>()
        var count = 0
        while (count++ < 100) {
            val line = readLine(input) ?: return null
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        val path = parts[1].substringBefore('?')
        return Request(parts[0].uppercase(), path, headers)
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (sb.length < MAX_LINE) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
        }
        return null
    }

    private fun handle(request: Request, out: OutputStream, isCancelled: () -> Boolean) {
        val rangeHeader = request.headers["range"]
        if (!isStreamPath(request.path, token)) {
            log(request, rangeHeader, 404, "-")
            writeSimple(out, 404, "Not Found")
            return
        }
        if (request.method != "GET" && request.method != "HEAD") {
            log(request, rangeHeader, 405, "-")
            writeSimple(out, 405, "Method Not Allowed", "Allow: GET, HEAD")
            return
        }
        val length = source.length
        val mime = mimeTypeFor(source.fileName)
        when (val range = RangeParser.parse(rangeHeader, length)) {
            RangeResult.Unsatisfiable -> {
                log(request, rangeHeader, 416, "*")
                writeHeaders(out, 416, "Range Not Satisfiable", mime, 0, "Content-Range: bytes */$length", *DLNA_HEADERS)
            }
            RangeResult.None -> {
                log(request, rangeHeader, 200, "0-${length - 1}")
                writeHeaders(out, 200, "OK", mime, length, *DLNA_HEADERS)
                if (request.method == "GET") copy(out, 0, length, isCancelled)
            }
            is RangeResult.Satisfiable -> {
                log(request, rangeHeader, 206, "${range.start}-${range.end}")
                writeHeaders(
                    out, 206, "Partial Content", mime, range.length,
                    "Content-Range: bytes ${range.start}-${range.end}/$length", *DLNA_HEADERS
                )
                if (request.method == "GET") copy(out, range.start, range.length, isCancelled)
            }
        }
    }

    private fun log(request: Request, rangeHeader: String?, status: Int, span: String) {
        // Never the path: it holds the token.
        logger?.invoke("${request.method} range=${rangeHeader ?: "none"} -> $status $span")
    }

    private fun debug(message: String) {
        logger?.invoke(message)
    }

    private fun copy(out: OutputStream, start: Long, count: Long, isCancelled: () -> Boolean) {
        // One buffer for the whole response (BufferedOutputStream copies out of it), not an array per chunk.
        val buf = ByteArray(minOf(chunkSize.toLong(), count).toInt().coerceAtLeast(1))
        var pos = start
        var remaining = count
        while (remaining > 0) {
            val want = minOf(buf.size.toLong(), remaining).toInt()
            val n = source.readInto(pos, buf, want, isCancelled)
            if (n <= 0) throw IOException("Unexpected end of source at $pos")
            out.write(buf, 0, n)
            pos += n
            remaining -= n
        }
    }

    private fun writeHeaders(
        out: OutputStream,
        code: Int,
        reason: String,
        mime: String,
        contentLength: Long,
        vararg extra: String
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
        sb.append("Content-Type: ").append(mime).append("\r\n")
        sb.append("Accept-Ranges: bytes\r\n")
        sb.append("Content-Length: ").append(contentLength).append("\r\n")
        extra.forEach { sb.append(it).append("\r\n") }
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        // Headers go out now, before the first (possibly blocking) read from the source.
        out.flush()
    }

    private fun writeSimple(out: OutputStream, code: Int, reason: String, vararg extra: String) {
        writeHeaders(out, code, reason, "text/plain", 0, *extra)
    }

    companion object {
        private const val MAX_LINE = 8192

        const val DLNA_TRANSFER_MODE = "Streaming"
        const val DLNA_FLAGS = "01700000000000000000000000000000"

        /** DLNA.ORG_OP=01: byte ranges; CI=0: not transcoded. Also sent in the DIDL `protocolInfo`. */
        const val DLNA_FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=$DLNA_FLAGS"

        private val DLNA_HEADERS = arrayOf(
            "transferMode.dlna.org: $DLNA_TRANSFER_MODE",
            "contentFeatures.dlna.org: $DLNA_FEATURES"
        )

        private val random = SecureRandom()

        /** 16 random bytes as 32 lowercase hex chars. */
        fun newToken(): String {
            val bytes = ByteArray(16).also { random.nextBytes(it) }
            return bytes.joinToString("") { "%02x".format(it) }
        }

        /** True only for exactly `/stream/{token}`; compared in constant time. */
        fun isStreamPath(path: String, token: String): Boolean {
            val expected = "/stream/$token".toByteArray(Charsets.ISO_8859_1)
            val actual = path.toByteArray(Charsets.ISO_8859_1)
            return MessageDigest.isEqual(expected, actual)
        }

        fun mimeTypeFor(fileName: String): String = when (FileSelector.extensionOf(fileName)) {
            "mkv" -> "video/x-matroska"
            "mp4", "m4v" -> "video/mp4"
            "avi" -> "video/x-msvideo"
            "ts", "m2ts" -> "video/mp2t"
            "webm" -> "video/webm"
            // Real types for the rarer containers: a TV may refuse a file labelled as something it isn't.
            "mov" -> "video/quicktime"
            "wmv" -> "video/x-ms-wmv"
            "flv" -> "video/x-flv"
            "mpg", "mpeg" -> "video/mpeg"
            else -> "video/mp4"
        }
    }
}
