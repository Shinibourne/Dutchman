package com.shinibourne.dutchman.desktop

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class PcKeyCipherTest {
    private val folder = Files.createTempDirectory("key").toFile()
    private val file = folder.resolve("debrid.key")
    private val secret = "1234-abcd-äöü"

    private class FakeWallet(var works: Boolean = true) : Wallet {
        var kept: String? = null
        var reads = 0
        override fun read(): String? = kept.takeIf { works }.also { reads++ }
        override fun write(secret: String): Boolean = works.also { if (it) kept = secret }
    }

    @After fun clean() {
        folder.deleteRecursively()
    }

    @Test fun theWalletKeepsTheKeyBetweenRuns() {
        val wallet = FakeWallet()
        val stored = WalletCipher(wallet, file).encrypt(secret)
        assertTrue(stored.startsWith("w:"))
        assertFalse(file.exists())
        assertEquals(secret, WalletCipher(wallet, file).decrypt(stored))
        // Another service's key next to it, saved in a later run.
        val second = WalletCipher(wallet, file).encrypt("other")
        assertEquals(secret, WalletCipher(wallet, file).decrypt(stored))
        assertEquals("other", WalletCipher(wallet, file).decrypt(second))
        assertNotEquals(stored, WalletCipher(wallet, file).encrypt(secret))
    }

    @Test fun withoutAWalletAFileOnlyThisUserCanRead() {
        val stored = WalletCipher(FakeWallet(works = false), file).encrypt(secret)
        assertTrue(stored.startsWith("f:"))
        assertEquals(secret, WalletCipher(FakeWallet(works = false), file).decrypt(stored))
        assertFalse(secret in file.readText() || secret in stored)
        assumeFalse(onWindows)
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath())))
    }

    @Test fun aLockedWalletIsNotAskedAgainAndAgain() {
        val wallet = FakeWallet()
        val stored = WalletCipher(wallet, file).encrypt(secret)
        wallet.works = false
        wallet.reads = 0
        val cipher = WalletCipher(wallet, file)
        repeat(3) { assertNull(cipher.decrypt(stored)) }
        assertEquals(1, wallet.reads)
    }

    /** Only where the build server has started one. */
    @Test fun theRealWalletWorks() {
        assumeTrue(System.getenv("REAL_WALLET") != null)
        assertNull(SecretTool.read())
        val stored = WalletCipher(SecretTool, file).encrypt(secret)
        assertTrue(stored.startsWith("w:"))
        assertEquals(secret, WalletCipher(SecretTool, file).decrypt(stored))
    }

    @Test fun whatWasChangedIsRefused() {
        val cipher = WalletCipher(FakeWallet(), file)
        val stored = cipher.encrypt(secret)
        assertNull(cipher.decrypt(stored.dropLast(4) + "AAAA"))
        for (bad in listOf("", "w", "w:", "w:??", "w:AAAA", "x:" + stored.drop(2), "f:" + stored.drop(2))) assertNull(cipher.decrypt(bad))
    }

    @Test fun windowsProtectsItItself() {
        assumeTrue(onWindows)
        val stored = WindowsCipher.encrypt(secret)
        assertFalse(secret in stored)
        assertEquals(secret, WindowsCipher.decrypt(stored))
        assertNull(WindowsCipher.decrypt("AAAA"))
        assertNull(WindowsCipher.decrypt("not base64!"))
    }
}
