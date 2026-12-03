package com.music.spotui.data.export

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides envelope, keystore-direct, and web-passphrase keys for NovaAc archives.
 *
 * Envelope mode (`KEYSTORE_ENVELOPE_V1`) generates a fresh random 256-bit software AES key
 * per archive, wraps that DEK once with the hardware-backed Android Keystore master key, and
 * performs all high-throughput per-frame AES-GCM operations strictly in memory without crossing
 * Keystore binder IPC per frame.
 */
object ArchiveKeyProvider {

    const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    const val KEY_ALIAS = "spotui_novaac_manifest_key_v4"
    const val AES_TRANSFORMATION = "AES/GCM/NoPadding"
    const val GCM_TAG_BITS = 128
    const val WEB_KDF_ITERATIONS = 210_000
    const val NONCE_BYTES = 12

    const val WRAP_KEYSTORE_ENVELOPE_V1 = "KEYSTORE_ENVELOPE_V1"
    const val WRAP_KEYSTORE_DIRECT = "KEYSTORE_DIRECT"
    const val WRAP_WEB_PASSPHRASE = "WEB_PASSPHRASE"

    interface KeyMaterial : AutoCloseable {
        val secretKey: SecretKey
        val keyWrap: String
        val wrappedKeyBase64: String
        val wrapIvBase64: String
        val kdfSaltBase64: String
        val kdfIterations: Int
        val securityMode: String
        fun zeroize()
        override fun close() = zeroize()
    }

    /** Abstracts wrapping/unwrapping of the per-archive DEK so Robolectric/JVM tests can also run. */
    interface EnvelopeWrapper {
        fun wrap(dekBytes: ByteArray): Pair<String, String>
        fun unwrap(wrappedKeyBase64: String, wrapIvBase64: String): ByteArray
    }

    object AndroidKeyStoreEnvelopeWrapper : EnvelopeWrapper {
        override fun wrap(dekBytes: ByteArray): Pair<String, String> {
            val master = getOrCreateKeystoreMasterKey()
            val cipher = Cipher.getInstance(AES_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, master)
            val wrapped = cipher.doFinal(dekBytes)
            val iv = cipher.iv
            return Base64.encodeToString(wrapped, Base64.NO_WRAP) to
                Base64.encodeToString(iv, Base64.NO_WRAP)
        }

        override fun unwrap(wrappedKeyBase64: String, wrapIvBase64: String): ByteArray {
            val master = getOrCreateKeystoreMasterKey()
            val wrapped = Base64.decode(wrappedKeyBase64, Base64.DEFAULT)
            val iv = Base64.decode(wrapIvBase64, Base64.DEFAULT)
            val cipher = Cipher.getInstance(AES_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, master, GCMParameterSpec(GCM_TAG_BITS, iv))
            return cipher.doFinal(wrapped)
        }
    }

    /** Software AES-GCM wrapper for pure-JVM / Robolectric tests when AndroidKeyStore isn't registered. */
    class SoftwareEnvelopeWrapper(private val masterKey: SecretKey) : EnvelopeWrapper {
        override fun wrap(dekBytes: ByteArray): Pair<String, String> {
            val cipher = Cipher.getInstance(AES_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, masterKey)
            val wrapped = cipher.doFinal(dekBytes)
            val iv = cipher.iv
            return Base64.encodeToString(wrapped, Base64.NO_WRAP) to
                Base64.encodeToString(iv, Base64.NO_WRAP)
        }

        override fun unwrap(wrappedKeyBase64: String, wrapIvBase64: String): ByteArray {
            val wrapped = Base64.decode(wrappedKeyBase64, Base64.DEFAULT)
            val iv = Base64.decode(wrapIvBase64, Base64.DEFAULT)
            val cipher = Cipher.getInstance(AES_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
            return cipher.doFinal(wrapped)
        }
    }

    class InMemoryArchiveKeyMaterial(
        private val rawDek: ByteArray,
        override val keyWrap: String,
        override val wrappedKeyBase64: String,
        override val wrapIvBase64: String,
        override val kdfSaltBase64: String,
        override val kdfIterations: Int,
        override val securityMode: String,
    ) : KeyMaterial {
        private val specKey = SecretKeySpec(rawDek, "AES")
        override val secretKey: SecretKey get() = specKey

        fun exportRawKeyCopy(): ByteArray = rawDek.copyOf()

        override fun zeroize() {
            Arrays.fill(rawDek, 0.toByte())
        }
    }

    class KeystoreArchiveKeyMaterial(
        override val secretKey: SecretKey,
        override val securityMode: String,
    ) : KeyMaterial {
        override val keyWrap: String = WRAP_KEYSTORE_DIRECT
        override val wrappedKeyBase64: String = ""
        override val wrapIvBase64: String = ""
        override val kdfSaltBase64: String = ""
        override val kdfIterations: Int = 0
        override fun zeroize() {
            // Keystore hardware keys live in TEE/StrongBox and expose no raw key bytes.
        }
    }

    private val fallbackTestMasterKey: SecretKey by lazy {
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    }

    fun isAndroidKeyStoreAvailable(): Boolean = runCatching {
        KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        true
    }.getOrDefault(false)

    fun defaultEnvelopeWrapper(): EnvelopeWrapper {
        return if (isAndroidKeyStoreAvailable()) {
            AndroidKeyStoreEnvelopeWrapper
        } else {
            SoftwareEnvelopeWrapper(fallbackTestMasterKey)
        }
    }

    fun createEncryptionKey(
        securityMode: NovaAcExportManager.ArchiveSecurityMode,
        browserPassphrase: String?,
        legacyKeystoreDirect: Boolean,
        envelopeWrapper: EnvelopeWrapper = defaultEnvelopeWrapper(),
    ): KeyMaterial {
        return when (securityMode) {
            NovaAcExportManager.ArchiveSecurityMode.WEB_PASSPHRASE -> {
                val pass = browserPassphrase.orEmpty()
                require(pass.isNotBlank()) { "Enter a passphrase for a browser-compatible archive." }
                val salt = ByteArray(16).also(SecureRandom()::nextBytes)
                val dek = derivePassphraseRawKey(pass, salt, WEB_KDF_ITERATIONS)
                InMemoryArchiveKeyMaterial(
                    rawDek = dek,
                    keyWrap = WRAP_WEB_PASSPHRASE,
                    wrappedKeyBase64 = "",
                    wrapIvBase64 = "",
                    kdfSaltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP),
                    kdfIterations = WEB_KDF_ITERATIONS,
                    securityMode = securityMode.name,
                )
            }
            NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE -> {
                if (legacyKeystoreDirect && isAndroidKeyStoreAvailable()) {
                    KeystoreArchiveKeyMaterial(
                        secretKey = getOrCreateKeystoreMasterKey(),
                        securityMode = securityMode.name,
                    )
                } else {
                    val dek = ByteArray(32).also(SecureRandom()::nextBytes)
                    val (wrappedB64, wrapIvB64) = envelopeWrapper.wrap(dek)
                    InMemoryArchiveKeyMaterial(
                        rawDek = dek,
                        keyWrap = WRAP_KEYSTORE_ENVELOPE_V1,
                        wrappedKeyBase64 = wrappedB64,
                        wrapIvBase64 = wrapIvB64,
                        kdfSaltBase64 = "",
                        kdfIterations = 0,
                        securityMode = securityMode.name,
                    )
                }
            }
        }
    }

    fun resolveDecryptionKey(
        header: NovaAcExportManager.Header,
        browserPassphrase: String?,
        envelopeWrapper: EnvelopeWrapper = defaultEnvelopeWrapper(),
    ): KeyMaterial {
        val security = runCatching {
            NovaAcExportManager.ArchiveSecurityMode.valueOf(header.securityMode)
        }.getOrDefault(NovaAcExportManager.ArchiveSecurityMode.DEVICE_SECURE)

        if (security == NovaAcExportManager.ArchiveSecurityMode.WEB_PASSPHRASE) {
            require(!browserPassphrase.isNullOrBlank()) {
                "This archive is protected by a Web Passphrase. Enter the passphrase used during export."
            }
            val salt = Base64.decode(header.kdfSaltBase64, Base64.DEFAULT)
            val iterations = header.kdfIterations.coerceIn(100_000, 500_000)
            val dek = derivePassphraseRawKey(browserPassphrase, salt, iterations)
            return InMemoryArchiveKeyMaterial(
                rawDek = dek,
                keyWrap = WRAP_WEB_PASSPHRASE,
                wrappedKeyBase64 = "",
                wrapIvBase64 = "",
                kdfSaltBase64 = header.kdfSaltBase64,
                kdfIterations = iterations,
                securityMode = security.name,
            )
        }

        if (header.keyWrap == WRAP_KEYSTORE_ENVELOPE_V1 &&
            header.wrappedKeyBase64.isNotBlank() &&
            header.wrapIvBase64.isNotBlank()
        ) {
            val dek = envelopeWrapper.unwrap(header.wrappedKeyBase64, header.wrapIvBase64)
            return InMemoryArchiveKeyMaterial(
                rawDek = dek,
                keyWrap = WRAP_KEYSTORE_ENVELOPE_V1,
                wrappedKeyBase64 = header.wrappedKeyBase64,
                wrapIvBase64 = header.wrapIvBase64,
                kdfSaltBase64 = "",
                kdfIterations = 0,
                securityMode = security.name,
            )
        }

        return KeystoreArchiveKeyMaterial(
            secretKey = getOrCreateKeystoreMasterKey(),
            securityMode = security.name,
        )
    }

    fun getOrCreateKeystoreMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return keyGenerator.generateKey()
    }

    fun derivePassphraseRawKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int = WEB_KDF_ITERATIONS,
    ): ByteArray {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    fun frameNonce(baseNonce: ByteArray, index: Long): ByteArray {
        val nonce = baseNonce.copyOf()
        for (offset in 0 until 8) {
            val position = nonce.lastIndex - offset
            val indexByte = ((index ushr (offset * 8)) and 0xFFL).toInt()
            nonce[position] = (nonce[position].toInt() xor indexByte).toByte()
        }
        return nonce
    }

    fun writeLongBigEndian(target: ByteArray, value: Long) {
        require(target.size >= 8) { "Frame AAD buffer must be at least 8 bytes" }
        for (offset in 0 until 8) {
            target[offset] = (value ushr ((7 - offset) * 8)).toByte()
        }
    }

    /**
     * Encrypts [bytesToMeasure] in [chunkBytes] frames and returns sustained throughput (bytes/sec).
     */
    fun measureCipherThroughputBytesPerSec(
        key: SecretKey,
        bytesToMeasure: Int = 4 * 1024 * 1024,
        chunkBytes: Int = 512 * 1024,
        workerThreads: Int = 1,
    ): Long {
        val safeChunk = chunkBytes.coerceIn(64 * 1024, 512 * 1024)
        val safeWorkers = workerThreads.coerceIn(1, 4)
        val baseNonce = ByteArray(NONCE_BYTES).also(SecureRandom()::nextBytes)
        val aad = "NovaAcBenchmarkV1".encodeToByteArray()
        val sampleChunk = ByteArray(safeChunk).also { buf ->
            for (i in buf.indices step 32) buf[i] = (i and 0xFF).toByte()
        }
        val chunks = (bytesToMeasure / safeChunk).coerceAtLeast(1)
        val startNs = System.nanoTime()
        if (safeWorkers <= 1 || chunks == 1) {
            val outBuf = ByteArray(safeChunk + 64)
            val cipher = Cipher.getInstance(AES_TRANSFORMATION)
            val aadIdx = ByteArray(8)
            val nonceScratch = ByteArray(NONCE_BYTES)
            for (i in 0 until chunks) {
                writeFrameNonceInto(baseNonce, i.toLong(), nonceScratch)
                cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonceScratch))
                cipher.updateAAD(aad)
                writeLongBigEndian(aadIdx, i.toLong())
                cipher.updateAAD(aadIdx)
                cipher.doFinal(sampleChunk, 0, sampleChunk.size, outBuf)
            }
        } else {
            val tlCipher = ThreadLocal.withInitial { Cipher.getInstance(AES_TRANSFORMATION) }
            val tlOut = ThreadLocal.withInitial { ByteArray(safeChunk + 64) }
            val tlAad = ThreadLocal.withInitial { ByteArray(8) }
            val tlNonce = ThreadLocal.withInitial { ByteArray(NONCE_BYTES) }
            val pool = java.util.concurrent.Executors.newFixedThreadPool(safeWorkers)
            try {
                val futures = (0 until chunks).map { idx ->
                    pool.submit<Int> {
                        val cipher = tlCipher.get()!!
                        val localOut = tlOut.get()!!
                        val aadIdx = tlAad.get()!!
                        val nonce = tlNonce.get()!!
                        writeFrameNonceInto(baseNonce, idx.toLong(), nonce)
                        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, nonce))
                        cipher.updateAAD(aad)
                        writeLongBigEndian(aadIdx, idx.toLong())
                        cipher.updateAAD(aadIdx)
                        cipher.doFinal(sampleChunk, 0, sampleChunk.size, localOut)
                    }
                }
                futures.forEach { it.get() }
            } finally {
                pool.shutdownNow()
            }
        }
        val elapsedNs = (System.nanoTime() - startNs).coerceAtLeast(1L)
        return ((chunks.toLong() * safeChunk.toLong()) * 1_000_000_000L) / elapsedNs
    }

    fun writeFrameNonceInto(baseNonce: ByteArray, index: Long, outNonce: ByteArray) {
        System.arraycopy(baseNonce, 0, outNonce, 0, minOf(baseNonce.size, outNonce.size))
        for (offset in 0 until 8) {
            val position = outNonce.lastIndex - offset
            val indexByte = ((index ushr (offset * 8)) and 0xFFL).toInt()
            outNonce[position] = (outNonce[position].toInt() xor indexByte).toByte()
        }
    }
}
