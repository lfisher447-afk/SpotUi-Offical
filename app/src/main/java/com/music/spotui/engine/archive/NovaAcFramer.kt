// File: app/src/main/java/com/music/spotui/engine/archive/NovaAcFramer.kt
package com.music.spotui.engine.archive

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Version-8 framed AES-GCM container for app-owned NovaAc archive payloads. */
class NovaAcFramer {
    /** Encrypts [payload] in independently authenticated v8 frames using [key]. */
    fun encrypt(payload: ByteArray, key: SecretKey, frameBytes: Int = DEFAULT_FRAME_BYTES): ByteArray {
        require(frameBytes in 1..MAX_FRAME_BYTES) { "Frame size is outside safe bounds" }
        val estimatedSize = payload.size + ((payload.size / frameBytes) + 1) * 40 + 32
        return ByteArrayOutputStream(estimatedSize).use { output ->
            ByteArrayInputStream(payload).use { input ->
                encryptStream(input, output, key, frameBytes)
            }
            output.toByteArray()
        }
    }

    /** Streaming bounded-memory v8 frame encryption with a single reusable buffer (<= 1 MiB). */
    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        key: SecretKey,
        frameBytes: Int = DEFAULT_FRAME_BYTES,
    ) {
        val safeFrame = frameBytes.coerceIn(1024, MAX_FRAME_BYTES)
        val data = DataOutputStream(output)
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        val plainBuf = ByteArray(safeFrame)
        val cipherBuf = ByteArray(safeFrame + 64)
        val nonce = ByteArray(NONCE_BYTES)
        try {
            data.write(MAGIC)
            data.writeInt(FORMAT_VERSION)
            var index = 0
            while (true) {
                var filled = 0
                while (filled < safeFrame) {
                    val read = input.read(plainBuf, filled, safeFrame - filled)
                    if (read < 0) break
                    filled += read
                }
                if (filled <= 0) break
                random.nextBytes(nonce)
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
                val cipherLen = cipher.doFinal(plainBuf, 0, filled, cipherBuf)
                data.writeInt(index++)
                data.writeInt(nonce.size)
                data.write(nonce)
                data.writeInt(cipherLen)
                data.write(cipherBuf, 0, cipherLen)
            }
            data.writeInt(END_OF_FRAMES)
            data.flush()
        } finally {
            Arrays.fill(plainBuf, 0.toByte())
            Arrays.fill(cipherBuf, 0.toByte())
        }
    }

    /** Authenticates and decrypts a v8 framed archive using [key]. */
    fun decrypt(container: ByteArray, key: SecretKey): ByteArray =
        ByteArrayInputStream(container).use { input ->
            ByteArrayOutputStream(container.size).use { output ->
                decryptStream(input, output, key)
                output.toByteArray()
            }
        }

    /** Streaming bounded-memory v8 frame decryption with reusable cipher/plain buffers. */
    fun decryptStream(
        source: InputStream,
        destination: OutputStream,
        key: SecretKey,
    ) {
        val input = DataInputStream(source)
        val magic = ByteArray(MAGIC.size).also(input::readFully)
        require(magic.contentEquals(MAGIC)) { "Not a NovaAc framed archive" }
        require(input.readInt() == FORMAT_VERSION) { "Unsupported NovaAc frame version" }
        val cipher = Cipher.getInstance(AES_TRANSFORMATION)
        val nonce = ByteArray(NONCE_BYTES)
        var scratchCipher = ByteArray(DEFAULT_FRAME_BYTES + 128)
        var scratchPlain = ByteArray(DEFAULT_FRAME_BYTES + 64)
        try {
            var expectedIndex = 0
            while (true) {
                val index = input.readInt()
                if (index == END_OF_FRAMES) break
                require(index == expectedIndex++) { "Archive frames are out of order" }
                val nonceSize = input.readInt()
                require(nonceSize == NONCE_BYTES) { "Invalid archive nonce" }
                input.readFully(nonce)
                val cipherSize = input.readInt()
                require(cipherSize in 1..MAX_CIPHER_BYTES) { "Invalid archive frame size" }
                if (cipherSize > scratchCipher.size) {
                    scratchCipher = ByteArray(cipherSize)
                }
                if (cipherSize > scratchPlain.size) {
                    scratchPlain = ByteArray(cipherSize)
                }
                input.readFully(scratchCipher, 0, cipherSize)
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
                val plainLen = cipher.doFinal(scratchCipher, 0, cipherSize, scratchPlain)
                destination.write(scratchPlain, 0, plainLen)
            }
            destination.flush()
        } finally {
            Arrays.fill(scratchPlain, 0.toByte())
            Arrays.fill(scratchCipher, 0.toByte())
        }
    }

    private companion object {
        const val AES_TRANSFORMATION = "AES/GCM/NoPadding"
        const val DEFAULT_FRAME_BYTES = 256 * 1024
        const val END_OF_FRAMES = -1
        const val FORMAT_VERSION = 8
        const val GCM_TAG_BITS = 128
        const val MAX_FRAME_BYTES = 1024 * 1024
        const val MAX_CIPHER_BYTES = MAX_FRAME_BYTES + 128
        val MAGIC = "NOVAAC8".encodeToByteArray()
        const val NONCE_BYTES = 12
        val random = SecureRandom()
    }
}
