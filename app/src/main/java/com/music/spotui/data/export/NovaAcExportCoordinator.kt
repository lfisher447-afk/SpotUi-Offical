package com.music.spotui.data.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.music.spotui.util.AppDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import java.io.File
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide coordinator for long-running background `.novaac` archive exports.
 *
 * Bridges Compose screens (`DownloadsScreen`, `PlaylistScreen`, `AlbumScreen`,
 * `LikedSongsScreen`, `SettingsNovaAcTurboSection`) with `NovaAcExportService`
 * and [NovaAcExportCheckpointStore] so exports continue safely under screen lock,
 * navigation changes, or unexpected process crashes/OOMs.
 */
object NovaAcExportCoordinator {

    data class ExportUiState(
        val jobId: String? = null,
        val collectionName: String = "",
        val sourceType: String = "",
        val isRunning: Boolean = false,
        val cancelRequested: Boolean = false,
        val resumedFromCrash: Boolean = false,
        val crashNoticeMessage: String? = null,
        val awaitingDestination: Boolean = false,
        val awaitingDestinationRecoveryId: String? = null,
        val awaitingDestinationFileName: String = "",
        val awaitingDestinationBytes: Long = 0L,
        val crashLoopPaused: Boolean = false,
        val progress: NovaAcExportManager.ExportProgress? = null,
        val completedArchive: NovaAcExportManager.FullAudioArchiveResult? = null,
        val failedProgress: NovaAcExportManager.ExportProgress? = null,
    )

    private data class PendingExportJob(
        val jobId: String,
        val destination: Uri,
        val plan: NovaAcExportManager.FullAudioArchivePlan,
        val checkpoint: NovaAcExportCheckpointStore.ActiveCheckpoint? = null,
        val resumedFromCrash: Boolean = false,
    )

    private val stateLock = Any()
    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelRequestedFlag = AtomicBoolean(false)

    @Volatile
    private var pendingJob: PendingExportJob? = null

    @Volatile
    private var activeExecutionJob: Job? = null

    @Volatile
    private var lastAppContext: Context? = null

    private val _state = MutableStateFlow(ExportUiState())
    val state: StateFlow<ExportUiState> = _state.asStateFlow()

    /**
     * Enqueues a background archive export if no export is currently active.
     *
     * Returns the newly assigned job ID, or `null` when an export is already running.
     */
    fun enqueueExport(
        context: Context,
        destination: Uri,
        plan: NovaAcExportManager.FullAudioArchivePlan,
        autoStartService: Boolean = true,
    ): String? {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                destination,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val job = synchronized(stateLock) {
            if (_state.value.isRunning || pendingJob != null || activeExecutionJob?.isActive == true) {
                return null
            }
            val newJobId = "novaac_${UUID.randomUUID().toString().replace("-", "").take(10)}"
            cancelRequestedFlag.set(false)
            val created = PendingExportJob(
                jobId = newJobId,
                destination = destination,
                plan = plan,
                checkpoint = null,
                resumedFromCrash = false,
            )
            pendingJob = created
            _state.value = ExportUiState(
                jobId = newJobId,
                collectionName = plan.collectionName,
                sourceType = plan.sourceType,
                isRunning = true,
                cancelRequested = false,
                resumedFromCrash = false,
            )
            created
        }

        if (autoStartService) {
            startServiceOrFallback(appContext, NovaAcExportService.ACTION_START)
        }
        return job.jobId
    }

    /**
     * Inspects persistent checkpoint storage on startup / service restart and restores any
     * interrupted `.novaac` export automatically.
     *
     * Returns `true` when an interrupted export was restored or queued to resume.
     */
    fun restoreAndResumeIfNeeded(
        context: Context,
        triggerService: Boolean = true,
        resetAttempts: Boolean = false,
    ): Boolean {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        val decision = synchronized(stateLock) {
            if (_state.value.isRunning || pendingJob != null || activeExecutionJob?.isActive == true) {
                return@synchronized null
            }
            val rawCheckpoint = NovaAcExportCheckpointStore.loadActiveCheckpoint(appContext)
                ?: return@synchronized null

            if (!resetAttempts && rawCheckpoint.processSessionId == NovaAcExportCheckpointStore.currentProcessSessionId) {
                return@synchronized null
            }

            if (rawCheckpoint.phase == NovaAcExportCheckpointStore.Phase.AWAITING_DESTINATION) {
                val staged = rawCheckpoint.stagedArchivePath.takeIf { it.isNotBlank() }?.let(::File)
                if (staged != null && staged.isFile && staged.length() > 0L) {
                    val notice = "Resumed archive is complete (${NovaAcExportManager.formatBytes(staged.length())}). Choose a save location to finish."
                    _state.value = ExportUiState(
                        jobId = rawCheckpoint.jobId,
                        collectionName = rawCheckpoint.collectionName,
                        sourceType = rawCheckpoint.sourceType,
                        isRunning = false,
                        resumedFromCrash = true,
                        crashNoticeMessage = notice,
                        awaitingDestination = true,
                        awaitingDestinationRecoveryId = rawCheckpoint.recoveryId,
                        awaitingDestinationFileName = rawCheckpoint.fileName,
                        awaitingDestinationBytes = staged.length(),
                    )
                    return@synchronized "AWAITING_DEST"
                }
            }

            val attempts = if (resetAttempts) 0 else rawCheckpoint.resumeAttempts
            if (!resetAttempts && attempts >= rawCheckpoint.maxResumeAttempts) {
                val pausedMsg = "Auto-resume paused after ${rawCheckpoint.resumeAttempts} interrupted attempts. Tap Resume Export to retry or Discard to remove partial files."
                _state.value = ExportUiState(
                    jobId = rawCheckpoint.jobId,
                    collectionName = rawCheckpoint.collectionName,
                    sourceType = rawCheckpoint.sourceType,
                    isRunning = false,
                    resumedFromCrash = true,
                    crashLoopPaused = true,
                    crashNoticeMessage = pausedMsg,
                    failedProgress = NovaAcExportManager.ExportProgress(
                        stage = NovaAcExportManager.ExportStage.FAILED,
                        currentTrackIndex = rawCheckpoint.completedTrackCount,
                        totalTrackCount = rawCheckpoint.totalTrackCount,
                        currentTrackTitle = rawCheckpoint.currentTrackTitle,
                        currentTrackBytes = 0L,
                        currentTrackTotalBytes = 0L,
                        sourceBytesProcessed = rawCheckpoint.sourceBytesProcessed,
                        sourceBytesPlanned = rawCheckpoint.sourceBytesPlanned,
                        archiveBytesWritten = rawCheckpoint.archiveBytesWritten,
                        includedAudioTrackCount = rawCheckpoint.includedAudioTrackCount,
                        skippedAudioTrackCount = rawCheckpoint.skippedAudioTrackCount,
                        startedAtMillis = rawCheckpoint.startedAtMillis,
                        message = pausedMsg,
                        failureCode = "CRASH_LOOP_GUARD",
                        recoveryId = rawCheckpoint.recoveryId,
                    ),
                )
                AppDiagnostics.warning("NovaAcCoordinator", "Hit maxResumeAttempts (${rawCheckpoint.resumeAttempts}); waiting for manual action")
                return@synchronized null
            }

            val normalized = NovaAcExportCheckpointStore.validateAndNormalize(appContext, rawCheckpoint)
            val updated = normalized.copy(
                processSessionId = NovaAcExportCheckpointStore.currentProcessSessionId,
                resumeAttempts = attempts + 1,
                crashedFlag = false,
            )
            NovaAcExportCheckpointStore.saveCheckpoint(appContext, updated)

            val destUri = runCatching { Uri.parse(updated.destinationUri) }.getOrElse { Uri.EMPTY }
            cancelRequestedFlag.set(false)
            pendingJob = PendingExportJob(
                jobId = updated.jobId,
                destination = destUri,
                plan = updated.toArchivePlan(),
                checkpoint = updated,
                resumedFromCrash = true,
            )

            val restoredProgress = NovaAcExportManager.ExportProgress(
                stage = NovaAcExportManager.ExportStage.BUILDING_STAGE,
                currentTrackIndex = updated.completedTrackCount,
                totalTrackCount = updated.totalTrackCount,
                currentTrackTitle = updated.currentTrackTitle,
                currentTrackBytes = 0L,
                currentTrackTotalBytes = 0L,
                sourceBytesProcessed = updated.sourceBytesProcessed,
                sourceBytesPlanned = updated.sourceBytesPlanned,
                archiveBytesWritten = updated.archiveBytesWritten,
                includedAudioTrackCount = updated.includedAudioTrackCount,
                skippedAudioTrackCount = updated.skippedAudioTrackCount,
                startedAtMillis = updated.startedAtMillis,
                message = "Resuming interrupted NovaAc export (${updated.completedTrackCount}/${updated.totalTrackCount} tracks)…",
                recoveryId = updated.recoveryId,
                activeWorkerCount = MrbeanNovaAcController.effectiveWorkerCount(appContext),
            )
            _state.value = ExportUiState(
                jobId = updated.jobId,
                collectionName = updated.collectionName,
                sourceType = updated.sourceType,
                isRunning = true,
                resumedFromCrash = true,
                crashNoticeMessage = "Restored export progress (${updated.completedTrackCount}/${updated.totalTrackCount} tracks) and continuing…",
                progress = restoredProgress,
            )
            "RESUME_ACTIVE"
        }

        return when (decision) {
            "AWAITING_DEST" -> true
            "RESUME_ACTIVE" -> {
                AppDiagnostics.info("NovaAcCoordinator", "Restored active NovaAc export checkpoint; launching resume worker")
                if (triggerService) {
                    startServiceOrFallback(appContext, NovaAcExportService.ACTION_RESUME)
                }
                true
            }
            else -> false
        }
    }

    /**
     * Promotes an active export (e.g. started on fallback IO scope during background startup)
     * into [NovaAcExportService] once an Activity enters the foreground.
     */
    fun ensureForegroundServiceIfRunning(context: Context) {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        val st = _state.value
        if (st.isRunning || pendingJob != null) {
            runCatching {
                val intent = Intent(appContext, NovaAcExportService::class.java).apply {
                    action = if (st.resumedFromCrash) NovaAcExportService.ACTION_RESUME else NovaAcExportService.ACTION_START
                }
                ContextCompat.startForegroundService(appContext, intent)
            }
        }
    }

    fun resumeInterruptedExportManually(context: Context): Boolean {
        return restoreAndResumeIfNeeded(context, triggerService = true, resetAttempts = true)
    }

    fun discardInterruptedCheckpoint(context: Context) {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        cancelRequestedFlag.set(true)
        synchronized(stateLock) {
            pendingJob = null
            _state.value = ExportUiState()
        }
        NovaAcExportCheckpointStore.clearCheckpoint(appContext, deleteSegments = true)
    }

    /**
     * Completes an export whose audio staging finished prior to crash/restart, once the user
     * supplies a fresh SAF destination URI.
     */
    fun completeAwaitingDestination(context: Context, destination: Uri) {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                destination,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val checkpoint = NovaAcExportCheckpointStore.loadActiveCheckpoint(appContext)
        val cur = _state.value
        val jobId = checkpoint?.jobId ?: cur.jobId ?: "novaac_deliver_${UUID.randomUUID().toString().take(8)}"

        if (checkpoint != null) {
            val updatedCp = checkpoint.copy(
                destinationUri = destination.toString(),
                processSessionId = NovaAcExportCheckpointStore.currentProcessSessionId,
            )
            NovaAcExportCheckpointStore.saveCheckpoint(appContext, updatedCp)
            synchronized(stateLock) {
                cancelRequestedFlag.set(false)
                pendingJob = PendingExportJob(
                    jobId = updatedCp.jobId,
                    destination = destination,
                    plan = updatedCp.toArchivePlan(),
                    checkpoint = updatedCp,
                    resumedFromCrash = true,
                )
                _state.value = ExportUiState(
                    jobId = updatedCp.jobId,
                    collectionName = updatedCp.collectionName,
                    sourceType = updatedCp.sourceType,
                    isRunning = true,
                    resumedFromCrash = true,
                    crashNoticeMessage = "Delivering staged archive to selected file…",
                )
            }
            startServiceOrFallback(appContext, NovaAcExportService.ACTION_RESUME)
            return
        }

        val recoveryId = cur.awaitingDestinationRecoveryId ?: return
        synchronized(stateLock) {
            _state.update {
                it.copy(
                    jobId = jobId,
                    isRunning = true,
                    awaitingDestination = false,
                    crashNoticeMessage = "Delivering recovered archive…",
                )
            }
        }
        coordinatorScope.launch {
            val res = NovaAcExportManager.retryRecoveryDelivery(appContext, destination, recoveryId)
            res.onSuccess { delivered ->
                NovaAcExportCheckpointStore.clearCheckpoint(appContext, deleteSegments = true)
                _state.update {
                    it.copy(
                        isRunning = false,
                        awaitingDestination = false,
                        completedArchive = NovaAcExportManager.FullAudioArchiveResult(
                            trackCount = it.progress?.totalTrackCount ?: 0,
                            includedAudioTrackCount = it.progress?.includedAudioTrackCount ?: 0,
                            skippedAudioTrackCount = it.progress?.skippedAudioTrackCount ?: 0,
                            archiveBytes = delivered.archiveBytes,
                            estimatedArchiveBytes = delivered.archiveBytes,
                            durationMillis = 1L,
                            header = NovaAcExportManager.Header(
                                formatVersion = NovaAcExportManager.FORMAT_VERSION,
                                appVersion = NovaAcExportManager.appVersion(appContext),
                                createdAt = Instant.now().toString(),
                                collectionName = it.collectionName,
                                sourceType = it.sourceType,
                                trackCount = it.progress?.totalTrackCount ?: 0,
                                payloadBytes = -1L,
                            ),
                            archiveSha256 = "",
                            stagedArchiveBytes = delivered.archiveBytes,
                            deliveryVerified = delivered.deliveryVerified,
                            recoveryId = if (delivered.recoveryRetained) delivered.recoveryId else null,
                        ),
                    )
                }
            }.onFailure { err ->
                _state.update {
                    it.copy(
                        isRunning = false,
                        awaitingDestination = true,
                        crashNoticeMessage = err.message ?: "Unable to write archive to destination",
                    )
                }
            }
        }
    }

    private fun startServiceOrFallback(appContext: Context, serviceAction: String) {
        val startedService = runCatching {
            val serviceIntent = Intent(appContext, NovaAcExportService::class.java).apply {
                action = serviceAction
            }
            ContextCompat.startForegroundService(appContext, serviceIntent)
        }.onFailure { err ->
            AppDiagnostics.warning(
                "NovaAcCoordinator",
                "Foreground service start unavailable (${err.message}); falling back to coordinator IO worker",
            )
        }.isSuccess

        if (!startedService) {
            executePendingExport(appContext)
        }
    }

    /**
     * Claims and executes the currently queued export on the coordinator IO scope.
     *
     * Returns `true` if a pending job was claimed and launched, `false` otherwise.
     */
    fun executePendingExport(context: Context): Boolean {
        val appContext = context.applicationContext ?: context
        lastAppContext = appContext
        val job = synchronized(stateLock) {
            val claimed = pendingJob ?: return false
            if (activeExecutionJob?.isActive == true) return false
            pendingJob = null
            val launched = coordinatorScope.launch {
                runExportJob(appContext, claimed)
            }
            activeExecutionJob = launched
            claimed
        }
        return job.jobId.isNotBlank()
    }

    fun requestCancel(context: Context? = null) {
        val ctx = context?.applicationContext ?: lastAppContext
        cancelRequestedFlag.set(true)
        var clearedImmediate = false
        synchronized(stateLock) {
            if (_state.value.isRunning || pendingJob != null) {
                _state.update { it.copy(cancelRequested = true) }
            }
            if (activeExecutionJob?.isActive != true) {
                clearedImmediate = true
            }
        }
        if (clearedImmediate && ctx != null) {
            NovaAcExportCheckpointStore.clearCheckpoint(ctx, deleteSegments = true)
        }
    }

    fun clearTerminalState() {
        synchronized(stateLock) {
            if (_state.value.isRunning && activeExecutionJob?.isActive == true) {
                return
            }
            pendingJob = null
            cancelRequestedFlag.set(false)
            _state.value = ExportUiState()
        }
    }

    private fun runExportJob(appContext: Context, job: PendingExportJob) {
        val wakeLock = runCatching {
            val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SpotUI:NovaAcExportWakeLock")?.apply {
                setReferenceCounted(false)
                acquire(30L * 60L * 1000L)
            }
        }.getOrNull()

        var latestProgress: NovaAcExportManager.ExportProgress? = null
        try {
            val checkpoint = job.checkpoint ?: NovaAcExportCheckpointStore.createInitialCheckpoint(
                context = appContext,
                jobId = job.jobId,
                recoveryId = UUID.randomUUID().toString(),
                destinationUri = job.destination.toString(),
                plan = job.plan,
                createdAt = Instant.now().toString(),
                startedAtMillis = System.currentTimeMillis(),
            )

            val result = NovaAcExportManager.writeResumableAudioArchive(
                context = appContext,
                destination = job.destination,
                checkpoint = checkpoint,
                resumedFromCrash = job.resumedFromCrash,
                overridePassphrase = job.plan.browserPassphrase,
                onProgress = { prog ->
                    latestProgress = prog
                    _state.update { current ->
                        if (current.jobId == job.jobId) {
                            current.copy(progress = prog)
                        } else {
                            current
                        }
                    }
                },
                shouldCancel = { cancelRequestedFlag.get() },
            )

            synchronized(stateLock) {
                if (_state.value.jobId == job.jobId) {
                    result.onSuccess { completed ->
                        _state.update { current ->
                            current.copy(
                                isRunning = false,
                                awaitingDestination = false,
                                crashLoopPaused = false,
                                progress = latestProgress,
                                completedArchive = completed,
                                failedProgress = null,
                            )
                        }
                    }.onFailure { error ->
                        if (error is NovaAcDestinationPermissionRequiredException) {
                            _state.update { current ->
                                current.copy(
                                    isRunning = false,
                                    resumedFromCrash = true,
                                    awaitingDestination = true,
                                    awaitingDestinationRecoveryId = error.recovery.id,
                                    awaitingDestinationFileName = checkpoint.fileName,
                                    awaitingDestinationBytes = error.recovery.archiveBytes,
                                    crashNoticeMessage = error.message,
                                    progress = latestProgress,
                                    completedArchive = null,
                                    failedProgress = null,
                                )
                            }
                            return@onFailure
                        }

                        val terminalFailure = latestProgress
                            ?.takeIf { it.stage == NovaAcExportManager.ExportStage.FAILED }
                            ?: NovaAcExportManager.ExportProgress(
                                stage = NovaAcExportManager.ExportStage.FAILED,
                                currentTrackIndex = latestProgress?.currentTrackIndex ?: checkpoint.completedTrackCount,
                                totalTrackCount = job.plan.songs.size,
                                currentTrackTitle = latestProgress?.currentTrackTitle.orEmpty(),
                                currentTrackBytes = latestProgress?.currentTrackBytes ?: 0L,
                                currentTrackTotalBytes = latestProgress?.currentTrackTotalBytes ?: 0L,
                                sourceBytesProcessed = latestProgress?.sourceBytesProcessed ?: checkpoint.sourceBytesProcessed,
                                sourceBytesPlanned = job.plan.localAudioBytes,
                                archiveBytesWritten = latestProgress?.archiveBytesWritten ?: checkpoint.archiveBytesWritten,
                                includedAudioTrackCount = latestProgress?.includedAudioTrackCount ?: checkpoint.includedAudioTrackCount,
                                skippedAudioTrackCount = latestProgress?.skippedAudioTrackCount ?: checkpoint.skippedAudioTrackCount,
                                startedAtMillis = latestProgress?.startedAtMillis ?: checkpoint.startedAtMillis,
                                message = error.message ?: if (cancelRequestedFlag.get()) "Export cancelled" else "Archive export failed",
                                failureCode = if (cancelRequestedFlag.get()) {
                                    NovaAcExportManager.ExportFailureCode.CANCELLED.name
                                } else {
                                    NovaAcExportManager.ExportFailureCode.UNKNOWN.name
                                },
                                recoveryId = latestProgress?.recoveryId ?: checkpoint.recoveryId,
                            )
                        _state.update { current ->
                            current.copy(
                                isRunning = false,
                                progress = latestProgress,
                                completedArchive = null,
                                failedProgress = terminalFailure,
                            )
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            if (cancelRequestedFlag.get()) {
                NovaAcExportCheckpointStore.clearCheckpoint(appContext, deleteSegments = true)
            } else {
                NovaAcExportCheckpointStore.markCrashedSync(appContext, t.message ?: t.javaClass.simpleName)
            }
            AppDiagnostics.error("NovaAcCoordinator", "Unexpected error preparing checkpoint/export", t)
            synchronized(stateLock) {
                if (_state.value.jobId == job.jobId) {
                    _state.update { current ->
                        current.copy(
                            isRunning = false,
                            completedArchive = null,
                            failedProgress = NovaAcExportManager.ExportProgress(
                                stage = NovaAcExportManager.ExportStage.FAILED,
                                currentTrackIndex = latestProgress?.currentTrackIndex ?: 0,
                                totalTrackCount = job.plan.songs.size,
                                currentTrackTitle = latestProgress?.currentTrackTitle.orEmpty(),
                                currentTrackBytes = 0L,
                                currentTrackTotalBytes = 0L,
                                sourceBytesProcessed = latestProgress?.sourceBytesProcessed ?: 0L,
                                sourceBytesPlanned = job.plan.localAudioBytes,
                                archiveBytesWritten = latestProgress?.archiveBytesWritten ?: 0L,
                                includedAudioTrackCount = latestProgress?.includedAudioTrackCount ?: 0,
                                skippedAudioTrackCount = latestProgress?.skippedAudioTrackCount ?: 0,
                                startedAtMillis = System.currentTimeMillis(),
                                message = t.message ?: "Archive export failed",
                                failureCode = NovaAcExportManager.ExportFailureCode.UNKNOWN.name,
                            ),
                        )
                    }
                }
            }
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
            }
            if (cancelRequestedFlag.get()) {
                NovaAcExportCheckpointStore.clearCheckpoint(appContext, deleteSegments = true)
            }
            synchronized(stateLock) {
                if (_state.value.jobId == job.jobId && _state.value.isRunning) {
                    _state.update { current ->
                        current.copy(
                            isRunning = false,
                            failedProgress = current.failedProgress ?: NovaAcExportManager.ExportProgress(
                                stage = NovaAcExportManager.ExportStage.FAILED,
                                currentTrackIndex = 0,
                                totalTrackCount = job.plan.songs.size,
                                currentTrackTitle = "",
                                currentTrackBytes = 0L,
                                currentTrackTotalBytes = 0L,
                                sourceBytesProcessed = 0L,
                                sourceBytesPlanned = job.plan.localAudioBytes,
                                archiveBytesWritten = 0L,
                                includedAudioTrackCount = 0,
                                skippedAudioTrackCount = 0,
                                startedAtMillis = System.currentTimeMillis(),
                                message = "Archive export interrupted unexpectedly",
                                failureCode = NovaAcExportManager.ExportFailureCode.UNKNOWN.name,
                            ),
                        )
                    }
                }
                activeExecutionJob = null
            }
        }
    }
}
