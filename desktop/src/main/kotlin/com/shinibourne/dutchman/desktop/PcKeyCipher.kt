package com.shinibourne.dutchman.desktop

import com.shinibourne.dutchman.KeyCipher
import com.shinibourne.dutchman.data.logs.AppLog
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/** Protects the debrid key on disk by what the system has for it. The key never reaches the log. */
internal object PcKeyCipher : KeyCipher {
    private val system: KeyCipher by lazy {
        if (onWindows) WindowsCipher else WalletCipher(SecretTool, File(Folders.data, "debrid.key"))
    }

    override fun encrypt(plain: String): String {
        PcLog.hide(plain)
        return system.encrypt(plain)
    }

    override fun decrypt(stored: String): String? = system.decrypt(stored)?.also(PcLog::hide)
}

/** Windows' own protection (DPAPI): only this Windows account can read it back. */
internal object WindowsCipher : KeyCipher {
    override fun encrypt(plain: String): String =
        Base64.getEncoder().encodeToString(checkNotNull(call("CryptProtectData", plain.toByteArray())) { "CryptProtectData failed" })

    override fun decrypt(stored: String): String? = try {
        call("CryptUnprotectData", Base64.getDecoder().decode(stored))?.toString(Charsets.UTF_8)
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Both take a block (its length, then where it is) and answer with one of their own, to be freed. */
    private fun call(name: String, input: ByteArray): ByteArray? {
        if (input.isEmpty()) return null
        val data = Memory(input.size.toLong()).apply { write(0, input, 0, input.size) }
        val from = block().apply {
            setInt(0, input.size)
            setPointer(Native.POINTER_SIZE.toLong(), data)
        }
        val to = block()
        val done = Function.getFunction("crypt32", name)
            .invokeInt(arrayOf(from, null, null, null, null, NO_WINDOWS, to))
        data.clear()
        if (done == 0) return null
        val answer: Pointer = to.getPointer(Native.POINTER_SIZE.toLong())
        return try {
            answer.getByteArray(0, to.getInt(0))
        } finally {
            Function.getFunction("kernel32", "LocalFree").invokePointer(arrayOf(answer))
        }
    }

    private fun block() = Memory(2L * Native.POINTER_SIZE).apply { clear() }

    private const val NO_WINDOWS = 1
}

/** Keeps one short secret for the app. Null and false mean that it couldn't. */
internal interface Wallet {
    fun read(): String?
    fun write(secret: String): Boolean
}

/** The desktop's own password store, KDE's and GNOME's alike. It may ask the viewer to unlock it. */
internal object SecretTool : Wallet {
    private val name = listOf("application", "dutchman")

    override fun read(): String? = run(listOf("secret-tool", "lookup") + name, null)?.takeIf { it.isNotEmpty() }

    override fun write(secret: String): Boolean =
        run(listOf("secret-tool", "store", "--label=Dutchman") + name, secret) != null

    private fun run(command: List<String>, input: String?): String? = try {
        val process = program(command).start()
        val timer = thread(isDaemon = true, name = "secret-tool") {
            if (!process.waitFor(SECONDS, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        // It can end before it has read anything.
        runCatching { process.outputStream.use { out -> input?.let { out.write(it.toByteArray()) } } }
        val answer = process.inputStream.bufferedReader().readText().trim()
        timer.join()
        answer.takeIf { process.exitValue() == 0 }
    } catch (_: IOException) {
        null // Not installed.
    }

    private const val SECONDS = 60L
}

/**
 * Encrypts with a random key of the app's own. That key is kept in the [wallet], or without one in [file], which only
 * this user can read. What is stored says which of the two it needs.
 */
internal class WalletCipher(private val wallet: Wallet, private val file: File) : KeyCipher {
    private val known = HashMap<Char, ByteArray>()
    private var walletFailedAt: Long? = null

    @Synchronized
    override fun encrypt(plain: String): String {
        val inWallet = known[WALLET] ?: fromWallet() ?: newInWallet()
        val kind = if (inWallet != null) WALLET else FILE
        val key = inWallet ?: known[FILE] ?: fromFile() ?: newFile()
        known[kind] = key
        AppLog.i(TAG, "Saved, protected by " + if (kind == WALLET) "the desktop's wallet" else "a file only this user can read")
        val iv = ByteArray(IV_BYTES).also(random::nextBytes)
        return "$kind:" + Base64.getEncoder().encodeToString(iv + cipher(Cipher.ENCRYPT_MODE, key, iv).doFinal(plain.toByteArray()))
    }

    @Synchronized
    override fun decrypt(stored: String): String? {
        val kind = stored.firstOrNull()?.takeIf { (it == WALLET || it == FILE) && stored.getOrNull(1) == ':' } ?: return null
        val key = known[kind] ?: (if (kind == WALLET) patiently(::fromWallet) else fromFile()) ?: return null
        return try {
            val bytes = Base64.getDecoder().decode(stored.drop(2))
            if (bytes.size <= IV_BYTES) return null
            val iv = bytes.copyOf(IV_BYTES)
            cipher(Cipher.DECRYPT_MODE, key, iv).doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).toString(Charsets.UTF_8)
                .also { known[kind] = key }
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    /** A wallet left locked must not ask again at every list of sources. */
    private fun patiently(read: () -> ByteArray?): ByteArray? {
        if (walletFailedAt?.let { System.nanoTime() - it < QUIET_NANOS } == true) return null
        return read().also {
            walletFailedAt = if (it == null) System.nanoTime() else null
            if (it == null) AppLog.w(TAG, "The desktop's wallet did not give the key: locked, or gone")
        }
    }

    private fun fromWallet(): ByteArray? = wallet.read()?.let(::decode)

    private fun newInWallet(): ByteArray? {
        val key = newKey()
        // Only what can be read back counts as kept.
        return key.takeIf { wallet.write(encode(it)) && fromWallet().contentEquals(it) }
    }

    private fun fromFile(): ByteArray? = runCatching { file.readText().trim() }.getOrNull()?.let(::decode)

    private fun newFile(): ByteArray {
        val key = newKey()
        file.delete()
        if ("posix" in file.toPath().fileSystem.supportedFileAttributeViews()) {
            Files.createFile(file.toPath(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
        }
        file.writeText(encode(key))
        return key
    }

    private fun newKey() = ByteArray(KEY_BYTES).also(random::nextBytes)
    private fun encode(key: ByteArray): String = Base64.getEncoder().encodeToString(key)
    private fun decode(text: String): ByteArray? =
        runCatching { Base64.getDecoder().decode(text) }.getOrNull()?.takeIf { it.size == KEY_BYTES }

    private fun cipher(mode: Int, key: ByteArray, iv: ByteArray): Cipher =
        Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }

    private companion object {
        const val TAG = "PcKeyCipher"
        const val WALLET = 'w'
        const val FILE = 'f'
        const val KEY_BYTES = 32
        const val IV_BYTES = 12
        const val QUIET_NANOS = 5 * 60 * 1_000_000_000L
        val random = SecureRandom()
    }
}
