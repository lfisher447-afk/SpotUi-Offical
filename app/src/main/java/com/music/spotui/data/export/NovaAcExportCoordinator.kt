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
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Process-wide coordinator for long-running background `.novaac` archive exports.
 *
 * Bridges Compose screens (`DownloadsScreen`, `PlaylistScreen`, `AlbumScreen`,
 * `LikedSongsScreen`, `SettingsNovaAcTurboSection`) with `NovaAcExportService`
 * so exports continue safely under screen lock or navigation changes and surface
 * live progress, cancellation, and completion/failure telemetry.
 */
object NovaAcExportCoordinator {

    data class ExportUiState(
        val jobId: String? = null,
        val collectionName: String = "",
        val sourceType: String = "",
        val isRunning: Boolean = false,
        val cancelRequested: Boolean = false,
        val progress: NovaAcExportManager.ExportProgress? = null,
        val completedArchive: NovaAcExportManager.FullAudioArchiveResult? = null,
        val failedProgress: NovaAcExportManager.ExportProgress? = null,
    )

    private data class PendingExportJob(
        val jobId: String,
        val destination: Uri,
        val plan: NovaAcExportManager.FullAudioArchivePlan,
    )

    private val stateLock = Any()
    private val coordinatorScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cancelRequestedFlag = AtomicBoolean(false)

    @Volatile
    private var pendingJob: PendingExportJob? = null

    @Volatile
    private var activeExecutionJob: Job? = null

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
        val appContext = context.applicationContext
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
            )
            pendingJob = created
            _state.value = ExportUiState(
                jobId = newJobId,
                collectionName = plan.collectionName,
                sourceType = plan.sourceType,
                isRunning = true,
                cancelRequested = false,
                progress = null,
                completedArchive = null,
                failedProgress = null,
            )
            created
        }

        if (autoStartService) {
            val startedService = runCatching {
                val serviceIntent = Intent(appContext, NovaAcExportService::class.java).apply {
                    action = NovaAcExportService.ACTION_START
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
        return job.jobId
    }

    /**
     * Claims and executes the currently queued export on the coordinator IO scope.
     *
     * Returns `true` if a pending job was claimed and launched, `false` otherwise.
     */
    fun executePendingExport(context: Context): Boolean {
        val appContext = context.applicationContext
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

    fun requestCancel() {
        cancelRequestedFlag.set(true)
        synchronized(stateLock) {
            if (_state.value.isRunning || pendingJob != null) {
                _state.update { it.copy(cancelRequested = true) }
            }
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
            val result = NovaAcExportManager.writeFullAudioArchive(
                context = appContext,
                destination = job.destination,
                plan = job.plan,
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
                                progress = latestProgress,
                                completedArchive = completed,
                                failedProgress = null,
                            )
                        }
                    }.onFailure { error ->
                        val terminalFailure = latestProgress
                            ?.takeIf { it.stage == NovaAcExportManager.ExportStage.FAILED }
                            ?: NovaAcExportManager.ExportProgress(
                                stage = NovaAcExportManager.ExportStage.FAILED,
                                currentTrackIndex = latestProgress?.currentTrackIndex ?: 0,
                                totalTrackCount = job.plan.songs.size,
                                currentTrackTitle = latestProgress?.currentTrackTitle.orEmpty(),
                                currentTrackBytes = latestProgress?.currentTrackBytes ?: 0L,
                                currentTrackTotalBytes = latestProgress?.currentTrackTotalBytes ?: 0L,
                                sourceBytesProcessed = latestProgress?.sourceBytesProcessed ?: 0L,
                                sourceBytesPlanned = job.plan.localAudioBytes,
                                archiveBytesWritten = latestProgress?.archiveBytesWritten ?: 0L,
                                includedAudioTrackCount = latestProgress?.includedAudioTrackCount ?: 0,
                                skippedAudioTrackCount = latestProgress?.skippedAudioTrackCount ?: 0,
                                startedAtMillis = latestProgress?.startedAtMillis ?: System.currentTimeMillis(),
                                message = error.message ?: if (cancelRequestedFlag.get()) "Export cancelled" else "Archive export failed",
                                failureCode = if (cancelRequestedFlag.get()) {
                                    NovaAcExportManager.ExportFailureCode.CANCELLED.name
                                } else {
                                    NovaAcExportManager.ExportFailureCode.UNKNOWN.name
                                },
                                recoveryId = latestProgress?.recoveryId,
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
        } finally {
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock.release()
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
