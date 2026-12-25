package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.debrid.HttpRangeStreamSource
import com.shinibourne.dutchman.data.debrid.RangeFetcher
import com.shinibourne.dutchman.data.debrid.RangeResponse
import com.shinibourne.dutchman.data.torrent.StreamSource
import com.shinibourne.dutchman.data.torrent.TorrentHttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class TorrentHttpServerTest {
    private val data = ByteArray(200_000) { (it * 31 % 251).toByte() }
    private lateinit var server: TorrentHttpServer
    private var port = 0

    private class Response(val status: Int, val headers: Map<String, String>, val body: ByteArray)

    @Before fun setUp() {
        server = TorrentHttpServer(object : StreamSource {
            override val fileName = "movie.mkv"
            override val length = data.size.toLong()
            override fun readAt(offset: Long, len: Int, isCancelled: () -> Boolean): ByteArray {
                val end = minOf(data.size.toLong(), offset + len).toInt()
                return data.copyOfRange(offset.toInt(), end)
            }
        }, chunkSize = 4096)
        port = server.start()
    }

    @After fun tearDown() = server.stop()

    private fun request(method: String, path: String, vararg headers: String): Response {
        Socket("127.0.0.1", port).use { s ->
            s.soTimeout = 5000
            val req = StringBuilder("$method $path HTTP/1.1\r\nHost: 127.0.0.1\r\n")
            headers.forEach { req.append(it).append("\r\n") }
            req.append("\r\n")
            s.getOutputStream().write(req.toString().toByteArray())
            s.getOutputStream().flush()
            val raw = s.getInputStream().readBytes()
            val split = String(raw, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
            val head = String(raw, 0, split, Charsets.ISO_8859_1).split("\r\n")
            val status = head[0].split(' ')[1].toInt()
            val map = head.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
            return Response(status, map, raw.copyOfRange(split + 4, raw.size))
        }
    }

    @Test fun servesAnHttpRangeSourceAndReplacesAnExpiredLink() {
        var links = 0
        val fetcher = object : RangeFetcher {
            override fun fetch(url: String, start: Long, endInclusive: Long, onBytes: (Int) -> Unit): RangeResponse {
                // The first link expires after the opening request.
                if (url == "old" && start > 0) return RangeResponse(403, null, 0, ByteArray(0))
                val end = minOf(endInclusive, data.size - 1L)
                val body = data.copyOfRange(start.toInt(), end.toInt() + 1)
                onBytes(body.size)
                return RangeResponse(206, "bytes $start-$end/${data.size}", body.size.toLong(), body)
            }
        }
        val source = HttpRangeStreamSource(
            "old", "movie.mkv", newUrl = { links++; "new" }, fetcher = fetcher, chunkSize = 16_384, readAhead = 3
        )
        source.open()
        val debrid = TorrentHttpServer(source, chunkSize = 4096)
        port = debrid.start()
        try {
            assertEquals(200_000L, source.length)
            assertArrayEquals(data, request("GET", debrid.streamPath).body)
            assertArrayEquals(
                data.copyOfRange(150_000, 150_100),
                request("GET", debrid.streamPath, "Range: bytes=150000-150099").body
            )
            assertEquals(1, links)
        } finally {
            debrid.stop()
            source.close()
        }
    }

    @Test fun boundToLoopbackOnRandomPort() {
        org.junit.Assert.assertTrue(port > 0)
    }

    @Test fun fullGet() {
        val r = request("GET", server.streamPath)
        assertEquals(200, r.status)
        assertEquals("bytes", r.headers["accept-ranges"])
        assertEquals("200000", r.headers["content-length"])
        assertEquals("video/x-matroska", r.headers["content-type"])
        assertNull(r.headers["content-range"])
        assertArrayEquals(data, r.body)
    }

    @Test fun closedRange() {
        val r = request("GET", server.streamPath, "Range: bytes=100-9999")
        assertEquals(206, r.status)
        assertEquals("bytes 100-9999/200000", r.headers["content-range"])
        assertEquals("9900", r.headers["content-length"])
        assertArrayEquals(data.copyOfRange(100, 10_000), r.body)
    }

    @Test fun openEndedRange() {
        val r = request("GET", server.streamPath, "Range: bytes=199990-")
        assertEquals(206, r.status)
        assertEquals("bytes 199990-199999/200000", r.headers["content-range"])
        assertArrayEquals(data.copyOfRange(199_990, 200_000), r.body)
    }

    @Test fun suffixRange() {
        val r = request("GET", server.streamPath, "Range: bytes=-10")
        assertEquals(206, r.status)
        assertEquals("bytes 199990-199999/200000", r.headers["content-range"])
        assertArrayEquals(data.copyOfRange(199_990, 200_000), r.body)
    }

    @Test fun unsatisfiableRange() {
        val r = request("GET", server.streamPath, "Range: bytes=200000-")
        assertEquals(416, r.status)
        assertEquals("bytes */200000", r.headers["content-range"])
        assertEquals(0, r.body.size)
    }

    @Test fun headHasNoBody() {
        val r = request("HEAD", server.streamPath, "Range: bytes=0-9")
        assertEquals(206, r.status)
        assertEquals("10", r.headers["content-length"])
        assertEquals(0, r.body.size)
    }

    @Test fun queryStringIgnored() = assertEquals(200, request("GET", server.streamPath + "?x=1").status)

    @Test fun unknownPath404() = assertEquals(404, request("GET", "/other").status)

    @Test fun badMethod405() = assertEquals(405, request("POST", server.streamPath).status)

    @Test fun mimeTypes() {
        assertEquals("video/mp4", TorrentHttpServer.mimeTypeFor("a.MP4"))
        assertEquals("video/mp4", TorrentHttpServer.mimeTypeFor("a.m4v"))
        assertEquals("video/x-matroska", TorrentHttpServer.mimeTypeFor("a.mkv"))
        assertEquals("video/webm", TorrentHttpServer.mimeTypeFor("a.webm"))
        assertEquals("video/x-msvideo", TorrentHttpServer.mimeTypeFor("a.avi"))
        assertEquals("video/mp2t", TorrentHttpServer.mimeTypeFor("a.ts"))
        assertEquals("video/mp2t", TorrentHttpServer.mimeTypeFor("a.m2ts"))
        assertEquals("video/quicktime", TorrentHttpServer.mimeTypeFor("a.mov"))
        assertEquals("video/x-ms-wmv", TorrentHttpServer.mimeTypeFor("a.wmv"))
        assertEquals("video/mpeg", TorrentHttpServer.mimeTypeFor("a.mpg"))
        assertEquals("video/mp4", TorrentHttpServer.mimeTypeFor("a.bin"))
        assertEquals("video/mp4", TorrentHttpServer.mimeTypeFor("noextension"))
    }

    // ---- token path and DLNA headers ----

    @Test fun tokenIs32LowercaseHex() {
        assertTrue(Regex("[0-9a-f]{32}").matches(server.token))
        assertTrue(TorrentHttpServer.newToken() != TorrentHttpServer.newToken())
    }

    @Test fun wrongTokenGives404() {
        assertEquals(404, request("GET", "/stream/" + "0".repeat(32)).status)
        assertEquals(404, request("HEAD", "/stream/" + "0".repeat(32)).status)
    }

    @Test fun bareStreamPathGives404() = assertEquals(404, request("GET", "/stream").status)

    @Test fun tokenCheckIsExact() {
        val token = "a".repeat(32)
        assertTrue(TorrentHttpServer.isStreamPath("/stream/$token", token))
        assertTrue(!TorrentHttpServer.isStreamPath("/stream/$token/", token))
        assertTrue(!TorrentHttpServer.isStreamPath("/stream/${"b".repeat(32)}", token))
        assertTrue(!TorrentHttpServer.isStreamPath("/stream/${token.dropLast(1)}", token))
        assertTrue(!TorrentHttpServer.isStreamPath("/stream", token))
        assertTrue(!TorrentHttpServer.isStreamPath("/other/$token", token))
    }

    @Test fun dlnaHeadersOnGetHeadAndRange() {
        val features = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"
        for (r in listOf(
            request("GET", server.streamPath),
            request("HEAD", server.streamPath),
            request("GET", server.streamPath, "Range: bytes=0-9"),
            request("GET", server.streamPath, "Range: bytes=200000-")
        )) {
            assertEquals("Streaming", r.headers["transfermode.dlna.org"])
            assertEquals(features, r.headers["contentfeatures.dlna.org"])
        }
    }

    @Test fun headWithoutRangeHasLengthAndNoBody() {
        val r = request("HEAD", server.streamPath)
        assertEquals(200, r.status)
        assertEquals("200000", r.headers["content-length"])
        assertEquals(0, r.body.size)
    }

    @Test fun abruptCloseDoesNotStopTheServer() {
        repeat(5) {
            Socket("127.0.0.1", port).use { s ->
                s.getOutputStream().write("GET ${server.streamPath} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                s.getOutputStream().flush()
                s.setSoLinger(true, 0) // reset instead of a clean close
            }
        }
        Socket("127.0.0.1", port).use { it.getOutputStream().write("GARBAGE".toByteArray()) }
        assertEquals(200, request("GET", server.streamPath).status)
    }

    // ---- first read blocks (first piece still downloading): headers must already be on the wire ----

    /** [readAt] blocks on [release] until the test opens it; counts the calls. */
    private class GatedSource(private val data: ByteArray) : StreamSource {
        val release = CountDownLatch(1)
        val reads = AtomicInteger(0)
        override val fileName = "movie.mkv"
        override val length = data.size.toLong()
        override fun readAt(offset: Long, len: Int, isCancelled: () -> Boolean): ByteArray {
            reads.incrementAndGet()
            check(release.await(10, TimeUnit.SECONDS)) { "test never released the source" }
            val end = minOf(data.size.toLong(), offset + len).toInt()
            return data.copyOfRange(offset.toInt(), end)
        }
    }

    private class Head(val status: Int, val headers: Map<String, String>, val leftover: ByteArray)

    /** Reads only up to the blank line; fails (SocketTimeoutException) if the headers don't arrive in 3 s. */
    private fun readHead(s: Socket): Head {
        val input = s.getInputStream()
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            check(b >= 0) { "connection closed before the headers ended" }
            buf.write(b)
            val bytes = buf.toByteArray()
            val n = bytes.size
            if (n >= 4 && bytes[n - 4] == '\r'.code.toByte() && bytes[n - 3] == '\n'.code.toByte() &&
                bytes[n - 2] == '\r'.code.toByte() && bytes[n - 1] == '\n'.code.toByte()
            ) break
        }
        val lines = String(buf.toByteArray(), Charsets.ISO_8859_1).trimEnd().split("\r\n")
        val map = lines.drop(1).associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        return Head(lines[0].split(' ')[1].toInt(), map, ByteArray(0))
    }

    private val gatedToken = "0123456789abcdef0123456789abcdef"

    private fun withGatedServer(block: (GatedSource, Int) -> Unit) {
        val source = GatedSource(data)
        val gated = TorrentHttpServer(source, chunkSize = 4096, token = gatedToken)
        val gatedPort = gated.start()
        try {
            block(source, gatedPort)
        } finally {
            source.release.countDown()
            gated.stop()
        }
    }

    private fun gatedRequest(method: String, vararg headers: String, check: (Socket, GatedSource) -> Unit) =
        withGatedServer { source, p ->
            Socket("127.0.0.1", p).use { s ->
                s.soTimeout = 3000
                val req = StringBuilder("$method /stream/$gatedToken HTTP/1.1\r\nHost: 127.0.0.1\r\n")
                headers.forEach { req.append(it).append("\r\n") }
                req.append("\r\n")
                s.getOutputStream().write(req.toString().toByteArray())
                s.getOutputStream().flush()
                check(s, source)
            }
        }

    @Test fun getWithoutRange_headersBeforeFirstRead() = gatedRequest("GET") { s, source ->
        val head = readHead(s) // would time out if headers were held back until the first read finished
        assertEquals(200, head.status)
        assertEquals("bytes", head.headers["accept-ranges"])
        assertEquals("200000", head.headers["content-length"])
        assertNull(head.headers["content-range"])
        source.release.countDown()
        assertArrayEquals(data, s.getInputStream().readBytes())
    }

    @Test fun openEndedRange_headersBeforeFirstRead() = gatedRequest("GET", "Range: bytes=150000-") { s, source ->
        val head = readHead(s)
        assertEquals(206, head.status)
        assertEquals("bytes 150000-199999/200000", head.headers["content-range"])
        assertEquals("50000", head.headers["content-length"])
        assertEquals("bytes", head.headers["accept-ranges"])
        source.release.countDown()
        assertArrayEquals(data.copyOfRange(150_000, 200_000), s.getInputStream().readBytes())
    }

    @Test fun closedRange_headersBeforeFirstRead() = gatedRequest("GET", "Range: bytes=1000-1999") { s, source ->
        val head = readHead(s)
        assertEquals(206, head.status)
        assertEquals("bytes 1000-1999/200000", head.headers["content-range"])
        assertEquals("1000", head.headers["content-length"])
        source.release.countDown()
        assertArrayEquals(data.copyOfRange(1000, 2000), s.getInputStream().readBytes())
    }

    @Test fun head_sameHeadersNoBodyAndNoRead() = gatedRequest("HEAD") { s, source ->
        val head = readHead(s)
        assertEquals(200, head.status)
        assertEquals("bytes", head.headers["accept-ranges"])
        assertEquals("200000", head.headers["content-length"])
        assertEquals(0, s.getInputStream().readBytes().size)
        assertEquals(0, source.reads.get())
    }

    @Test fun headWithRange_sameHeadersAsGetNoBody() = gatedRequest("HEAD", "Range: bytes=500-") { s, source ->
        val head = readHead(s)
        assertEquals(206, head.status)
        assertEquals("bytes 500-199999/200000", head.headers["content-range"])
        assertEquals("199500", head.headers["content-length"])
        assertEquals(0, s.getInputStream().readBytes().size)
        assertEquals(0, source.reads.get())
    }

    /** A source that reads straight into the server's buffer: one buffer per response, no array per read. */
    private class BufferSource(private val data: ByteArray) : StreamSource {
        override val fileName = "movie.mkv"
        override val length = data.size.toLong()
        val buffers = java.util.Collections.synchronizedList(ArrayList<ByteArray>())
        val allocatingReads = AtomicInteger()
        override fun readAt(offset: Long, len: Int, isCancelled: () -> Boolean): ByteArray {
            allocatingReads.incrementAndGet()
            return data.copyOfRange(offset.toInt(), minOf(data.size, offset.toInt() + len))
        }
        override fun readInto(offset: Long, dest: ByteArray, len: Int, isCancelled: () -> Boolean): Int {
            buffers.add(dest)
            val n = minOf(len, data.size - offset.toInt())
            System.arraycopy(data, offset.toInt(), dest, 0, n)
            return n
        }
    }

    @Test fun oneBufferServesEveryChunkOfAResponse() {
        val source = BufferSource(data)
        val buffered = TorrentHttpServer(source, chunkSize = 4096)
        val p = buffered.start()
        try {
            val body = Socket("127.0.0.1", p).use { s ->
                s.soTimeout = 5000
                s.getOutputStream().write("GET /stream/${buffered.token} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                val raw = s.getInputStream().readBytes()
                val split = String(raw, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
                raw.copyOfRange(split + 4, raw.size)
            }
            assertArrayEquals(data, body)
            assertEquals(0, source.allocatingReads.get())
            assertEquals((data.size + 4095) / 4096, source.buffers.size)
            assertTrue(source.buffers.all { it === source.buffers[0] })
            assertEquals(4096, source.buffers[0].size)
        } finally {
            buffered.stop()
        }
    }

    @Test fun smallRangeGetsASmallBufferAndExactBytes() {
        val source = BufferSource(data)
        val buffered = TorrentHttpServer(source, chunkSize = 4096)
        val p = buffered.start()
        try {
            val body = Socket("127.0.0.1", p).use { s ->
                s.soTimeout = 5000
                s.getOutputStream().write("GET /stream/${buffered.token} HTTP/1.1\r\nHost: x\r\nRange: bytes=10-19\r\n\r\n".toByteArray())
                val raw = s.getInputStream().readBytes()
                val split = String(raw, Charsets.ISO_8859_1).indexOf("\r\n\r\n")
                raw.copyOfRange(split + 4, raw.size)
            }
            assertArrayEquals(data.copyOfRange(10, 20), body)
            assertEquals(10, source.buffers.single().size)
        } finally {
            buffered.stop()
        }
    }

    @Test fun twoConnectionsDoNotShareABuffer() {
        val source = BufferSource(data)
        val buffered = TorrentHttpServer(source, chunkSize = 4096)
        val p = buffered.start()
        try {
            repeat(2) {
                Socket("127.0.0.1", p).use { s ->
                    s.soTimeout = 5000
                    s.getOutputStream().write("GET /stream/${buffered.token} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                    s.getInputStream().readBytes()
                }
            }
            val identities = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<ByteArray, Boolean>())
            identities.addAll(source.buffers)
            assertEquals(2, identities.size)
        } finally {
            buffered.stop()
        }
    }

    @Test fun loggerGetsOneLinePerRequest() {
        val lines = java.util.Collections.synchronizedList(ArrayList<String>())
        val logged = TorrentHttpServer(object : StreamSource {
            override val fileName = "movie.mkv"
            override val length = data.size.toLong()
            override fun readAt(offset: Long, len: Int, isCancelled: () -> Boolean) = data.copyOfRange(offset.toInt(), minOf(data.size, offset.toInt() + len))
        }, chunkSize = 4096, logger = { lines.add(it) })
        val p = logged.start()
        try {
            fun hit(method: String, vararg headers: String) = Socket("127.0.0.1", p).use { s ->
                s.soTimeout = 3000
                val req = StringBuilder("$method /stream/${logged.token} HTTP/1.1\r\nHost: x\r\n")
                headers.forEach { req.append(it).append("\r\n") }
                s.getOutputStream().write(req.append("\r\n").toString().toByteArray())
                s.getInputStream().readBytes()
            }
            hit("GET")
            hit("GET", "Range: bytes=100-")
            hit("HEAD", "Range: bytes=0-9")
            assertEquals(
                listOf(
                    "GET range=none -> 200 0-199999",
                    "GET range=bytes=100- -> 206 100-199999",
                    "HEAD range=bytes=0-9 -> 206 0-9"
                ),
                lines.toList()
            )
        } finally {
            logged.stop()
        }
        assertTrue(lines.isNotEmpty())
    }

    @Test fun clientDisconnectWhileReadBlocked_isCancelledWithinOneSecond() {
        val reading = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val falseWhileConnected = CountDownLatch(5)
        val blocked = TorrentHttpServer(object : StreamSource {
            override val fileName = "movie.mkv"
            override val length = data.size.toLong()
            override fun readAt(offset: Long, len: Int, isCancelled: () -> Boolean): ByteArray {
                reading.countDown()
                val deadline = System.nanoTime() + 10_000_000_000L
                while (System.nanoTime() < deadline) {
                    if (isCancelled()) {
                        cancelled.countDown()
                        throw java.io.IOException("cancelled")
                    }
                    falseWhileConnected.countDown()
                    Thread.sleep(40)
                }
                throw java.io.IOException("never cancelled")
            }
        })
        val p = blocked.start()
        try {
            Socket("127.0.0.1", p).use { s ->
                s.soTimeout = 3000
                s.getOutputStream().write("GET /stream/${blocked.token} HTTP/1.1\r\nHost: x\r\n\r\n".toByteArray())
                readHead(s)
                assertTrue(reading.await(3, TimeUnit.SECONDS))
                assertTrue(falseWhileConnected.await(3, TimeUnit.SECONDS))
                assertEquals(1L, cancelled.count)
            }
            assertTrue(cancelled.await(1, TimeUnit.SECONDS))
        } finally {
            blocked.stop()
        }
    }
}
