package com.music.spotui.data.export

import android.content.Context
import android.net.Uri
import com.music.spotui.util.AppDiagnostics
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.concurrent.CancellationException
import java.util.zip.GZIPOutputStream

/**
 * Thrown when a resumed export has finished rebuilding and verifying the archive in private staging
 * storage, but the prior SAF `content://` destination URI permission expired across process death.
 * The coordinator turns this into a one-tap "Choose Save Location" completion flow instead of failing.
 */
class NovaAcDestinationPermissionRequiredException(
    val recovery: NovaAcExportManager.RecoverableArchive,
    val includedAudioTrackCount: Int,
    val totalTrackCount: Int,
    val sourceBytesProcessed: Long,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * Segmented, crash-resumable `.novaac` export engine backed by [NovaAcExportCheckpointStore].
 *
 * Writes bounded multi-track GZIP-member segments encrypted with per-segment random AES-256-GCM
 * nonces so crashes mid-playlist resume from the last committed segment with zero nonce reuse,
 * and crashes during SAF delivery resume directly from the verified staged archive.
 */
internal object NovaAcResumableEngine {

    private const val SEGMENT_MAGIC = "NVSEG1"
    private const val SEGMENT_MAX_BYTES = 16L * 1024L * 1024L
    private const val ARCHIVE_BUFFER_BYTES = 256 * 1024
    private const val STAGED_BUILD_FINALIZE_PCT_WEIGHT = 0.05

    internal fun computeBatchRanges(
        plan: NovaAcExportManager.FullAudioArchivePlan,
    ): List<IntRange> {
        val total = plan.songs.size
        if (total <= 1) {
            return if (total == 1) listOf(0..0) else emptyList()
        }
        val maxTracksPerBatch = if (total <= 12) 2 else 4
        val batches = mutableListOf<IntRange>()
        var start = 0
        while (start < total) {
            var end = start
            var batchBytes = 0L
            while (end < total) {
                val trackBytes = plan.coverage.getOrNull(end)?.bytes ?: 0L
                val nextCount = (end - start) + 1
                if (end > start && (nextCount > maxTracksPerBatch || (batchBytes + trackBytes) > SEGMENT_MAX_BYTES)) {
                    break
                }
                batchBytes += trackBytes
                end++
                if (nextCount >= maxTracksPerBatch || batchBytes >= SEGMENT_MAX_BYTES) {
                    break
                }
            }
            val inclusiveEnd = (end - 1).coerceAtLeast(start)
            batches += (start..inclusiveEnd)
            start = inclusiveEnd + 1
        }
        return batches
    }

    fun executeResumableExport(
        context: Context,
        destination: Uri,
        initialCheckpoint: NovaAcExportCheckpointStore.ActiveCheckpoint,
        resumedFromCrash: Boolean,
        overridePassphrase: String? = null,
        onProgress: (NovaAcExportManager.ExportProgress) -> Unit = {},
        shouldCancel: () -> Boolean = { false },
    ): Result<NovaAcExportManager.FullAudioArchiveResult> {
        var checkpoint = NovaAcExportCheckpointStore.validateAndNormalize(context, initialCheckpoint)
        val plan = checkpoint.toArchivePlan(overridePassphrase)
        val startedAt = checkpoint.startedAtMillis
        val recoveryId = checkpoint.recoveryId

        MrbeanNovaAcController.start(context, recoveryId, plan.collectionName)
        var lastProgress: NovaAcExportManager.ExportProgress? = null
        var lastSpeedSampleAt = System.currentTimeMillis()
        var lastSpeedSampleBytes = checkpoint.sourceBytesProcessed
        var bytesPerSecond = 0L
        var lastPublishAt = 0L
        var lastPublishedStage: NovaAcExportManager.ExportStage? = null

        fun publish(
            stage: NovaAcExportManager.ExportStage,
            index: Int = checkpoint.completedTrackCount,
            title: String = checkpoint.currentTrackTitle,
            currentBytes: Long = 0L,
            currentTotal: Long = 0L,
            sourceProcessed: Long = checkpoint.sourceBytesProcessed,
            archiveWritten: Long = checkpoint.archiveBytesWritten,
            included: Int = checkpoint.includedAudioTrackCount,
            skipped: Int = checkpoint.skippedAudioTrackCount,
            message: String = "",
            failureCode: String? = null,
            recovery: String? = recoveryId,
        ) {
            val now = System.currentTimeMillis()
            val stageChanged = stage != lastPublishedStage
            val isTerminalOrBoundary = stageChanged ||
                stage == NovaAcExportManager.ExportStage.COMPLETED ||
                stage == NovaAcExportManager.ExportStage.FAILED ||
                (currentTotal > 0L && currentBytes >= currentTotal)
            if (!isTerminalOrBoundary && (now - lastPublishAt) < 150L) {
                return
            }
            lastPublishAt = now
            lastPublishedStage = stage
            val elapsed = now - lastSpeedSampleAt
            if (elapsed >= 350L) {
                val delta = (sourceProcessed - lastSpeedSampleBytes).coerceAtLeast(0L)
                bytesPerSecond = if (elapsed > 0L) (delta * 1000L) / elapsed else 0L
                lastSpeedSampleAt = now
                lastSpeedSampleBytes = sourceProcessed
            }
            val eta = if (bytesPerSecond > 0L && plan.localAudioBytes > sourceProcessed) {
                ((plan.localAudioBytes - sourceProcessed) * 1000L) / bytesPerSecond
            } else 0L

            val progress = NovaAcExportManager.ExportProgress(
                stage = stage,
                currentTrackIndex = index,
                totalTrackCount = plan.songs.size,
                currentTrackTitle = title,
                currentTrackBytes = currentBytes,
                currentTrackTotalBytes = currentTotal,
                sourceBytesProcessed = sourceProcessed,
                sourceBytesPlanned = plan.localAudioBytes,
                archiveBytesWritten = archiveWritten,
                includedAudioTrackCount = included,
                skippedAudioTrackCount = skipped,
                startedAtMillis = startedAt,
                message = message,
                failureCode = failureCode,
                recoveryId = recovery,
                bytesPerSecond = bytesPerSecond,
                etaMillis = eta,
                activeWorkerCount = MrbeanNovaAcController.effectiveWorkerCount(context),
            )
            lastProgress = progress
            MrbeanNovaAcController.record(recoveryId, progress)
            onProgress(progress)
        }

        val ctrlSnap = MrbeanNovaAcController.snapshot(context)
        val resolvedWorkers = ParallelNovaAcPipeline.resolveThermalAwareWorkers(context, ctrlSnap.effectiveWorkerCount)
        val safeFrameBytes = MemoryGuard.recommendedFrameBytes(context, ctrlSnap.framePlaintextBytes)
        val safeArchiveBufferBytes = ctrlSnap.archiveBufferBytes.coerceIn(ARCHIVE_BUFFER_BYTES, 512 * 1024)
        val safeDeliveryBufferBytes = ctrlSnap.deliveryBufferBytes.coerceIn(64 * 1024, 512 * 1024)
        var peakBytesPerSecond = 0L

        return runCatching {
            require(plan.canExport) {
                "${plan.missingTrackCount} track(s) are not downloaded locally. Download all tracks or choose Include available local audio."
            }

            if (resumedFromCrash) {
                publish(
                    stage = NovaAcExportManager.ExportStage.BUILDING_STAGE,
                    index = checkpoint.completedTrackCount,
                    title = checkpoint.currentTrackTitle,
                    sourceProcessed = checkpoint.sourceBytesProcessed,
                    archiveWritten = checkpoint.archiveBytesWritten,
                    included = checkpoint.includedAudioTrackCount,
                    skipped = checkpoint.skippedAudioTrackCount,
                    message = "Restored interrupted export at track ${checkpoint.completedTrackCount}/${plan.songs.size}",
                )
            }

            // Fast path: crash happened AFTER the staged archive was already completely built & verified!
            if ((checkpoint.phase == NovaAcExportCheckpointStore.Phase.STAGED_COMPLETE ||
                    checkpoint.phase == NovaAcExportCheckpointStore.Phase.AWAITING_DESTINATION) &&
                checkpoint.stagedArchivePath.isNotBlank() &&
                File(checkpoint.stagedArchivePath).isFile
            ) {
                val stagedFile = File(checkpoint.stagedArchivePath)
                val inspectedHeader = NovaAcExportManager.inspectHeader(context, Uri.fromFile(stagedFile)).getOrThrow()
                val recovery = NovaAcExportManager.writeRecoveryRecord(
                    context = context,
                    id = recoveryId,
                    collectionName = plan.collectionName,
                    stagedFile = stagedFile,
                    archiveBytes = checkpoint.stagedArchiveBytes,
                    archiveSha256 = checkpoint.stagedArchiveSha256,
                    lastFailure = checkpoint.crashReason,
                )
                return@runCatching deliverStagedOrRequestDestination(
                    context = context,
                    destination = destination,
                    checkpoint = checkpoint,
                    plan = plan,
                    ctrlSnap = ctrlSnap,
                    resolvedWorkers = resolvedWorkers,
                    peakBytesPerSecond = peakBytesPerSecond,
                    startedAt = startedAt,
                    recovery = recovery,
                    header = inspectedHeader,
                    includedAudioTracks = plan.availableTrackCount,
                    skippedAudioTracks = if (plan.mode == NovaAcExportManager.AudioPayloadMode.INCLUDE_AVAILABLE_LOCAL_AUDIO) plan.missingTrackCount else 0,
                    sourceBytesCopied = plan.localAudioBytes,
                    publish = ::publish,
                    shouldCancel = shouldCancel,
                )
            }

            // Segmented encoding phase
            NovaAcExportManager.ensureStagingCapacity(context, plan)
            val segDir = NovaAcExportCheckpointStore.segmentStagingDir(context, checkpoint.jobId)
            val batches = computeBatchRanges(plan)
            val includeAudio = plan.mode != NovaAcExportManager.AudioPayloadMode.METADATA_ONLY
            val baseSkipped = if (plan.mode == NovaAcExportManager.AudioPayloadMode.INCLUDE_AVAILABLE_LOCAL_AUDIO) {
                plan.missingTrackCount
            } else 0

            val segmentKeyMaterial = NovaAcExportCheckpointStore.unwrapSegmentKey(checkpoint)
            try {
                var cumulativeSourceBytes = checkpoint.sourceBytesProcessed
                var cumulativeIncluded = checkpoint.includedAudioTrackCount
                var cumulativeSkipped = baseSkipped + checkpoint.segments.sumOf { it.skippedAudioCount }
                var cumulativeSegBytes = checkpoint.segments.sumOf { it.archiveBytes }
                val completedSegments = checkpoint.segments.toMutableList()

                for (batchIdx in completedSegments.size until batches.size) {
                    if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
                    MemoryGuard.awaitSafeMemoryWindow(context, shouldCancel)

                    val range = batches[batchIdx]
                    val startIdx = range.first
                    val endExclusive = range.last + 1
                    val segTmp = File(segDir, "seg_${batchIdx.toString().padStart(4, '0')}.tmp")
                    val segFinal = File(segDir, "seg_${batchIdx.toString().padStart(4, '0')}.novaac_seg")
                    segTmp.delete()
                    segFinal.delete()

                    val segNonce = ByteArray(ArchiveKeyProvider.NONCE_BYTES).also(SecureRandom()::nextBytes)
                    val segAad = "NVSEG1:$batchIdx:$startIdx:$endExclusive".encodeToByteArray()

                    var batchSourceBytes = 0L
                    var batchIncluded = 0
                    var batchSkipped = 0
                    val reusablePayloadBuffer = ByteArray(safeArchiveBufferBytes)

                    try {
                        FileOutputStream(segTmp, false).use { rawOut ->
                            val headerPrefixOut = DataOutputStream(rawOut)
                            headerPrefixOut.write(SEGMENT_MAGIC.encodeToByteArray())
                            headerPrefixOut.writeByte(segNonce.size)
                            headerPrefixOut.write(segNonce)
                            headerPrefixOut.writeInt(safeFrameBytes)
                            headerPrefixOut.flush()

                            ParallelNovaAcPipeline.ParallelFramedCipherOutputStream(
                                rawOutput = NovaAcExportManager.CloseShieldOutputStream(rawOut),
                                key = segmentKeyMaterial.secretKey,
                                baseNonce = segNonce,
                                aadHeader = segAad,
                                framePlaintextBytes = safeFrameBytes,
                                workerCount = resolvedWorkers,
                                memoryBudgetBytes = ParallelNovaAcPipeline.computeMemoryBudgetBytes(context),
                                context = context,
                                shouldCancel = shouldCancel,
                                shouldPause = { MemoryGuard.evaluateShouldPause(context) },
                            ).use { cipherOut ->
                                val gzipOut: OutputStream = if (ctrlSnap.zeroDeflateAudio) {
                                    StoredBlockGzipOutputStream(cipherOut)
                                } else {
                                    GZIPOutputStream(cipherOut, safeArchiveBufferBytes)
                                }
                                gzipOut.use { gz ->
                                    DataOutputStream(java.io.BufferedOutputStream(gz, ARCHIVE_BUFFER_BYTES)).use { dataOut ->
                                        if (batchIdx == 0) {
                                            dataOut.writeByte(NovaAcExportManager.OP_META_NAME.toInt())
                                            dataOut.writeUTF(plan.collectionName)
                                            dataOut.writeByte(NovaAcExportManager.OP_META_SOURCE.toInt())
                                            dataOut.writeUTF(plan.sourceType)
                                            dataOut.writeByte(NovaAcExportManager.OP_META_TIMESTAMP.toInt())
                                            dataOut.writeUTF(checkpoint.createdAt)
                                        }
                                        for (idx in range) {
                                            if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
                                            MemoryGuard.awaitSafeMemoryWindow(context, shouldCancel)
                                            val song = plan.songs[idx]
                                            val cov = plan.coverage[idx]
                                            val outcome = NovaAcExportManager.writeStreamingTrack(
                                                context = context,
                                                out = dataOut,
                                                song = song,
                                                localPath = if (includeAudio) cov.path else null,
                                                expectedBytes = if (includeAudio && cov.available) cov.bytes else 0L,
                                                requireAudio = includeAudio && cov.available,
                                                trackIndex = idx + 1,
                                                totalTrackCount = plan.songs.size,
                                                sourceBytesAlreadyCopied = cumulativeSourceBytes + batchSourceBytes,
                                                archiveBytesWritten = { cumulativeSegBytes + segTmp.length() },
                                                publish = { stage, tIdx, tTitle, curB, curT, srcP, archW, _, _, msg ->
                                                    val incNow = cumulativeIncluded + batchIncluded
                                                    val skipNow = cumulativeSkipped + batchSkipped
                                                    publish(stage, tIdx, tTitle, curB, curT, srcP, archW, incNow, skipNow, msg)
                                                    peakBytesPerSecond = maxOf(peakBytesPerSecond, bytesPerSecond)
                                                },
                                                shouldCancel = shouldCancel,
                                                reusableBuffer = reusablePayloadBuffer,
                                                singlePassStreaming = true,
                                            )
                                            batchSourceBytes += outcome.sourceBytesCopied
                                            if (outcome.includedPayload) batchIncluded++
                                            if (outcome.skippedPayload) batchSkipped++
                                        }
                                        if (batchIdx == batches.lastIndex) {
                                            dataOut.writeByte(NovaAcExportManager.OP_ARCHIVE_END.toInt())
                                        }
                                        dataOut.flush()
                                    }
                                }
                            }
                            rawOut.flush()
                            runCatching { rawOut.fd.sync() }
                        }
                        if (!segTmp.renameTo(segFinal)) {
                            throw NovaAcExportManager.NovaAcExportException(
                                NovaAcExportManager.ExportFailureCode.STAGING_WRITE_FAILED,
                                "Unable to finalize checkpoint segment #$batchIdx",
                            )
                        }
                    } catch (err: Throwable) {
                        segTmp.delete()
                        throw err
                    }

                    val segBytes = segFinal.length()
                    val segSha = NovaAcExportManager.sha256Of(segFinal)
                    cumulativeSourceBytes += batchSourceBytes
                    cumulativeIncluded += batchIncluded
                    cumulativeSkipped += batchSkipped
                    cumulativeSegBytes += segBytes

                    val committedSeg = NovaAcExportCheckpointStore.CompletedSegment(
                        index = batchIdx,
                        startTrackZeroIdx = startIdx,
                        endTrackExclusive = endExclusive,
                        filePath = segFinal.absolutePath,
                        archiveBytes = segBytes,
                        sha256 = segSha,
                        sourceBytes = batchSourceBytes,
                        includedAudioCount = batchIncluded,
                        skippedAudioCount = batchSkipped,
                    )
                    completedSegments += committedSeg
                    val lastTitleInBatch = plan.songs[range.last].title
                    checkpoint = checkpoint.copy(
                        phase = NovaAcExportCheckpointStore.Phase.IN_PROGRESS,
                        completedTrackCount = endExclusive,
                        currentTrackTitle = lastTitleInBatch,
                        sourceBytesProcessed = cumulativeSourceBytes,
                        archiveBytesWritten = cumulativeSegBytes,
                        includedAudioTrackCount = cumulativeIncluded,
                        skippedAudioTrackCount = cumulativeSkipped,
                        segments = completedSegments.toList(),
                        crashedFlag = false,
                        crashReason = "",
                        resumeAttempts = 0,
                    )
                    NovaAcExportCheckpointStore.saveCheckpoint(context, checkpoint)
                }

                // All track segments complete -> finalize into single framed v8 `.novaac` container.
                val finalFrameNonce = ByteArray(ArchiveKeyProvider.NONCE_BYTES).also(SecureRandom()::nextBytes)
                var finalArchiveSha256 = ""
                var finalCounters = NovaAcExportManager.StreamingCounters(0L, 0L, 0, 0)
                var finalHeader: NovaAcExportManager.Header? = null

                NovaAcExportCheckpointStore.resolveFinalArchiveKey(
                    checkpoint = checkpoint,
                    overridePassphrase = overridePassphrase,
                    legacyKeystoreDirect = ctrlSnap.legacyKeystoreDirect,
                ).use { finalKeyMaterial ->
                    val resolvedFinalHeader = NovaAcExportManager.Header(
                        formatVersion = NovaAcExportManager.FORMAT_VERSION,
                        appVersion = NovaAcExportManager.appVersion(context),
                        createdAt = checkpoint.createdAt,
                        collectionName = plan.collectionName,
                        sourceType = plan.sourceType,
                        trackCount = plan.songs.size,
                        payloadBytes = -1L,
                        includesAudioPayload = includeAudio,
                        requestedAudioMode = plan.mode.name,
                        includedAudioTrackCount = plan.availableTrackCount,
                        missingAudioTrackCount = plan.missingTrackCount,
                        localAudioBytes = plan.localAudioBytes,
                        securityMode = finalKeyMaterial.securityMode,
                        kdfSaltBase64 = finalKeyMaterial.kdfSaltBase64,
                        kdfIterations = finalKeyMaterial.kdfIterations,
                        protocol = NovaAcExportManager.FRAMED_PROTOCOL,
                        framePlaintextBytes = safeFrameBytes,
                        keyWrap = finalKeyMaterial.keyWrap,
                        wrappedKeyBase64 = finalKeyMaterial.wrappedKeyBase64,
                        wrapIvBase64 = finalKeyMaterial.wrapIvBase64,
                    )
                    finalHeader = resolvedFinalHeader

                    val preferDirectMode = when (ctrlSnap.deliveryMode) {
                        MrbeanNovaAcController.DeliveryMode.DIRECT -> !ctrlSnap.keepRecoveryCopies
                        MrbeanNovaAcController.DeliveryMode.STAGED -> false
                        MrbeanNovaAcController.DeliveryMode.AUTO ->
                            ctrlSnap.directStreamToDestination && !ctrlSnap.keepRecoveryCopies
                    }

                    // Attempt direct streaming when configured AND destination is still writable.
                    // If SAF URI permission expired after crash, gracefully stage & request save location.
                    var directSucceeded = false
                    var directResult: NovaAcExportManager.FullAudioArchiveResult? = null
                    if (preferDirectMode) {
                        val canTryDirect = tryWriteDirectDestination(
                            context = context,
                            destination = destination,
                            bufferBytes = safeDeliveryBufferBytes,
                            header = resolvedFinalHeader,
                            finalKey = finalKeyMaterial.secretKey,
                            finalNonce = finalFrameNonce,
                            segmentKey = segmentKeyMaterial.secretKey,
                            segments = completedSegments,
                            framePlaintextBytes = safeFrameBytes,
                            workers = resolvedWorkers,
                            plan = plan,
                            ctrlSnap = ctrlSnap,
                            cumulativeSourceBytes = cumulativeSourceBytes,
                            cumulativeIncluded = cumulativeIncluded,
                            cumulativeSkipped = cumulativeSkipped,
                            startedAt = startedAt,
                            recoveryId = recoveryId,
                            peakBytesPerSecond = peakBytesPerSecond,
                            publish = ::publish,
                            shouldCancel = shouldCancel,
                        )
                        if (canTryDirect != null) {
                            directSucceeded = true
                            directResult = canTryDirect
                        }
                    }

                    if (directSucceeded && directResult != null) {
                        NovaAcExportCheckpointStore.clearCheckpoint(context, deleteSegments = true)
                        return@runCatching directResult
                    }

                    // Build complete private staged `.novaac` archive from segments
                    val stagingRoot = NovaAcExportManager.stagingRoot(context)
                    val partialFile = File(stagingRoot, "$recoveryId.partial").apply { delete() }
                    val completeFile = File(stagingRoot, "$recoveryId.${NovaAcExportManager.FILE_EXTENSION}").apply { delete() }
                    val digest = MessageDigest.getInstance("SHA-256")
                    val assembledArchiveBytes: Long
                    try {
                        FileOutputStream(partialFile, false).use { fos ->
                            val tee = NovaAcExportManager.TeeDigestOutputStream(fos, digest)
                            val counters = assembleFinalContainerFromSegments(
                                rawOutput = NovaAcExportManager.CloseShieldOutputStream(tee),
                                header = resolvedFinalHeader,
                                finalKey = finalKeyMaterial.secretKey,
                                finalBaseNonce = finalFrameNonce,
                                segmentKey = segmentKeyMaterial.secretKey,
                                segments = completedSegments,
                                framePlaintextBytes = safeFrameBytes,
                                workers = resolvedWorkers,
                                totalTracks = plan.songs.size,
                                cumulativeSourceBytes = cumulativeSourceBytes,
                                cumulativeIncluded = cumulativeIncluded,
                                cumulativeSkipped = cumulativeSkipped,
                                context = context,
                                shouldCancel = shouldCancel,
                                onStageProgress = { writtenNow ->
                                    publish(
                                        stage = NovaAcExportManager.ExportStage.BUILDING_STAGE,
                                        index = plan.songs.size,
                                        title = "Finalizing archive frames",
                                        sourceProcessed = cumulativeSourceBytes,
                                        archiveWritten = writtenNow,
                                        included = cumulativeIncluded,
                                        skipped = cumulativeSkipped,
                                        message = "Finalizing encrypted NovaAc container…",
                                    )
                                },
                            )
                            fos.flush()
                            runCatching { fos.fd.sync() }
                            assembledArchiveBytes = counters
                        }
                        if (assembledArchiveBytes <= 0L || partialFile.length() != assembledArchiveBytes) {
                            throw NovaAcExportManager.NovaAcExportException(
                                NovaAcExportManager.ExportFailureCode.STAGING_WRITE_FAILED,
                                "Finalized staged archive byte count mismatch",
                            )
                        }
                        if (!partialFile.renameTo(completeFile)) {
                            throw NovaAcExportManager.NovaAcExportException(
                                NovaAcExportManager.ExportFailureCode.STAGING_WRITE_FAILED,
                                "Unable to rename finalized staged archive",
                            )
                        }
                    } catch (err: Throwable) {
                        partialFile.delete()
                        completeFile.delete()
                        throw err
                    }

                    finalArchiveSha256 = digest.digest().joinToString("") { "%02x".format(it) }
                    finalCounters = NovaAcExportManager.StreamingCounters(
                        archiveBytesWritten = assembledArchiveBytes,
                        sourceBytesCopied = cumulativeSourceBytes,
                        includedAudioTrackCount = cumulativeIncluded,
                        skippedAudioTrackCount = cumulativeSkipped,
                    )

                    val validationError = ExportVerifier.validateWrittenMetrics(
                        plan = plan,
                        archiveBytes = assembledArchiveBytes,
                        sourceBytesCopied = cumulativeSourceBytes,
                        includedAudioTracks = cumulativeIncluded,
                    )
                    if (validationError != null) {
                        completeFile.delete()
                        throw NovaAcExportManager.NovaAcExportException(
                            NovaAcExportManager.ExportFailureCode.STAGING_WRITE_FAILED,
                            validationError,
                        )
                    }

                    if (!ctrlSnap.skipPostReadbackVerify) {
                        publish(
                            stage = NovaAcExportManager.ExportStage.VERIFYING_STAGE,
                            index = plan.songs.size,
                            sourceProcessed = cumulativeSourceBytes,
                            archiveWritten = assembledArchiveBytes,
                            included = cumulativeIncluded,
                            skipped = cumulativeSkipped,
                            message = "Authenticating archive frames",
                        )
                        NovaAcExportManager.verifyFramedStageArchive(
                            context = context,
                            stagedFile = completeFile,
                            plan = plan,
                            preResolvedKeyMaterial = finalKeyMaterial,
                        )
                    }

                    // Staged archive is 100% built & verified! Save STAGED_COMPLETE checkpoint and purge segment files.
                    checkpoint = checkpoint.copy(
                        phase = NovaAcExportCheckpointStore.Phase.STAGED_COMPLETE,
                        stagedArchivePath = completeFile.absolutePath,
                        stagedArchiveBytes = assembledArchiveBytes,
                        stagedArchiveSha256 = finalArchiveSha256,
                        completedTrackCount = plan.songs.size,
                        sourceBytesProcessed = cumulativeSourceBytes,
                        archiveBytesWritten = assembledArchiveBytes,
                        includedAudioTrackCount = cumulativeIncluded,
                        skippedAudioTrackCount = cumulativeSkipped,
                    )
                    NovaAcExportCheckpointStore.saveCheckpoint(context, checkpoint)
                    runCatching { NovaAcExportCheckpointStore.segmentStagingDir(context, checkpoint.jobId).deleteRecursively() }
                }

                val stagedFile = File(checkpoint.stagedArchivePath)
                val recovery = NovaAcExportManager.writeRecoveryRecord(
                    context = context,
                    id = recoveryId,
                    collectionName = plan.collectionName,
                    stagedFile = stagedFile,
                    archiveBytes = finalCounters.archiveBytesWritten,
                    archiveSha256 = finalArchiveSha256,
                    lastFailure = "",
                )

                deliverStagedOrRequestDestination(
                    context = context,
                    destination = destination,
                    checkpoint = checkpoint,
                    plan = plan,
                    ctrlSnap = ctrlSnap,
                    resolvedWorkers = resolvedWorkers,
                    peakBytesPerSecond = peakBytesPerSecond,
                    startedAt = startedAt,
                    recovery = recovery,
                    header = requireNotNull(finalHeader) { "Missing finalized NovaAc header" },
                    includedAudioTracks = finalCounters.includedAudioTrackCount,
                    skippedAudioTracks = finalCounters.skippedAudioTrackCount,
                    sourceBytesCopied = finalCounters.sourceBytesCopied,
                    publish = ::publish,
                    shouldCancel = shouldCancel,
                )
            } finally {
                segmentKeyMaterial.zeroize()
            }
        }.onFailure { error ->
            if (error is NovaAcDestinationPermissionRequiredException) {
                return@onFailure
            }
            NovaAcExportManager.cleanupEmptyOrFailedDestination(context, destination)
            val isCancel = error is CancellationException ||
                (error as? NovaAcExportManager.NovaAcExportException)?.code == NovaAcExportManager.ExportFailureCode.CANCELLED
            val code = (error as? NovaAcExportManager.NovaAcExportException)?.code ?: when {
                isCancel -> NovaAcExportManager.ExportFailureCode.CANCELLED
                else -> NovaAcExportManager.ExportFailureCode.UNKNOWN
            }
            if (isCancel || code == NovaAcExportManager.ExportFailureCode.SOURCE_CHANGED ||
                code == NovaAcExportManager.ExportFailureCode.STAGING_STORAGE_INSUFFICIENT
            ) {
                // Deliberate user cancellation or invalid source/storage -> clear active checkpoint cleanly.
                NovaAcExportCheckpointStore.clearCheckpoint(context, deleteSegments = true)
            } else {
                NovaAcExportCheckpointStore.markCrashedSync(
                    context,
                    error.message ?: error.javaClass.simpleName,
                )
            }

            val previous = lastProgress
            val durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
            AppDiagnostics.error("NovaAc", "Resumable archive export stopped [${code.name}]", error)
            publish(
                stage = NovaAcExportManager.ExportStage.FAILED,
                index = previous?.currentTrackIndex ?: checkpoint.completedTrackCount,
                title = previous?.currentTrackTitle ?: checkpoint.currentTrackTitle,
                currentBytes = previous?.currentTrackBytes ?: 0L,
                currentTotal = previous?.currentTrackTotalBytes ?: 0L,
                sourceProcessed = previous?.sourceBytesProcessed ?: checkpoint.sourceBytesProcessed,
                archiveWritten = previous?.archiveBytesWritten ?: checkpoint.archiveBytesWritten,
                included = previous?.includedAudioTrackCount ?: checkpoint.includedAudioTrackCount,
                skipped = previous?.skippedAudioTrackCount ?: checkpoint.skippedAudioTrackCount,
                message = error.message ?: "Archive export failed",
                failureCode = code.name,
                recovery = recoveryId,
            )
            MrbeanNovaAcController.finish(context, recoveryId, error.message ?: "NovaAc archive failed", code.name)
        }
    }

    private fun tryWriteDirectDestination(
        context: Context,
        destination: Uri,
        bufferBytes: Int,
        header: NovaAcExportManager.Header,
        finalKey: javax.crypto.SecretKey,
        finalNonce: ByteArray,
        segmentKey: javax.crypto.SecretKey,
        segments: List<NovaAcExportCheckpointStore.CompletedSegment>,
        framePlaintextBytes: Int,
        workers: Int,
        plan: NovaAcExportManager.FullAudioArchivePlan,
        ctrlSnap: MrbeanNovaAcController.Snapshot,
        cumulativeSourceBytes: Long,
        cumulativeIncluded: Int,
        cumulativeSkipped: Int,
        startedAt: Long,
        recoveryId: String,
        peakBytesPerSecond: Long,
        publish: (
            NovaAcExportManager.ExportStage,
            Int,
            String,
            Long,
            Long,
            Long,
            Long,
            Int,
            Int,
            String,
            String?,
            String?,
        ) -> Unit,
        shouldCancel: () -> Boolean,
    ): NovaAcExportManager.FullAudioArchiveResult? {
        val digest = MessageDigest.getInstance("SHA-256")
        val writtenBytes: Long
        try {
            writtenBytes = NovaAcExportManager.withDestinationOutput(context, destination, bufferBytes) { rawDest ->
                val tee = NovaAcExportManager.TeeDigestOutputStream(rawDest, digest)
                assembleFinalContainerFromSegments(
                    rawOutput = NovaAcExportManager.CloseShieldOutputStream(tee),
                    header = header,
                    finalKey = finalKey,
                    finalBaseNonce = finalNonce,
                    segmentKey = segmentKey,
                    segments = segments,
                    framePlaintextBytes = framePlaintextBytes,
                    workers = workers,
                    totalTracks = plan.songs.size,
                    cumulativeSourceBytes = cumulativeSourceBytes,
                    cumulativeIncluded = cumulativeIncluded,
                    cumulativeSkipped = cumulativeSkipped,
                    context = context,
                    shouldCancel = shouldCancel,
                    onStageProgress = { archWritten ->
                        publish(
                            NovaAcExportManager.ExportStage.DELIVERING_DESTINATION,
                            plan.songs.size,
                            "Streaming archive to destination",
                            archWritten,
                            plan.estimatedArchiveBytes,
                            cumulativeSourceBytes,
                            archWritten,
                            cumulativeIncluded,
                            cumulativeSkipped,
                            "Finalizing NovaAc destination stream",
                            null,
                            recoveryId,
                        )
                    },
                )
            }
        } catch (err: SecurityException) {
            AppDiagnostics.warning("NovaAcRecovery", "Destination URI permission lost after restart; falling back to staged recovery (${err.message})")
            NovaAcExportManager.cleanupEmptyOrFailedDestination(context, destination)
            return null
        } catch (err: NovaAcExportManager.NovaAcExportException) {
            if (err.code == NovaAcExportManager.ExportFailureCode.DESTINATION_OPEN_FAILED && err.cause is SecurityException) {
                NovaAcExportManager.cleanupEmptyOrFailedDestination(context, destination)
                return null
            }
            throw err
        }

        val directDigest = digest.digest().joinToString("") { "%02x".format(it) }
        val readback = if (ctrlSnap.skipPostReadbackVerify) {
            null
        } else {
            publish(
                NovaAcExportManager.ExportStage.VERIFYING_DESTINATION,
                plan.songs.size,
                "",
                0L,
                0L,
                cumulativeSourceBytes,
                writtenBytes,
                cumulativeIncluded,
                cumulativeSkipped,
                "Verifying delivered archive",
                null,
                null,
            )
            runCatching {
                context.contentResolver.openInputStream(destination)?.use { input ->
                    ExportVerifier.computeStreamSha256(input, shouldCancel)
                }
            }.getOrNull()
        }
        val validationError = ExportVerifier.validateWrittenMetrics(
            plan = plan,
            archiveBytes = writtenBytes,
            sourceBytesCopied = cumulativeSourceBytes,
            includedAudioTracks = cumulativeIncluded,
            expectedOutputSha256 = directDigest,
            actualReadbackSha256 = readback,
        )
        if (validationError != null) {
            NovaAcExportManager.cleanupEmptyOrFailedDestination(context, destination)
            val code = if (readback != null && !readback.equals(directDigest, ignoreCase = true)) {
                NovaAcExportManager.ExportFailureCode.DESTINATION_VERIFICATION_FAILED
            } else {
                NovaAcExportManager.ExportFailureCode.DESTINATION_WRITE_INTERRUPTED
            }
            throw NovaAcExportManager.NovaAcExportException(code, validationError)
        }
        val verified = if (ctrlSnap.skipPostReadbackVerify) {
            NovaAcExportManager.verifyDestinationNonEmpty(context, destination)
        } else {
            readback != null || NovaAcExportManager.verifyDestinationNonEmpty(context, destination)
        }
        val durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
        val avgBps = (writtenBytes * 1000L) / durationMs
        publish(
            NovaAcExportManager.ExportStage.COMPLETED,
            plan.songs.size,
            "",
            0L,
            0L,
            cumulativeSourceBytes,
            writtenBytes,
            cumulativeIncluded,
            cumulativeSkipped,
            if (verified) "Direct-streamed & verified (${NovaAcExportManager.formatBytes(writtenBytes)})"
            else "Direct-streamed (${NovaAcExportManager.formatBytes(writtenBytes)})",
            null,
            null,
        )
        MrbeanNovaAcController.finish(context, recoveryId, "NovaAc direct archive completed")
        NovaAcExportHistoryStore.record(
            context,
            NovaAcExportHistoryStore.ExportHistoryEntry(
                id = recoveryId,
                collectionName = plan.collectionName,
                sourceType = plan.sourceType,
                fileName = plan.fileName,
                destinationUri = destination.toString(),
                trackCount = plan.songs.size,
                includedAudioTracks = cumulativeIncluded,
                skippedAudioTracks = cumulativeSkipped,
                archiveBytes = writtenBytes,
                durationMillis = durationMs,
                avgBytesPerSecond = avgBps,
                peakBytesPerSecond = maxOf(peakBytesPerSecond, avgBps),
                workerCount = workers,
                securityMode = header.securityMode,
                keyWrap = header.keyWrap,
                profile = ctrlSnap.profile.name,
                deliveryMode = "DIRECT",
                status = "COMPLETED",
                archiveSha256 = directDigest,
            ),
        )
        return NovaAcExportManager.FullAudioArchiveResult(
            trackCount = plan.songs.size,
            includedAudioTrackCount = cumulativeIncluded,
            skippedAudioTrackCount = cumulativeSkipped,
            archiveBytes = writtenBytes,
            estimatedArchiveBytes = plan.estimatedArchiveBytes,
            durationMillis = durationMs,
            header = header,
            archiveSha256 = directDigest,
            stagedArchiveBytes = writtenBytes,
            deliveryVerified = verified,
            recoveryId = null,
        )
    }

    private fun deliverStagedOrRequestDestination(
        context: Context,
        destination: Uri,
        checkpoint: NovaAcExportCheckpointStore.ActiveCheckpoint,
        plan: NovaAcExportManager.FullAudioArchivePlan,
        ctrlSnap: MrbeanNovaAcController.Snapshot,
        resolvedWorkers: Int,
        peakBytesPerSecond: Long,
        startedAt: Long,
        recovery: NovaAcExportManager.RecoverableArchive,
        header: NovaAcExportManager.Header,
        includedAudioTracks: Int,
        skippedAudioTracks: Int,
        sourceBytesCopied: Long,
        publish: (
            NovaAcExportManager.ExportStage,
            Int,
            String,
            Long,
            Long,
            Long,
            Long,
            Int,
            Int,
            String,
            String?,
            String?,
        ) -> Unit,
        shouldCancel: () -> Boolean,
    ): NovaAcExportManager.FullAudioArchiveResult {
        if (destination == Uri.EMPTY || destination.toString().isBlank()) {
            markAwaitingDestination(
                context,
                checkpoint,
                recovery,
                includedAudioTracks,
                plan.songs.size,
                sourceBytesCopied,
                SecurityException("Destination URI missing after restart"),
            )
        }
        publish(
            NovaAcExportManager.ExportStage.DELIVERING_DESTINATION,
            plan.songs.size,
            "Delivering verified archive",
            0L,
            recovery.archiveBytes,
            sourceBytesCopied,
            0L,
            includedAudioTracks,
            skippedAudioTracks,
            "Delivering verified archive to selected destination",
            null,
            recovery.id,
        )
        val delivery = try {
            NovaAcExportManager.deliverStageArchive(
                context = context,
                destination = destination,
                stage = recovery,
                skipReadbackDigest = ctrlSnap.skipPostReadbackVerify,
                publish = publish,
                shouldCancel = shouldCancel,
            )
        } catch (sec: SecurityException) {
            markAwaitingDestination(context, checkpoint, recovery, includedAudioTracks, plan.songs.size, sourceBytesCopied, sec)
        } catch (err: NovaAcExportManager.NovaAcExportException) {
            if (err.code == NovaAcExportManager.ExportFailureCode.DESTINATION_OPEN_FAILED ||
                err.cause is SecurityException
            ) {
                markAwaitingDestination(context, checkpoint, recovery, includedAudioTracks, plan.songs.size, sourceBytesCopied, err)
            } else {
                throw err
            }
        }

        val retainRecovery = ctrlSnap.keepRecoveryCopies
        if (delivery.verified && !retainRecovery) {
            recovery.stagedFile.delete()
            NovaAcExportManager.recoveryManifestFile(context, recovery.id).delete()
        }
        NovaAcExportCheckpointStore.clearCheckpoint(context, deleteSegments = true)

        val durationMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
        val avgBps = (delivery.bytesCopied * 1000L) / durationMs
        publish(
            NovaAcExportManager.ExportStage.COMPLETED,
            plan.songs.size,
            "",
            0L,
            0L,
            sourceBytesCopied,
            delivery.bytesCopied,
            includedAudioTracks,
            skippedAudioTracks,
            if (delivery.verified) "Archive delivered and verified" else "Archive delivered; recovery copy retained",
            null,
            if (delivery.verified && !retainRecovery) null else recovery.id,
        )
        MrbeanNovaAcController.finish(context, recovery.id, "NovaAc archive completed")
        NovaAcExportHistoryStore.record(
            context,
            NovaAcExportHistoryStore.ExportHistoryEntry(
                id = recovery.id,
                collectionName = plan.collectionName,
                sourceType = plan.sourceType,
                fileName = plan.fileName,
                destinationUri = destination.toString(),
                trackCount = plan.songs.size,
                includedAudioTracks = includedAudioTracks,
                skippedAudioTracks = skippedAudioTracks,
                archiveBytes = delivery.bytesCopied,
                durationMillis = durationMs,
                avgBytesPerSecond = avgBps,
                peakBytesPerSecond = maxOf(peakBytesPerSecond, avgBps),
                workerCount = resolvedWorkers,
                securityMode = header.securityMode,
                keyWrap = header.keyWrap,
                profile = ctrlSnap.profile.name,
                deliveryMode = "STAGED",
                status = "COMPLETED",
                archiveSha256 = recovery.archiveSha256,
            ),
        )
        return NovaAcExportManager.FullAudioArchiveResult(
            trackCount = plan.songs.size,
            includedAudioTrackCount = includedAudioTracks,
            skippedAudioTrackCount = skippedAudioTracks,
            archiveBytes = delivery.bytesCopied,
            estimatedArchiveBytes = plan.estimatedArchiveBytes,
            durationMillis = durationMs,
            header = header,
            archiveSha256 = recovery.archiveSha256,
            stagedArchiveBytes = recovery.archiveBytes,
            deliveryVerified = delivery.verified,
            recoveryId = if (delivery.verified && !retainRecovery) null else recovery.id,
        )
    }

    private fun markAwaitingDestination(
        context: Context,
        checkpoint: NovaAcExportCheckpointStore.ActiveCheckpoint,
        recovery: NovaAcExportManager.RecoverableArchive,
        includedAudioTracks: Int,
        totalTrackCount: Int,
        sourceBytesCopied: Long,
        cause: Throwable,
    ): Nothing {
        NovaAcExportCheckpointStore.saveCheckpoint(
            context,
            checkpoint.copy(
                phase = NovaAcExportCheckpointStore.Phase.AWAITING_DESTINATION,
                stagedArchivePath = recovery.stagedFile.absolutePath,
                stagedArchiveBytes = recovery.archiveBytes,
                stagedArchiveSha256 = recovery.archiveSha256,
            ),
        )
        throw NovaAcDestinationPermissionRequiredException(
            recovery = recovery,
            includedAudioTrackCount = includedAudioTracks,
            totalTrackCount = totalTrackCount,
            sourceBytesProcessed = sourceBytesCopied,
            message = "Resumed archive is complete (${NovaAcExportManager.formatBytes(recovery.archiveBytes)}). Choose a save location to finish.",
            cause = cause,
        )
    }

    private fun assembleFinalContainerFromSegments(
        rawOutput: OutputStream,
        header: NovaAcExportManager.Header,
        finalKey: javax.crypto.SecretKey,
        finalBaseNonce: ByteArray,
        segmentKey: javax.crypto.SecretKey,
        segments: List<NovaAcExportCheckpointStore.CompletedSegment>,
        framePlaintextBytes: Int,
        workers: Int,
        totalTracks: Int,
        cumulativeSourceBytes: Long,
        cumulativeIncluded: Int,
        cumulativeSkipped: Int,
        context: Context,
        shouldCancel: () -> Boolean,
        onStageProgress: (Long) -> Unit,
    ): Long {
        val countingOutput = NovaAcExportManager.CountingOutputStream(rawOutput)
        val headerBytes = header.toMetaString().encodeToByteArray()
        DataOutputStream(countingOutput).apply {
            write(NovaAcExportManager.MAGIC.encodeToByteArray())
            writeInt(headerBytes.size)
            write(headerBytes)
            writeByte(finalBaseNonce.size)
            write(finalBaseNonce)
            flush()
        }

        ParallelNovaAcPipeline.ParallelFramedCipherOutputStream(
            rawOutput = countingOutput,
            key = finalKey,
            baseNonce = finalBaseNonce,
            aadHeader = headerBytes,
            framePlaintextBytes = framePlaintextBytes,
            workerCount = workers,
            memoryBudgetBytes = ParallelNovaAcPipeline.computeMemoryBudgetBytes(context),
            context = context,
            shouldCancel = shouldCancel,
            shouldPause = { MemoryGuard.evaluateShouldPause(context) },
        ).use { finalCipherOut ->
            for (seg in segments) {
                if (shouldCancel()) throw CancellationException("NovaAc export cancelled")
                val segFile = File(seg.filePath)
                if (!segFile.isFile || segFile.length() != seg.archiveBytes) {
                    throw NovaAcExportManager.NovaAcExportException(
                        NovaAcExportManager.ExportFailureCode.STAGING_WRITE_FAILED,
                        "Missing or modified checkpoint segment #${seg.index}",
                    )
                }
                DataInputStream(BufferedInputStream(FileInputStream(segFile), ARCHIVE_BUFFER_BYTES)).use { segIn ->
                    val magic = ByteArray(SEGMENT_MAGIC.length)
                    segIn.readFully(magic)
                    require(magic.decodeToString() == SEGMENT_MAGIC) {
                        "Invalid NovaAc checkpoint segment header at #${seg.index}"
                    }
                    val nLen = segIn.readUnsignedByte()
                    require(nLen == ArchiveKeyProvider.NONCE_BYTES) {
                        "Invalid checkpoint segment nonce at #${seg.index}"
                    }
                    val segNonce = ByteArray(nLen)
                    segIn.readFully(segNonce)
                    val segMaxFrame = segIn.readInt().coerceIn(
                        ParallelNovaAcPipeline.MIN_FRAME_BYTES,
                        ParallelNovaAcPipeline.MAX_FRAME_BYTES,
                    )
                    val segAad = "NVSEG1:${seg.index}:${seg.startTrackZeroIdx}:${seg.endTrackExclusive}".encodeToByteArray()
                    ParallelNovaAcPipeline.parallelReadFramedStream(
                        input = segIn,
                        key = segmentKey,
                        baseNonce = segNonce,
                        aadHeader = segAad,
                        maxFrameBytes = segMaxFrame,
                        workerCount = workers,
                        memoryBudgetBytes = ParallelNovaAcPipeline.computeMemoryBudgetBytes(context),
                        shouldCancel = shouldCancel,
                    ) { buffer, length, _ ->
                        if (length > 0) {
                            finalCipherOut.write(buffer, 0, length)
                            onStageProgress(countingOutput.bytesWritten)
                        }
                    }
                }
            }
        }
        onStageProgress(countingOutput.bytesWritten)
        return countingOutput.bytesWritten
    }
}
