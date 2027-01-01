package com.shinibourne.dutchman.transfer

import com.shinibourne.dutchman.data.backup.BackupDocument
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.transfer.Transfer
import com.shinibourne.dutchman.data.transfer.TransferException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class TransferTest {
    private val here = listOf(InetAddress.getLoopbackAddress())
    private val port = ServerSocket(0).use { it.localPort }

    private fun stash(vararg ids: Int) =
        BackupDocument(1, ids.map { StashEntry(LibraryKind.MOVIE, it, "Title $it", null, it.toLong()) }, emptyList(), emptyMap())

    private suspend fun join(code: String) = Transfer.join(code, "Phone", stash(1), here, port)

    private fun failure(work: suspend () -> Unit): String = runBlocking {
        try {
            work()
            "nothing"
        } catch (e: TransferException) {
            e.message.orEmpty()
        }
    }

    @Test
    fun `each gets what the other has`() = runBlocking {
        withTimeout(20_000) {
            val host = async { Transfer.host("0420", "PC", stash(2, 3), port) }
            delay(300)
            val phone = join("0420")
            val pc = host.await()!!
            assertEquals("PC", phone.device)
            assertEquals(stash(2, 3), phone.document)
            assertEquals("Phone", pc.device)
            assertEquals(stash(1), pc.document)
        }
    }

    @Test
    fun `a wrong code gets nothing, and the right one still works after it`() = runBlocking {
        withTimeout(20_000) {
            val host = async { Transfer.host("1234", "PC", stash(2), port) }
            delay(300)
            assertTrue(failure { join("1235") }.startsWith("That's not the code"))
            // Something else that looks at the port is no try.
            repeat(4) { Socket(here[0], port).close() }
            assertEquals("PC", join("1234").device)
            assertEquals(stash(1), host.await()!!.document)
        }
    }

    @Test
    fun `three wrong codes end it`() = runBlocking {
        withTimeout(20_000) {
            val host = async { Transfer.host("1234", "PC", stash(2), port) }
            delay(300)
            for (wrong in listOf("0000", "9999", "1233")) assertTrue(failure { join(wrong) }.startsWith("That's not the code"))
            assertNull(host.await())
        }
    }

    @Test
    fun `nobody there`() {
        assertTrue(failure { join("1234") }.startsWith("No device"))
        assertTrue(failure { Transfer.join("1234", "Phone", stash(), emptyList(), port) }.startsWith("This device is not"))
    }

    @Test
    fun `waiting ends when it is called off`() = runBlocking {
        withTimeout(10_000) {
            val waiting = launch { Transfer.host("1234", "PC", stash(), port) }
            delay(300)
            waiting.cancel()
            waiting.join()
            ServerSocket(port).close() // free again
        }
    }

    @Test
    fun `a code that runs out is not an error`() = runBlocking {
        assertNull(withTimeoutOrNull(500) { Transfer.host("1234", "PC", stash(), port) })
    }

    @Test
    fun `codes have four digits`() = repeat(200) { assertTrue(Regex("[0-9]{4}").matches(Transfer.newCode())) }
}
