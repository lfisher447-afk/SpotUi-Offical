package com.music.spotui.data.export

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.music.spotui.util.AppDiagnostics
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Arrays
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Orchestrates off-heap C++ (`NativeNovaAc`) export/verify/decrypt when raw DEK bytes are
 * available (`KEYSTORE_ENVELOPE_V1` / `WEB_PASSPHRASE`), with bounded small-frame Kotlin fallback
 * for JVM unit tests and legacy `KEYSTORE_DIRECT` TEE keys.
 */
object NativeExportEngine {

    fun canUseNativeEngine(keyMaterial: ArchiveKeyProvider.KeyMaterial): Boolean {
        return NativeNovaAc.isAvailable && keyMaterial is ArchiveKeyProvider.InMemoryArchiveKeyMaterial
    }

    data class NativeRunResult(
        val archiveBytesWritten: Long,
        val sourceBytesCopied: Long,
        val includedAudioTrackCount: Int,
        val skippedAudioTrackCount: Int,
        val archiveSha256Hex: String,
    )

    fun exportArchiveNative(
        context: Context,
        plan: NovaAcExportManager.FullAudioArchivePlan,
        header: NovaAcExportManager.Header,
        headerBytes: ByteArray,
        keyMaterial: ArchiveKeyProvider.InMemoryArchiveKeyMaterial,
        baseNonce: ByteArray,
        framePlaintextBytes: Int,
        workerCount: Int,
        zeroDeflate: Boolean,
        stagingPartialFile: File?,
        stagingFinalFile: File?,
        directDestination: Uri?,
        onProgress: (
            stageOrdinal: Int,
            trackIndex: Int,
            totalTracks: Int,
            currentTrackTitle: String,
            currentTrackBytes: Long,
            currentTrackTotal: Long,
            sourceProcessed: Long,
            archiveWritten: Long,
            includedCount: Int,
            skippedCount: Int,
            bytesPerSec: Long,
        ) -> Unit,
        shouldCancel: () -> Boolean,
    ): NativeRunResult {
        val count = plan.songs.size
        val stableIds = Array(count) { i -> plan.songs[i].spotifyTrackId.ifBlank { "local:${plan.songs[i].id}" } }
        val titles = Array(count) { i -> plan.songs[i].title }
        val artists = Array(count) { i -> plan.songs[i].singer }
        val albums = Array(count) { i -> plan.songs[i].album }
        val artworkUris = Array(count) { i -> plan.songs[i].coverUri }
        val durationsMs = IntArray(count) { i -> plan.songs[i].durationMs.coerceAtLeast(0) }
        val explicits = BooleanArray(count) { i -> plan.songs[i].explicit }
        val artistIds = Array(count) { i -> plan.songs[i].artistIds }
        val hasAudio = BooleanArray(count)
        val containers = Array(count) { "m4a" }
        val fileNames = Array(count) { "" }
        val sourcePaths = Array(count) { "" }
        val sourceFds = IntArray(count) { -1 }
        val expectedBytes = LongArray(count)

        val includeAudio = plan.mode != NovaAcExportManager.AudioPayloadMode.METADATA_ONLY
        val openedFds = mutableListOf<Int>()
        var destPfd: ParcelFileDescriptor? = null
        val controlHandle = NativeNovaAc.createControlHandle()
        val keyCopy = keyMaterial.exportRawKeyCopy()

        // Background watcher propagates Kotlin shouldCancel() and MemoryGuard pause/resume to C++ workers
        val stopWatcher = AtomicBoolean(false)
        val watcherThread = Thread({
            var wasPaused = false
            while (!stopWatcher.get()) {
                if (shouldCancel()) {
                    NativeNovaAc.cancelExport(controlHandle)
                    break
                }
                val pause = MemoryGuard.evaluateShouldPause(context)
                if (pause != wasPaused) {
                    wasPaused = pause
                    NativeNovaAc.setPaused(controlHandle, pause)
                }
                try {
                    Thread.sleep(60L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }, "NovaAcNativeGuard").apply {
            isDaemon = true
            start()
        }

        try {
            for (i in 0 until count) {
                val cov = plan.coverage[i]
                if (includeAudio && cov.available) {
                    val src = cov.path
                    if (src.isNullOrBlank()) {
                        throw NovaAcExportManager.NovaAcExportException(
                            NovaAcExportManager.ExportFailureCode.SOURCE_CHANGED,
                            "Downloaded track #${i + 1} (${plan.songs[i].title}) has no readable path/URI",
                        )
                    }
                    val (pathStr, fd) = NativeNovaAc.openSourceFdIfContentUri(context, src)
                    if (pathStr.isBlank() && fd < 0) {
                        throw NovaAcExportManager.NovaAcExportException(
                            NovaAcExportManager.ExportFailureCode.SOURCE_CHANGED,
                            "Unable to open audio stream for track #${i + 1} (${plan.songs[i].title})",
                        )
                    }
                    if (fd >= 0) openedFds.add(fd)
                    val fileObj = pathStr.takeIf { it.isNotBlank() }?.let(::File)
                    val rawName = fileObj?.name?.takeIf { it.isNotBlank() }
                        ?: "${plan.songs[i].id}.m4a"
                    val ext = rawName.substringAfterLast('.', "").ifBlank { "m4a" }.lowercase()

                    hasAudio[i] = true
                    containers[i] = ext
                    fileNames[i] = rawName
                    sourcePaths[i] = pathStr
                    sourceFds[i] = fd
                    expectedBytes[i] = cov.bytes
                }
            }

            var destFd = -1
            var ownsDestFd = false
            if (stagingPartialFile == null && directDestination != null) {
                if (directDestination.scheme.equals("file", ignoreCase = true)) {
                    val p = directDestination.path
                        ?: throw NovaAcExportManager.NovaAcExportException(
                            NovaAcExportManager.ExportFailureCode.DESTINATION_OPEN_FAILED,
                            "Invalid file destination URI",
                        )
                    val f = File(p)
                    f.parentFile?.mkdirs()
                    destPfd = ParcelFileDescriptor.open(
                        f,
                        ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY,
                    )
                } else {
                    destPfd = context.contentResolver.openFileDescriptor(directDestination, "wt")
                        ?: context.contentResolver.openFileDescriptor(directDestination, "w")
                        ?: throw NovaAcExportManager.NovaAcExportException(
                            NovaAcExportManager.ExportFailureCode.DESTINATION_OPEN_FAILED,
                            "Unable to open destination URI for native direct streaming",
                        )
                }
                destFd = destPfd.detachFd()
                ownsDestFd = true
                destPfd = null
            }

            val safeFrame = MemoryGuard.recommendedFrameBytes(context, framePlaintextBytes)
            val safeWorkers = MemoryGuard.recommendedWorkerCount(context, workerCount)
            val listener = object : NativeNovaAc.ProgressListener {
                override fun onNativeProgress(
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
                ) {
                    val title = if (trackIndex in 1..titles.size) titles[trackIndex - 1] else ""
                    onProgress(
                        stageOrdinal,
                        trackIndex,
                        totalTracks,
                        title,
                        curTrackBytes,
                        curTrackTotal,
                        sourceProcessed,
                        archiveWritten,
                        includedCount,
                        skippedCount,
                        bytesPerSec,
                    )
                }
            }

            // Ownership of openedFds transfers to C++ inside runNativeExport!
            openedFds.clear()

            val res = NativeNovaAc.runNativeExport(
                controlHandle = controlHandle,
                collectionName = plan.collectionName,
                sourceType = plan.sourceType,
                createdAt = header.createdAt,
                headerBytes = headerBytes,
                rawKey32 = keyCopy,
                baseNonce12 = baseNonce,
                framePlaintextBytes = safeFrame,
                workerCount = safeWorkers,
                zeroDeflate = zeroDeflate,
                stagingPartialPath = stagingPartialFile?.absolutePath.orEmpty(),
                stagingFinalPath = stagingFinalFile?.absolutePath.orEmpty(),
                destFd = destFd,
                ownsDestFd = ownsDestFd,
                trackStableIds = stableIds,
                trackTitles = titles,
                trackArtists = artists,
                trackAlbums = albums,
                trackArtworkUris = artworkUris,
                trackDurationsMs = durationsMs,
                trackExplicits = explicits,
                trackArtistIds = artistIds,
                trackHasAudio = hasAudio,
                trackContainers = containers,
                trackFileNames = fileNames,
                trackSourcePaths = sourcePaths,
                trackSourceFds = sourceFds,
                trackExpectedBytes = expectedBytes,
                progressListener = listener,
            )

            if (!res.success) {
                val mappedCode = when (res.failureCode) {
                    "CANCELLED" -> throw CancellationException(res.failureMessage.ifBlank { "NovaAc export cancelled" })
                    "STAGING_STORAGE_INSUFFICIENT" -> NovaAcExportManager.ExportFailureCode.STAGING_STORAGE_INSUFFICIENT
                    "SOURCE_CHANGED", "SOURCE_OPEN_FAILED", "SOURCE_EMPTY" -> NovaAcExportManager.ExportFailureCode.SOURCE_CHANGED
                    "DESTINATION_OPEN_FAILED" -> NovaAcExportManager.ExportFailureCode.DESTINATION_OPEN_FAILED
                    "DESTINATION_WRITE_INTERRUPTED" -> NovaAcExportManager.ExportFailureCode.DESTINATION_WRITE_INTERRUPTED
                    "DESTINATION_VERIFICATION_FAILED" -> NovaAcExportManager.ExportFailureCode.DESTINATION_VERIFICATION_FAILED
                    else -> NovaAcExportManager.ExportFailureCode.STAGING_WRITE_FAILED
                }
                throw NovaAcExportManager.NovaAcExportException(mappedCode, res.failureMessage.ifBlank { "Native export failure (${res.failureCode})" })
            }

            AppDiagnostics.info(
                "NativeNovaAc",
                "Exported ${res.includedAudioTrackCount} audio tracks (${res.archiveBytesWritten} B, frames=${res.framesWritten}, poolPeak=${res.poolHighWater}, poolBytes=${res.poolBytesAllocated})",
            )

            return NativeRunResult(
                archiveBytesWritten = res.archiveBytesWritten,
                sourceBytesCopied = res.sourceBytesCopied,
                includedAudioTrackCount = res.includedAudioTrackCount,
                skippedAudioTrackCount = res.skippedAudioTrackCount,
                archiveSha256Hex = res.archiveSha256Hex,
            )
        } finally {
            stopWatcher.set(true)
            watcherThread.interrupt()
            Arrays.fill(keyCopy, 0.toByte())
            openedFds.forEach { NativeNovaAc.closeDetachedFdQuietly(it) }
            runCatching { destPfd?.close() }
            NativeNovaAc.destroyControlHandle(controlHandle)
        }
    }

    fun verifyStagedNative(
        context: Context,
        stagedFile: File,
        keyMaterial: ArchiveKeyProvider.InMemoryArchiveKeyMaterial,
        workerCount: Int,
        deepVerify: Boolean = true,
    ): ExportVerifier.VerificationOutcome {
        val controlHandle = NativeNovaAc.createControlHandle()
        val keyCopy = keyMaterial.exportRawKeyCopy()
        return try {
            val safeWorkers = MemoryGuard.recommendedWorkerCount(context, workerCount)
            val res = NativeNovaAc.verifyArchive(
                controlHandle = controlHandle,
                archivePath = stagedFile.absolutePath,
                archiveFd = -1,
                rawKey32 = keyCopy,
                workerCount = safeWorkers,
                deepVerify = deepVerify,
            )
            ExportVerifier.VerificationOutcome(
                passed = res.success,
                archiveBytes = stagedFile.length(),
                sha256Hex = res.archiveSha256Hex,
                verifiedTracks = res.verifiedTrackCount,
                verifiedAudioTracks = res.verifiedAudioTrackCount,
                verifiedAudioBytes = res.verifiedAudioBytes,
                failureReason = res.failureMessage,
            )
        } finally {
            Arrays.fill(keyCopy, 0.toByte())
            NativeNovaAc.destroyControlHandle(controlHandle)
        }
    }

    fun decryptImportNative(
        context: Context,
        sourceUri: Uri,
        outputAudioDir: File,
        keyMaterial: ArchiveKeyProvider.InMemoryArchiveKeyMaterial,
        workerCount: Int,
    ): NativeNovaAc.NativeDecryptResult {
        val controlHandle = NativeNovaAc.createControlHandle()
        val keyCopy = keyMaterial.exportRawKeyCopy()
        var archivePath = ""
        var archiveFd = -1
        try {
            if (sourceUri.scheme.equals("file", ignoreCase = true)) {
                archivePath = sourceUri.path.orEmpty()
            } else {
                val pfd = context.contentResolver.openFileDescriptor(sourceUri, "r")
                    ?: error("Unable to open NovaAc archive descriptor")
                archiveFd = pfd.detachFd()
            }
            val safeWorkers = MemoryGuard.recommendedWorkerCount(context, workerCount)
            return NativeNovaAc.decryptImportArchive(
                controlHandle = controlHandle,
                archivePath = archivePath,
                archiveFd = archiveFd,
                outputAudioDir = outputAudioDir.absolutePath,
                rawKey32 = keyCopy,
                workerCount = safeWorkers,
            )
        } finally {
            Arrays.fill(keyCopy, 0.toByte())
            NativeNovaAc.destroyControlHandle(controlHandle)
        }
    }
}
