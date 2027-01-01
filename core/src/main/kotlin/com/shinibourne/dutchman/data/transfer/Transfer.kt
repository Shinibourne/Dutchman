package com.shinibourne.dutchman.data.transfer

import com.shinibourne.dutchman.data.backup.BackupCodec
import com.shinibourne.dutchman.data.backup.BackupDocument
import com.shinibourne.dutchman.data.backup.BackupFormat
import com.shinibourne.dutchman.data.backup.BackupParseResult
import com.shinibourne.dutchman.data.logs.AppLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/** What the other device sent. */
class Received(val device: String, val document: BackupDocument)

/** [message] is shown to the viewer as it is. */
class TransferException(message: String) : IOException(message)

/**
 * Swaps the stash, the history and the resume positions with another device on the same network, straight from one to
 * the other. One shows a code ([host]), the other is given it ([join]). Both get what the other has.
 */
object Transfer {
    const val PORT = 47811

    /** After this many wrong codes the code is no good any more. */
    const val TRIES = 3
    private const val TAG = "Transfer"
    private const val TALK_TIMEOUT_MS = 10_000
    private val CONNECT_TIMEOUTS_MS = listOf(700, 2_000)
    private const val LOOKING_AT_ONCE = 64

    fun newCode(): String = CodeHandshake.newCode()

    /** Waits for the device that is given [code]. Null after [TRIES] wrong codes. */
    suspend fun host(code: String, device: String, document: BackupDocument, port: Int = PORT): Received? = closing { open ->
        val server = try {
            open(ServerSocket()).apply {
                reuseAddress = true
                bind(InetSocketAddress(port))
            }
        } catch (e: IOException) {
            throw TransferException("Couldn't wait for the other device: ${e.message}")
        }
        var tries = 0
        while (tries < TRIES) {
            val socket = open(server.accept())
            try {
                if (!socket.inetAddress.isNearby()) continue
                val link = Link(socket)
                CodeHandshake.greet(link.output)
                if (!CodeHandshake.isGreeting(link.input)) continue
                val channel = CodeHandshake.run(link.input, link.output, host = true, code = code)
                val received = channel.read()
                channel.write(device, document)
                // Tells that it has arrived; what came from there is good either way.
                runCatching { channel.receive(1) }
                return@closing received
            } catch (e: WrongCodeException) {
                tries++
                AppLog.i(TAG, "Wrong code, try $tries")
            } catch (e: TransferException) {
                throw e
            } catch (e: IOException) {
                // A device that only looked around, or went away. Once this is cancelled, the next accept() ends it.
                AppLog.i(TAG, "A connection ended: ${e.javaClass.simpleName}")
            } finally {
                runCatching { socket.close() }
            }
        }
        null
    }

    /** Looks for the device that shows [code] and swaps with it. */
    suspend fun join(
        code: String,
        device: String,
        document: BackupDocument,
        addresses: List<InetAddress> = neighbours(),
        port: Int = PORT
    ): Received = closing { open ->
        if (addresses.isEmpty()) throw TransferException("This device is not on a Wi-Fi or home network.")
        var found = emptyList<Link>()
        for (timeout in CONNECT_TIMEOUTS_MS) {
            found = look(addresses, port, timeout, open)
            if (found.isNotEmpty()) break
        }
        AppLog.i(TAG, "Looked at ${addresses.size} addresses, ${found.size} show a code")
        if (found.isEmpty()) throw TransferException(NOT_FOUND)
        var wrong = false
        for (link in found) {
            try {
                CodeHandshake.greet(link.output)
                val channel = CodeHandshake.run(link.input, link.output, host = false, code = code)
                channel.write(device, document)
                val received = channel.read()
                runCatching { channel.send(ByteArray(1)) }
                return@closing received
            } catch (e: WrongCodeException) {
                wrong = true
            } catch (e: TransferException) {
                throw e
            } catch (e: IOException) {
                AppLog.w(TAG, "The transfer broke off: ${e.message}")
            }
        }
        throw TransferException(if (wrong) "That's not the code the other device shows." else "The connection broke off. Try again.")
    }

    private suspend fun look(addresses: List<InetAddress>, port: Int, timeoutMs: Int, open: Opened): List<Link> = coroutineScope {
        val looking = Dispatchers.IO.limitedParallelism(LOOKING_AT_ONCE)
        addresses.map { address ->
            async(looking) {
                ensureActive()
                val socket = open(Socket())
                try {
                    socket.connect(InetSocketAddress(address, port), timeoutMs)
                    Link(socket).takeIf { CodeHandshake.isGreeting(it.input) }
                } catch (_: IOException) {
                    null
                }.also { if (it == null) runCatching { socket.close() } }
            }
        }.awaitAll().filterNotNull()
    }

    private class Link(socket: Socket) {
        init {
            socket.soTimeout = TALK_TIMEOUT_MS
            socket.tcpNoDelay = true
        }

        val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
    }

    private fun SecureChannel.write(device: String, document: BackupDocument) {
        send(device.take(60).toByteArray())
        send(BackupCodec.encode(document).toByteArray())
    }

    private fun SecureChannel.read(): Received {
        val device = String(receive(1_000)).filterNot(Char::isISOControl).ifBlank { "the other device" }
        return when (val parsed = BackupCodec.decode(String(receive(BackupFormat.MAX_IMPORT_BYTES)))) {
            is BackupParseResult.Ok -> Received(device, parsed.document)
            is BackupParseResult.Rejected -> throw TransferException("$device sent something this version can't read. Update Dutchman on both devices.")
        }
    }

    /** Every address of the home networks this device is on. A bigger network is only searched around this device. */
    fun neighbours(): List<InetAddress> = own().flatMap { own ->
        val bytes = own.address
        (1..254).map { InetAddress.getByAddress(byteArrayOf(bytes[0], bytes[1], bytes[2], it.toByte())) }
    }.distinct()

    private fun own(): List<Inet4Address> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { runCatching { it.isUp && !it.isLoopback && !it.isPointToPoint }.getOrDefault(false) }
            .filterNot { NOT_HOME.containsMatchIn("${it.name} ${it.displayName}") }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .filter { it.isSiteLocalAddress }
    }.getOrDefault(emptyList())

    /** Mobile data, and the networks of virtual machines and VPNs. */
    private val NOT_HOME = Regex("^(rmnet|ccmni|pdp|tun|tap|docker|br-|veth|virbr|vmnet|vbox)|virtual|hyper-v|vmware", RegexOption.IGNORE_CASE)

    private fun InetAddress.isNearby() = isSiteLocalAddress || isLinkLocalAddress || isLoopbackAddress

    private const val NOT_FOUND = "No device on this Wi-Fi is showing a code. Check that both are on the same network and the code is " +
        "still on the screen. If a PC shows it, its firewall may be in the way: show the code on the phone instead."

    private fun interface Opened {
        fun add(socket: Closeable)
    }

    private operator fun <T : Closeable> Opened.invoke(socket: T): T = socket.also(::add)

    /** Runs [work] where it may block. Everything it opened is closed at the end, or at once when this is cancelled. */
    private suspend fun <T> closing(work: suspend CoroutineScope.(Opened) -> T): T = coroutineScope {
        val sockets = ConcurrentHashMap.newKeySet<Closeable>()
        fun closeAll() = sockets.forEach { runCatching { it.close() } }
        val ready = CompletableDeferred<Unit>()
        val guard = launch(Dispatchers.IO) {
            try {
                ready.complete(Unit)
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { closeAll() }
            }
        }
        ready.await()
        try {
            withContext(Dispatchers.IO) {
                try {
                    work(Opened { sockets.add(it) })
                } catch (e: IOException) {
                    ensureActive() // closed because this was cancelled: that is what the caller must see
                    throw e
                }
            }
        } finally {
            guard.cancel()
        }
    }
}
