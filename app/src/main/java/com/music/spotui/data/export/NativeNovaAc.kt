package com.music.spotui.data.export

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import com.music.spotui.util.AppDiagnostics
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * JNI bridge for SpotUI's off-heap C++ NovaAc streaming engine (`libnovaac_native.so`).
 *
 * Uses aligned `posix_memalign` native blocks (4..6 slots of 256 KiB..1 MiB, <= 16 MiB total),
 * vendored Apache-2.0 Mbed TLS 3.6.3 AES-256-GCM (ARMv8 AESCE when available), POSIX FD I/O,
 * and Stored-Block GZIP with zero payload `ByteArray` allocations on the JVM heap.
 */
object NativeNovaAc {

    @Volatile
    private var loadAttempted = false

    @Volatile
    private var loaded = false

    @Volatile
    private var loadErrorMessage: String? = null

    private val activeHandles = ConcurrentHashMap.newKeySet<Long>()

    val isAvailable: Boolean
        get() {
            ensureLoaded()
            return loaded
        }

    val lastLoadError: String?
        get() = loadErrorMessage

    @Synchronized
    private fun ensureLoaded() {
        if (loadAttempted) return
        loadAttempted = true
        loaded = try {
            System.loadLibrary("novaac_native")
            loadErrorMessage = null
            true
        } catch (t: Throwable) {
            loadErrorMessage = t.message ?: t.javaClass.simpleName
            AppDiagnostics.warning("NativeNovaAc", "libnovaac_native unavailable (${loadErrorMessage}); using bounded Kotlin streaming engine")
            false
        }
    }

    @Keep
    data class NativeExportResult(
        val success: Boolean,
        val archiveBytesWritten: Long,
        val sourceBytesCopied: Long,
        val includedAudioTrackCount: Int,
        val skippedAudioTrackCount: Int,
        val framesWritten: Long,
        val archiveSha256Hex: String,
        val failureCode: String,
        val failureMessage: String,
        val poolHighWater: Int,
        val poolBytesAllocated: Long,
    )

    @Keep
    data class NativeVerifyResult(
        val success: Boolean,
        val totalFrames: Long,
        val totalPlaintextBytes: Long,
        val totalCiphertextBytes: Long,
        val verifiedTrackCount: Int,
        val verifiedAudioTrackCount: Int,
        val verifiedAudioBytes: Long,
        val archiveSha256Hex: String,
        val failureCode: String,
        val failureMessage: String,
    )

    @Keep
    data class NativeRestoredTrack(
        val stableId: String,
        val title: String,
        val artist: String,
        val album: String,
        val artworkUri: String,
        val durationMs: Int,
        val explicit: Boolean,
        val artistIds: String,
        val audioContainer: String,
        val audioFileName: String,
        val audioSha256: String,
        val restoredAudioPath: String,
        val restoredAudioBytes: Long,
    )

    @Keep
    data class NativeDecryptResult(
        val success: Boolean,
        val collectionName: String,
        val sourceType: String,
        val importedAudioFileCount: Int,
        val totalFrames: Long,
        val tracks: Array<NativeRestoredTrack>,
        val failureCode: String,
        val failureMessage: String,
    )

    @Keep
    interface ProgressListener {
        fun onNativeProgress(
            stageOrdinal: Int,
            trackIndex: Int,
            totalTracks: Int,
            curTrackBytes: Long,
            curTrackTotal: Long,
            sourceProcessed: Long,
            archiveWritten: Long,
            includedCount: Int,
            skippedCount: Int,
            bytesPerSec: Long,
        )
    }

    data class BufferPoolStats(
        val totalBlocks: Int,
        val blockCapacityBytes: Int,
        val inUse: Int,
        val highWaterMark: Int,
        val bytesAllocated: Long,
        val waitsCount: Long,
        val acquireCount: Long,
        val releaseCount: Long,
        val activePoolBytes: Long,
    )

    fun createControlHandle(): Long {
        if (!isAvailable) return 0L
        val h = nativeCreateControlHandle()
        if (h != 0L) activeHandles.add(h)
        return h
    }

    fun destroyControlHandle(handle: Long) {
        if (handle == 0L || !isAvailable) return
        activeHandles.remove(handle)
        nativeDestroyControlHandle(handle)
    }

    fun setPaused(handle: Long, paused: Boolean) {
        if (handle != 0L && isAvailable) nativeSetPaused(handle, paused)
    }

    fun setAllActivePaused(paused: Boolean) {
        if (!isAvailable) return
        activeHandles.forEach { handle ->
            runCatching { nativeSetPaused(handle, paused) }
        }
    }

    fun cancelExport(handle: Long) {
        if (handle != 0L && isAvailable) nativeCancelExport(handle)
    }

    fun selfTestCrypto(): Boolean {
        if (!isAvailable) return false
        return runCatching { nativeSelfTestCrypto() }.getOrDefault(false)
    }

    fun getBufferPoolStats(): BufferPoolStats? {
        if (!isAvailable) return null
        val raw = runCatching { nativeGetBufferPoolStats() }.getOrNull() ?: return null
        if (raw.size < 9) return null
        return BufferPoolStats(
            totalBlocks = raw[0].toInt(),
            blockCapacityBytes = raw[1].toInt(),
            inUse = raw[2].toInt(),
            highWaterMark = raw[3].toInt(),
            bytesAllocated = raw[4],
            waitsCount = raw[5],
            acquireCount = raw[6],
            releaseCount = raw[7],
            activePoolBytes = raw[8],
        )
    }

    /**
     * Resolves a readable FD (`detachFd()`) for a `content://` URI or returns the POSIX path for files.
     */
    fun openSourceFdIfContentUri(context: Context, uriOrPath: String): Pair<String, Int> {
        if (!uriOrPath.startsWith("content://", ignoreCase = true) &&
            !uriOrPath.startsWith("file://", ignoreCase = true)
        ) {
            return uriOrPath to -1
        }
        val uri = Uri.parse(uriOrPath)
        if (uri.scheme.equals("file", ignoreCase = true)) {
            return (uri.path ?: "") to -1
        }
        val pfd = context.contentResolver.openFileDescriptor(uri, "r")
            ?: return "" to -1
        return "" to pfd.detachFd()
    }

    fun closeDetachedFdQuietly(fd: Int) {
        if (fd < 0) return
        runCatching {
            ParcelFileDescriptor.adoptFd(fd).close()
        }
    }

    fun runNativeExport(
        controlHandle: Long,
        collectionName: String,
        sourceType: String,
        createdAt: String,
        headerBytes: ByteArray,
        rawKey32: ByteArray,
        baseNonce12: ByteArray,
        framePlaintextBytes: Int,
        workerCount: Int,
        zeroDeflate: Boolean,
        stagingPartialPath: String,
        stagingFinalPath: String,
        destFd: Int,
        ownsDestFd: Boolean,
        trackStableIds: Array<String>,
        trackTitles: Array<String>,
        trackArtists: Array<String>,
        trackAlbums: Array<String>,
        trackArtworkUris: Array<String>,
        trackDurationsMs: IntArray,
        trackExplicits: BooleanArray,
        trackArtistIds: Array<String>,
        trackHasAudio: BooleanArray,
        trackContainers: Array<String>,
        trackFileNames: Array<String>,
        trackSourcePaths: Array<String>,
        trackSourceFds: IntArray,
        trackExpectedBytes: LongArray,
        progressListener: ProgressListener?,
    ): NativeExportResult {
        check(isAvailable) { "NativeNovaAc library is not loaded" }
        return nativeExportArchive(
            controlHandle,
            collectionName,
            sourceType,
            createdAt,
            headerBytes,
            rawKey32,
            baseNonce12,
            framePlaintextBytes,
            workerCount,
            zeroDeflate,
            stagingPartialPath,
            stagingFinalPath,
            destFd,
            ownsDestFd,
            trackStableIds,
            trackTitles,
            trackArtists,
            trackAlbums,
            trackArtworkUris,
            trackDurationsMs,
            trackExplicits,
            trackArtistIds,
            trackHasAudio,
            trackContainers,
            trackFileNames,
            trackSourcePaths,
            trackSourceFds,
            trackExpectedBytes,
            progressListener,
        )
    }

    fun verifyArchive(
        controlHandle: Long,
        archivePath: String,
        archiveFd: Int,
        rawKey32: ByteArray,
        workerCount: Int,
        deepVerify: Boolean = true,
    ): NativeVerifyResult {
        check(isAvailable) { "NativeNovaAc library is not loaded" }
        return nativeVerifyArchive(controlHandle, archivePath, archiveFd, rawKey32, workerCount, deepVerify)
    }

    fun decryptImportArchive(
        controlHandle: Long,
        archivePath: String,
        archiveFd: Int,
        outputAudioDir: String,
        rawKey32: ByteArray,
        workerCount: Int,
    ): NativeDecryptResult {
        check(isAvailable) { "NativeNovaAc library is not loaded" }
        return nativeDecryptImportArchive(controlHandle, archivePath, archiveFd, outputAudioDir, rawKey32, workerCount)
    }

    private external fun nativeCreateControlHandle(): Long
    private external fun nativeDestroyControlHandle(handle: Long)
    private external fun nativeSetPaused(handle: Long, paused: Boolean)
    private external fun nativeCancelExport(handle: Long)
    private external fun nativeSelfTestCrypto(): Boolean
    private external fun nativeGetBufferPoolStats(): LongArray

    private external fun nativeExportArchive(
        controlHandle: Long,
        collectionName: String,
        sourceType: String,
        createdAt: String,
        headerBytes: ByteArray,
        rawKey32: ByteArray,
        baseNonce12: ByteArray,
        framePlaintextBytes: Int,
        workerCount: Int,
        zeroDeflate: Boolean,
        stagingPartialPath: String,
        stagingFinalPath: String,
        destFd: Int,
        ownsDestFd: Boolean,
        trackStableIds: Array<String>,
        trackTitles: Array<String>,
        trackArtists: Array<String>,
        trackAlbums: Array<String>,
        trackArtworkUris: Array<String>,
        trackDurationsMs: IntArray,
        trackExplicits: BooleanArray,
        trackArtistIds: Array<String>,
        trackHasAudio: BooleanArray,
        trackContainers: Array<String>,
        trackFileNames: Array<String>,
        trackSourcePaths: Array<String>,
        trackSourceFds: IntArray,
        trackExpectedBytes: LongArray,
        progressListener: ProgressListener?,
    ): NativeExportResult

    private external fun nativeVerifyArchive(
        controlHandle: Long,
        archivePath: String,
        archiveFd: Int,
        rawKey32: ByteArray,
        workerCount: Int,
        deepVerify: Boolean,
    ): NativeVerifyResult

    private external fun nativeDecryptImportArchive(
        controlHandle: Long,
        archivePath: String,
        archiveFd: Int,
        outputAudioDir: String,
        rawKey32: ByteArray,
        workerCount: Int,
    ): NativeDecryptResult
}
