package com.music.spotui.data.export

import android.content.Context
import android.os.Build
import android.os.PowerManager
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.Arrays
import java.util.TreeMap
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Bounded-memory parallel AES-256-GCM frame encryption & decryption pipeline (Kotlin fallback).
 *
 * Strictly bounds worker threads (1..4), export frame sizes (256 KiB..1 MiB), and in-flight
 * buffer slots (2..6, <= 12 MiB total) with [MemoryGuard] backpressure and reusable pooled chunks
 * so ART JVM heaps never exhaust under sustained bulk exports.
 */
object ParallelNovaAcPipeline {

    const val MIN_FRAME_BYTES = 64 * 1024
    const val MIN_EXPORT_FRAME_BYTES = 256 * 1024
    const val MAX_EXPORT_FRAME_BYTES = 1024 * 1024
    const val MAX_FRAME_BYTES = 4 * 1024 * 1024
    const val MAX_WORKERS = 4
    const val MAX_INFLIGHT_SLOTS = 6

    fun computeMemoryBudgetBytes(context: Context? = null): Long {
        val rtMax = Runtime.getRuntime().maxMemory().takeIf { it in 1L..Long.MAX_VALUE / 2 }
            ?: (512L * 1024L * 1024L)
        val hardCeil = 24L * 1024L * 1024L
        if (context == null) {
            return (rtMax / 16L).coerceIn(8L * 1024L * 1024L, hardCeil)
        }
        val mode = runCatching {
            com.music.spotui.data.preferences.getHeapPerformanceMode(context)
        }.getOrDefault(com.music.spotui.data.preferences.HeapPerformanceMode.ADAPTIVE)
        val pct = runCatching {
            com.music.spotui.data.preferences.getEffectivePipelineHeapPct(context)
        }.getOrDefault(mode.defaultPipelineSharePct)
        val rawBudget = (rtMax * pct.toLong()) / 100L
        return rawBudget.coerceIn(8L * 1024L * 1024L, hardCeil)
    }

    /**
     * Resolves a bounded adaptive worker count (1..4) considering device thermal status (API 29+),
     * power-save mode, and [MemoryGuard] hardware headroom.
     */
    fun resolveThermalAwareWorkers(context: Context, configuredWorkers: Int): Int {
        var workers = MemoryGuard.recommendedWorkerCount(context, configuredWorkers)
        val pm = runCatching { context.getSystemService(Context.POWER_SERVICE) as? PowerManager }.getOrNull()
        if (pm != null) {
            if (pm.isPowerSaveMode) {
                workers = (workers / 2).coerceAtLeast(1)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                when (pm.currentThermalStatus) {
                    PowerManager.THERMAL_STATUS_SEVERE,
                    PowerManager.THERMAL_STATUS_CRITICAL,
                    PowerManager.THERMAL_STATUS_EMERGENCY,
                    PowerManager.THERMAL_STATUS_SHUTDOWN -> workers = 1
                    PowerManager.THERMAL_STATUS_MODERATE -> workers = workers.coerceAtMost(2)
                }
            }
        }
        return workers.coerceIn(1, MAX_WORKERS)
    }

    data class FrameStats(
        val framesWritten: Long,
        val lastFrameIndex: Long,
        val bytesWrittenToRaw: Long,
    )

    data class DecryptVerificationStats(
        val totalFrames: Long,
        val totalPlaintextBytes: Long,
        val totalCiphertextBytes: Long,
    )

    private data class EncryptedFrame(
        val index: Long,
        val plainLen: Int,
        val cipherLen: Int,
        val plainBuf: ByteArray,
        val cipherBuf: ByteArray,
    )

    private data class DecryptedFrame(
        val index: Long,
        val plainLen: Int,
        val plainBuf: ByteArray,
        val cipherBuf: ByteArray,
    )

    private class PooledChunk(
        var buf: ByteArray,
        var len: Int = 0,
    )

    /**
     * Thread-safe, bounded-memory OutputStream splitting incoming stream bytes into fixed AEAD
     * frames (256 KiB..1 MiB) encrypted across 1..4 workers and written strictly ordered to [rawOutput].
     */
    class ParallelFramedCipherOutputStream(
        private val rawOutput: OutputStream,
        private val key: SecretKey,
        private val baseNonce: ByteArray,
        private val aadHeader: ByteArray = ByteArray(0),
        framePlaintextBytes: Int = MIN_EXPORT_FRAME_BYTES,
        workerCount: Int = 4,
        startFrameIndex: Long = 0L,
        memoryBudgetBytes: Long = computeMemoryBudgetBytes(),
        private val context: Context? = null,
        private val shouldCancel: () -> Boolean = { false },
        private val shouldPause: () -> Boolean = { false },
    ) : OutputStream() {

        private val frameCapacity = framePlaintextBytes.coerceIn(MIN_FRAME_BYTES, MAX_EXPORT_FRAME_BYTES)
        private val effectiveWorkers = MemoryGuard.recommendedWorkerCount(context, workerCount)
        private val slotBytes = (frameCapacity.toLong() * 2L) + 128L
        private val maxInFlightSlots = (memoryBudgetBytes / slotBytes).toInt()
            .coerceIn(2, MAX_INFLIGHT_SLOTS)

        private val permitSemaphore = Semaphore(maxInFlightSlots)
        private val plainPool = ArrayBlockingQueue<ByteArray>(maxInFlightSlots + 2)
        private val cipherPool = ArrayBlockingQueue<ByteArray>(maxInFlightSlots + 2)
        private val completedQueue = ArrayBlockingQueue<EncryptedFrame>(maxInFlightSlots + 2)
        private val writerLock = Any()
        private val reorderBuffer = TreeMap<Long, EncryptedFrame>()

        private val dataOut = DataOutputStream(rawOutput)
        private var nextSubmitIndex = startFrameIndex
        private var nextWriteIndex = startFrameIndex
        private var currentPlainBuf = borrowPlainBuffer()
        private var currentBuffered = 0
        private var framesEmitted = 0L
        private var rawBytesEmitted = 0L
        private val failedRef = AtomicReference<Throwable?>(null)
        private val closedFlag = AtomicBoolean(false)

        private val executor = if (effectiveWorkers > 1) {
            Executors.newFixedThreadPool(effectiveWorkers) { runnable ->
                Thread(runnable, "NovaAcEncWorker").apply { isDaemon = true }
            }
        } else null

        private val singleCipher by lazy {
            Cipher.getInstance(ArchiveKeyProvider.AES_TRANSFORMATION)
        }
        private val singleNonceScratch = ByteArray(baseNonce.size.coerceAtLeast(ArchiveKeyProvider.NONCE_BYTES))
        private val singleAadScratch = ByteArray(8)

        private val threadCipher = ThreadLocal.withInitial {
            Cipher.getInstance(ArchiveKeyProvider.AES_TRANSFORMATION)
        }
        private val threadNonce = ThreadLocal.withInitial {
            ByteArray(baseNonce.size.coerceAtLeast(ArchiveKeyProvider.NONCE_BYTES))
        }
        private val threadAad = ThreadLocal.withInitial { ByteArray(8) }

        private fun borrowPlainBuffer(): ByteArray =
            plainPool.poll() ?: ByteArray(frameCapacity)

        private fun borrowCipherBuffer(): ByteArray =
            cipherPool.poll() ?: ByteArray(frameCapacity + 64)

        override fun write(b: Int) {
            checkNotFailed()
            if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
            currentPlainBuf[currentBuffered++] = b.toByte()
            if (currentBuffered == frameCapacity) {
                submitCurrentFrame()
            }
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            checkNotFailed()
            if (len <= 0) return
            var srcOff = off
            var remaining = len
            while (remaining > 0) {
                if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
                val space = frameCapacity - currentBuffered
                val copied = minOf(remaining, space)
                System.arraycopy(b, srcOff, currentPlainBuf, currentBuffered, copied)
                currentBuffered += copied
                srcOff += copied
                remaining -= copied
                if (currentBuffered == frameCapacity) {
                    submitCurrentFrame()
                }
            }
        }

        /**
         * Flushes any buffered plaintext as a complete AEAD frame and drains every in-flight
         * worker frame to [rawOutput] in exact sequential order. Safe checkpoint boundary.
         */
        fun flushFrameBoundary(): FrameStats {
            checkNotFailed()
            if (currentBuffered > 0) {
                submitCurrentFrame()
            }
            drainAllInFlight(waitForAll = true)
            dataOut.flush()
            return FrameStats(
                framesWritten = framesEmitted,
                lastFrameIndex = nextWriteIndex - 1L,
                bytesWrittenToRaw = rawBytesEmitted,
            )
        }

        override fun flush() {
            checkNotFailed()
            drainReadyFramesLocked()
            dataOut.flush()
        }

        /**
         * Finishes framing and writes the `-1` EOF marker unless [writeTerminator] is false.
         */
        fun finish(writeTerminator: Boolean = true): FrameStats {
            if (closedFlag.getAndSet(true)) {
                return FrameStats(framesEmitted, nextWriteIndex - 1L, rawBytesEmitted)
            }
            return try {
                flushFrameBoundary()
                if (writeTerminator) {
                    dataOut.writeLong(-1L)
                    dataOut.writeInt(0)
                    dataOut.writeInt(0)
                    rawBytesEmitted += 16L
                    dataOut.flush()
                }
                FrameStats(framesEmitted, nextWriteIndex - 1L, rawBytesEmitted)
            } finally {
                executor?.shutdownNow()
                Arrays.fill(currentPlainBuf, 0.toByte())
                while (true) {
                    val b = plainPool.poll() ?: break
                    Arrays.fill(b, 0.toByte())
                }
                cipherPool.clear()
                completedQueue.clear()
                reorderBuffer.clear()
            }
        }

        override fun close() {
            finish(writeTerminator = true)
        }

        private fun submitCurrentFrame() {
            waitIfPausedOrCancelled(checkMemory = true)
            val plainLen = currentBuffered
            if (plainLen <= 0) return
            currentBuffered = 0
            val plainBuf = currentPlainBuf
            currentPlainBuf = borrowPlainBuffer()

            val frameIndex = nextSubmitIndex++

            drainReadyFramesLocked()
            while (!permitSemaphore.tryAcquire(25L, TimeUnit.MILLISECONDS)) {
                checkNotFailed()
                if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
                drainReadyFramesLocked()
            }

            if (executor == null) {
                try {
                    val encrypted = encryptFrame(
                        cipher = singleCipher,
                        nonceScratch = singleNonceScratch,
                        aadScratch = singleAadScratch,
                        plainBuf = plainBuf,
                        plainLen = plainLen,
                        frameIndex = frameIndex,
                    )
                    writeOrderedFrame(encrypted)
                } catch (t: Throwable) {
                    Arrays.fill(plainBuf, 0.toByte())
                    plainPool.offer(plainBuf)
                    permitSemaphore.release()
                    failedRef.compareAndSet(null, t)
                    throw t
                }
            } else {
                executor.submit {
                    try {
                        waitIfPausedOrCancelled(checkMemory = false)
                        val cipher = threadCipher.get()!!
                        val nonceScratch = threadNonce.get()!!
                        val aadScratch = threadAad.get()!!
                        val encrypted = encryptFrame(cipher, nonceScratch, aadScratch, plainBuf, plainLen, frameIndex)
                        completedQueue.put(encrypted)
                    } catch (t: Throwable) {
                        failedRef.compareAndSet(null, t)
                        Arrays.fill(plainBuf, 0.toByte())
                        plainPool.offer(plainBuf)
                        permitSemaphore.release()
                    }
                }
                drainReadyFramesLocked()
            }
        }

        private fun encryptFrame(
            cipher: Cipher,
            nonceScratch: ByteArray,
            aadScratch: ByteArray,
            plainBuf: ByteArray,
            plainLen: Int,
            frameIndex: Long,
        ): EncryptedFrame {
            val cipherBuf = borrowCipherBuffer()
            ArchiveKeyProvider.writeFrameNonceInto(baseNonce, frameIndex, nonceScratch)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                key,
                GCMParameterSpec(ArchiveKeyProvider.GCM_TAG_BITS, nonceScratch),
            )
            if (aadHeader.isNotEmpty()) {
                cipher.updateAAD(aadHeader)
                ArchiveKeyProvider.writeLongBigEndian(aadScratch, frameIndex)
                cipher.updateAAD(aadScratch)
            }
            val cipherLen = cipher.doFinal(plainBuf, 0, plainLen, cipherBuf)
            return EncryptedFrame(frameIndex, plainLen, cipherLen, plainBuf, cipherBuf)
        }

        private fun drainReadyFramesLocked() {
            synchronized(writerLock) {
                while (true) {
                    val ready = completedQueue.poll() ?: break
                    reorderBuffer[ready.index] = ready
                }
                while (true) {
                    val next = reorderBuffer.remove(nextWriteIndex) ?: break
                    emitSerializedFrame(next)
                }
            }
            checkNotFailed()
        }

        private fun drainAllInFlight(waitForAll: Boolean) {
            if (executor == null) return
            while (true) {
                checkNotFailed()
                if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
                drainReadyFramesLocked()
                if (!waitForAll || nextWriteIndex >= nextSubmitIndex) break
                val item = completedQueue.poll(30L, TimeUnit.MILLISECONDS)
                if (item != null) {
                    synchronized(writerLock) {
                        reorderBuffer[item.index] = item
                        while (true) {
                            val next = reorderBuffer.remove(nextWriteIndex) ?: break
                            emitSerializedFrame(next)
                        }
                    }
                }
            }
        }

        private fun writeOrderedFrame(frame: EncryptedFrame) {
            synchronized(writerLock) {
                reorderBuffer[frame.index] = frame
                while (true) {
                    val next = reorderBuffer.remove(nextWriteIndex) ?: break
                    emitSerializedFrame(next)
                }
            }
        }

        private fun emitSerializedFrame(frame: EncryptedFrame) {
            try {
                dataOut.writeLong(frame.index)
                dataOut.writeInt(frame.plainLen)
                dataOut.writeInt(frame.cipherLen)
                dataOut.write(frame.cipherBuf, 0, frame.cipherLen)
                framesEmitted++
                nextWriteIndex++
                rawBytesEmitted += 16L + frame.cipherLen.toLong()
            } finally {
                Arrays.fill(frame.plainBuf, 0.toByte())
                plainPool.offer(frame.plainBuf)
                cipherPool.offer(frame.cipherBuf)
                permitSemaphore.release()
            }
        }

        private fun waitIfPausedOrCancelled(checkMemory: Boolean) {
            if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
            while (shouldPause()) {
                if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
                Thread.sleep(50L)
            }
            if (checkMemory) {
                MemoryGuard.awaitSafeMemoryWindow(context = context, shouldCancel = shouldCancel)
            }
        }

        private fun checkNotFailed() {
            val err = failedRef.get()
            if (err != null) {
                if (err is RuntimeException) throw err
                if (err is IOException) throw err
                throw IOException(err.message ?: "Parallel NovaAc cipher failure", err)
            }
        }
    }

    /**
     * Reads, authenticates, and decrypts framed AES-GCM data across 1..4 worker threads with
     * strictly bounded memory and delivers decrypted plaintext chunks in strict `frameIndex` order.
     */
    fun parallelReadFramedStream(
        input: DataInputStream,
        key: SecretKey,
        baseNonce: ByteArray,
        aadHeader: ByteArray,
        maxFrameBytes: Int,
        workerCount: Int = 4,
        memoryBudgetBytes: Long = computeMemoryBudgetBytes(),
        shouldCancel: () -> Boolean = { false },
        onPlaintextChunk: (buffer: ByteArray, length: Int, frameIndex: Long) -> Unit,
    ): DecryptVerificationStats {
        val safeMaxFrame = maxFrameBytes.coerceIn(MIN_FRAME_BYTES, MAX_FRAME_BYTES)
        val effectiveWorkers = workerCount.coerceIn(1, MAX_WORKERS)
        val slotBytes = (safeMaxFrame.toLong() * 2L) + 128L
        val hardSlotCap = if (safeMaxFrame > MAX_EXPORT_FRAME_BYTES) 2 else MAX_INFLIGHT_SLOTS
        val maxInFlight = (memoryBudgetBytes / slotBytes).toInt()
            .coerceIn(1, hardSlotCap)

        val permitSemaphore = Semaphore(maxInFlight)
        val cipherPool = ArrayBlockingQueue<ByteArray>(maxInFlight + 2)
        val plainPool = ArrayBlockingQueue<ByteArray>(maxInFlight + 2)
        val completedQueue = ArrayBlockingQueue<DecryptedFrame>(maxInFlight + 2)
        val reorderBuffer = TreeMap<Long, DecryptedFrame>()
        val failedRef = AtomicReference<Throwable?>(null)

        var expectedSubmitted = 0L
        var nextConsumeIndex = 0L
        var totalPlainBytes = 0L
        var totalCipherBytes = 0L

        val executor = if (effectiveWorkers > 1) {
            Executors.newFixedThreadPool(effectiveWorkers) { runnable ->
                Thread(runnable, "NovaAcDecWorker").apply { isDaemon = true }
            }
        } else null
        val threadCipher = ThreadLocal.withInitial {
            Cipher.getInstance(ArchiveKeyProvider.AES_TRANSFORMATION)
        }
        val threadNonce = ThreadLocal.withInitial {
            ByteArray(baseNonce.size.coerceAtLeast(ArchiveKeyProvider.NONCE_BYTES))
        }
        val threadAad = ThreadLocal.withInitial { ByteArray(8) }
        val singleCipher by lazy { Cipher.getInstance(ArchiveKeyProvider.AES_TRANSFORMATION) }
        val singleNonce = ByteArray(baseNonce.size.coerceAtLeast(ArchiveKeyProvider.NONCE_BYTES))
        val singleAad = ByteArray(8)

        fun drainAvailable(waitOne: Boolean = false) {
            while (true) {
                failedRef.get()?.let { throw it }
                if (shouldCancel()) throw CancellationException("NovaAc import/verify cancelled")
                while (true) {
                    val item = completedQueue.poll() ?: break
                    reorderBuffer[item.index] = item
                }
                var emittedAny = false
                while (true) {
                    val next = reorderBuffer.remove(nextConsumeIndex) ?: break
                    try {
                        onPlaintextChunk(next.plainBuf, next.plainLen, next.index)
                        totalPlainBytes += next.plainLen.toLong()
                        nextConsumeIndex++
                        emittedAny = true
                    } finally {
                        Arrays.fill(next.plainBuf, 0.toByte())
                        plainPool.offer(next.plainBuf)
                        cipherPool.offer(next.cipherBuf)
                        permitSemaphore.release()
                    }
                }
                if (!waitOne || emittedAny || nextConsumeIndex >= expectedSubmitted) break
                val awaited = completedQueue.poll(30L, TimeUnit.MILLISECONDS)
                if (awaited != null) {
                    reorderBuffer[awaited.index] = awaited
                }
            }
        }

        try {
            while (true) {
                failedRef.get()?.let { throw it }
                if (shouldCancel()) throw CancellationException("NovaAc import/verify cancelled")
                val frameIndex = input.readLong()
                val plainLength = input.readInt()
                val cipherLength = input.readInt()
                if (frameIndex == -1L) {
                    require(plainLength == 0 && cipherLength == 0) {
                        "Malformed framed archive terminator (expected 0/0, got $plainLength/$cipherLength)"
                    }
                    break
                }
                require(frameIndex == expectedSubmitted) {
                    "Framed archive sequence interrupted at frame $expectedSubmitted (found $frameIndex)"
                }
                require(plainLength in 1..safeMaxFrame) {
                    "Invalid framed archive plaintext length $plainLength (max $safeMaxFrame)"
                }
                require(cipherLength in (plainLength + 16)..(plainLength + 32)) {
                    "Invalid framed archive ciphertext length $cipherLength for plaintext $plainLength"
                }

                while (!permitSemaphore.tryAcquire(25L, TimeUnit.MILLISECONDS)) {
                    drainAvailable(waitOne = false)
                }

                val cipherBuf = cipherPool.poll() ?: ByteArray(safeMaxFrame + 64)
                input.readFully(cipherBuf, 0, cipherLength)
                totalCipherBytes += cipherLength.toLong()
                val submittedIdx = expectedSubmitted++

                if (executor == null) {
                    val plainBuf = plainPool.poll() ?: ByteArray(safeMaxFrame + 32)
                    try {
                        ArchiveKeyProvider.writeFrameNonceInto(baseNonce, submittedIdx, singleNonce)
                        singleCipher.init(
                            Cipher.DECRYPT_MODE,
                            key,
                            GCMParameterSpec(ArchiveKeyProvider.GCM_TAG_BITS, singleNonce),
                        )
                        if (aadHeader.isNotEmpty()) {
                            singleCipher.updateAAD(aadHeader)
                            ArchiveKeyProvider.writeLongBigEndian(singleAad, submittedIdx)
                            singleCipher.updateAAD(singleAad)
                        }
                        val decLen = singleCipher.doFinal(cipherBuf, 0, cipherLength, plainBuf)
                        require(decLen == plainLength) {
                            "Framed archive length mismatch at frame $submittedIdx"
                        }
                        completedQueue.put(DecryptedFrame(submittedIdx, decLen, plainBuf, cipherBuf))
                    } catch (t: Throwable) {
                        Arrays.fill(plainBuf, 0.toByte())
                        plainPool.offer(plainBuf)
                        cipherPool.offer(cipherBuf)
                        permitSemaphore.release()
                        throw t
                    }
                    drainAvailable(waitOne = true)
                } else {
                    executor.submit {
                        val plainBuf = plainPool.poll() ?: ByteArray(safeMaxFrame + 32)
                        try {
                            if (shouldCancel()) throw CancellationException("NovaAc cancelled")
                            val cipher = threadCipher.get()!!
                            val nonceScratch = threadNonce.get()!!
                            val aadScratch = threadAad.get()!!
                            ArchiveKeyProvider.writeFrameNonceInto(baseNonce, submittedIdx, nonceScratch)
                            cipher.init(
                                Cipher.DECRYPT_MODE,
                                key,
                                GCMParameterSpec(ArchiveKeyProvider.GCM_TAG_BITS, nonceScratch),
                            )
                            if (aadHeader.isNotEmpty()) {
                                cipher.updateAAD(aadHeader)
                                ArchiveKeyProvider.writeLongBigEndian(aadScratch, submittedIdx)
                                cipher.updateAAD(aadScratch)
                            }
                            val decLen = cipher.doFinal(cipherBuf, 0, cipherLength, plainBuf)
                            require(decLen == plainLength) {
                                "Framed archive length mismatch at frame $submittedIdx"
                            }
                            completedQueue.put(DecryptedFrame(submittedIdx, decLen, plainBuf, cipherBuf))
                        } catch (t: Throwable) {
                            failedRef.compareAndSet(null, t)
                            Arrays.fill(plainBuf, 0.toByte())
                            plainPool.offer(plainBuf)
                            cipherPool.offer(cipherBuf)
                            permitSemaphore.release()
                        }
                    }
                    drainAvailable(waitOne = false)
                }
            }

            while (nextConsumeIndex < expectedSubmitted) {
                drainAvailable(waitOne = true)
            }
            require(expectedSubmitted > 0L) {
                "Framed archive contained no encrypted body frames"
            }
            return DecryptVerificationStats(
                totalFrames = expectedSubmitted,
                totalPlaintextBytes = totalPlainBytes,
                totalCiphertextBytes = totalCipherBytes,
            )
        } finally {
            executor?.shutdownNow()
            cipherPool.clear()
            while (true) {
                val b = plainPool.poll() ?: break
                Arrays.fill(b, 0.toByte())
            }
            completedQueue.clear()
            reorderBuffer.clear()
        }
    }

    /**
     * Bridges [parallelReadFramedStream] into a standard pull [InputStream] consumed by
     * `GZIPInputStream -> DataInputStream` using recycled pooled chunks with zero per-frame allocations.
     */
    fun openDecryptedFramedInputStream(
        rawStream: BufferedInputStream,
        key: SecretKey,
        baseNonce: ByteArray,
        aadHeader: ByteArray,
        maxFrameBytes: Int,
        workerCount: Int = 4,
        memoryBudgetBytes: Long = computeMemoryBudgetBytes(),
        shouldCancel: () -> Boolean = { false },
    ): InputStream {
        val maxChunks = if (maxFrameBytes > MAX_EXPORT_FRAME_BYTES) 2 else 4
        val queue = ArrayBlockingQueue<PooledChunk>(maxChunks + 1)
        val chunkPool = ArrayBlockingQueue<PooledChunk>(maxChunks)
        val eofSentinel = PooledChunk(ByteArray(0), -1)
        val readerError = AtomicReference<Throwable?>(null)
        val producerClosed = AtomicBoolean(false)

        val feederThread = Thread({
            try {
                DataInputStream(rawStream).use { dataIn ->
                    parallelReadFramedStream(
                        input = dataIn,
                        key = key,
                        baseNonce = baseNonce,
                        aadHeader = aadHeader,
                        maxFrameBytes = maxFrameBytes,
                        workerCount = workerCount,
                        memoryBudgetBytes = memoryBudgetBytes,
                        shouldCancel = { shouldCancel() || producerClosed.get() },
                    ) { buffer, length, _ ->
                        if (length > 0 && !producerClosed.get()) {
                            var chunk = chunkPool.poll()
                            if (chunk == null || chunk.buf.size < length) {
                                chunk = PooledChunk(ByteArray(maxOf(length, maxFrameBytes.coerceAtMost(MAX_FRAME_BYTES))))
                            }
                            System.arraycopy(buffer, 0, chunk.buf, 0, length)
                            chunk.len = length
                            while (!producerClosed.get()) {
                                if (queue.offer(chunk, 50L, TimeUnit.MILLISECONDS)) break
                            }
                        }
                    }
                }
            } catch (t: Throwable) {
                readerError.compareAndSet(null, t)
            } finally {
                queue.offer(eofSentinel)
            }
        }, "NovaAcDecFeeder").apply {
            isDaemon = true
            start()
        }

        return object : InputStream() {
            private var current: PooledChunk? = null
            private var pos = 0
            private var eof = false

            private fun recycleCurrent() {
                val cur = current ?: return
                current = null
                if (cur !== eofSentinel && cur.buf.isNotEmpty()) {
                    Arrays.fill(cur.buf, 0, cur.len.coerceAtMost(cur.buf.size), 0.toByte())
                    cur.len = 0
                    chunkPool.offer(cur)
                }
            }

            private fun ensureChunk(): Boolean {
                while ((current == null || pos >= current!!.len) && !eof) {
                    recycleCurrent()
                    readerError.get()?.let { err ->
                        throw (err as? IOException ?: IOException(err.message ?: "Framed decrypt error", err))
                    }
                    val next = queue.poll(50L, TimeUnit.MILLISECONDS) ?: continue
                    if (next === eofSentinel || next.len < 0) {
                        readerError.get()?.let { err ->
                            throw (err as? IOException ?: IOException(err.message ?: "Framed decrypt error", err))
                        }
                        eof = true
                        return false
                    }
                    current = next
                    pos = 0
                }
                val active = current
                return active != null && pos < active.len
            }

            override fun read(): Int {
                if (!ensureChunk()) return -1
                return current!!.buf[pos++].toInt() and 0xFF
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (len == 0) return 0
                if (!ensureChunk()) return -1
                val cur = current!!
                val copied = minOf(len, cur.len - pos)
                System.arraycopy(cur.buf, pos, b, off, copied)
                pos += copied
                return copied
            }

            override fun close() {
                producerClosed.set(true)
                recycleCurrent()
                while (true) {
                    val item = queue.poll() ?: break
                    if (item.buf.isNotEmpty()) Arrays.fill(item.buf, 0.toByte())
                }
                while (true) {
                    val pooled = chunkPool.poll() ?: break
                    Arrays.fill(pooled.buf, 0.toByte())
                }
                runCatching { rawStream.close() }
                feederThread.interrupt()
            }
        }
    }
}
