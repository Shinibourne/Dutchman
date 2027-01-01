package com.shinibourne.dutchman.data.transfer

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The other side does not know the code. */
class WrongCodeException : IOException("Wrong code")

/**
 * Two devices that were given the same short code agree on a key that nobody else on the network has.
 *
 * Both make a key pair and swap the public halves. Then they show each other, one bit at a time, that they know the
 * code, the way Bluetooth does for a typed passkey: each commits to its bit before it sees the other's. Somebody in
 * between has to guess every bit, and a wrong guess ends it, so four digits are enough with few tries.
 */
internal object CodeHandshake {
    private val MAGIC = "Dutchman transfer 1".toByteArray()
    private const val BITS = 14 // 9999
    private const val MAX_KEY = 512
    private const val PROOF = 32
    private const val NONCE = 16
    private val random = SecureRandom()

    fun newCode(): String = random.nextInt(10_000).toString().padStart(4, '0')

    /** Says what this is, so that a device looking for it knows it found one. */
    fun greet(output: DataOutputStream) {
        output.write(MAGIC)
        output.flush()
    }

    /** False when something else answers. */
    fun isGreeting(input: DataInputStream): Boolean {
        val said = ByteArray(MAGIC.size)
        input.readFully(said)
        return said.contentEquals(MAGIC)
    }

    /** Call after the greetings. Throws [WrongCodeException] when the codes differ. */
    fun run(input: DataInputStream, output: DataOutputStream, host: Boolean, code: String): SecureChannel {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()
        val mine = pair.public.encoded
        output.writeShort(mine.size)
        output.write(mine)
        output.flush()
        val size = input.readUnsignedShort()
        if (size > MAX_KEY) throw IOException("Not a key")
        val theirs = ByteArray(size).also(input::readFully)
        if (theirs.contentEquals(mine)) throw IOException("Talking to itself")
        val secret = try {
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(theirs))
            KeyAgreement.getInstance("ECDH").run {
                init(pair.private)
                doPhase(key, true)
                generateSecret()
            }
        } catch (e: java.security.GeneralSecurityException) {
            throw IOException("Not a key", e)
        }
        val both = MessageDigest.getInstance("SHA-256").run {
            update(if (host) theirs else mine)
            update(if (host) mine else theirs)
            digest()
        }

        val number = code.toIntOrNull() ?: throw WrongCodeException()
        for (round in 0 until BITS) {
            val bit = number shr round and 1
            if (host) hostRound(input, output, both, round, bit) else joinRound(input, output, both, round, bit)
        }
        val fromHost = hmac(secret, "from host".toByteArray() + both)
        val fromGuest = hmac(secret, "from guest".toByteArray() + both)
        return if (host) SecureChannel(input, output, fromHost, fromGuest) else SecureChannel(input, output, fromGuest, fromHost)
    }

    private fun joinRound(input: DataInputStream, output: DataOutputStream, both: ByteArray, round: Int, bit: Int) {
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        output.write(proof(nonce, both, "guest", round, bit))
        output.flush()
        val theirs = ByteArray(PROOF).also(input::readFully)
        output.write(nonce)
        output.flush()
        if (input.readUnsignedByte() != 1) throw WrongCodeException()
        val theirNonce = ByteArray(NONCE).also(input::readFully)
        if (!MessageDigest.isEqual(theirs, proof(theirNonce, both, "host", round, bit))) throw WrongCodeException()
    }

    private fun hostRound(input: DataInputStream, output: DataOutputStream, both: ByteArray, round: Int, bit: Int) {
        val theirs = ByteArray(PROOF).also(input::readFully)
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        output.write(proof(nonce, both, "host", round, bit))
        output.flush()
        val theirNonce = ByteArray(NONCE).also(input::readFully)
        if (!MessageDigest.isEqual(theirs, proof(theirNonce, both, "guest", round, bit))) {
            output.writeByte(0)
            output.flush()
            throw WrongCodeException()
        }
        output.writeByte(1)
        output.write(nonce)
        output.flush()
    }

    private fun proof(nonce: ByteArray, both: ByteArray, side: String, round: Int, bit: Int): ByteArray =
        hmac(nonce, "$side $round $bit ".toByteArray() + both)

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key, "HmacSHA256"))
            doFinal(data)
        }
}

/** Messages only the two devices can read or change. */
internal class SecureChannel(
    private val input: DataInputStream,
    private val output: DataOutputStream,
    sendKey: ByteArray,
    receiveKey: ByteArray
) {
    private val sendKey = SecretKeySpec(sendKey, "AES")
    private val receiveKey = SecretKeySpec(receiveKey, "AES")
    private var sent = 0
    private var received = 0

    fun send(message: ByteArray) {
        val sealed = cipher(Cipher.ENCRYPT_MODE, sendKey, sent++).doFinal(message)
        output.writeInt(sealed.size)
        output.write(sealed)
        output.flush()
    }

    fun receive(maxBytes: Int): ByteArray {
        val size = input.readInt()
        if (size !in 0..maxBytes + TAG_BITS / 8) throw IOException("Too large")
        val sealed = ByteArray(size).also(input::readFully)
        return try {
            cipher(Cipher.DECRYPT_MODE, receiveKey, received++).doFinal(sealed)
        } catch (e: java.security.GeneralSecurityException) {
            throw IOException("Changed on the way", e)
        }
    }

    /** Each key has its own count, so no nonce is used twice. */
    private fun cipher(mode: Int, key: SecretKeySpec, count: Int): Cipher {
        val nonce = ByteArray(12)
        for (i in 0..3) nonce[11 - i] = (count ushr (8 * i)).toByte()
        return Cipher.getInstance("AES/GCM/NoPadding").apply { init(mode, key, GCMParameterSpec(TAG_BITS, nonce)) }
    }

    private companion object {
        const val TAG_BITS = 128
    }
}
