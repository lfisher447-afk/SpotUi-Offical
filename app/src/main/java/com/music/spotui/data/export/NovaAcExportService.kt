package com.music.spotui.data.export

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.music.spotui.MainActivity
import com.music.spotui.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Foreground service keeping `.novaac` archive exports alive under backgrounding or screen lock.
 */
class NovaAcExportService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            NovaAcExportCoordinator.requestCancel(applicationContext)
            return START_NOT_STICKY
        }

        if (intent == null || intent.action == ACTION_RESUME || !NovaAcExportCoordinator.state.value.isRunning) {
            NovaAcExportCoordinator.restoreAndResumeIfNeeded(applicationContext, triggerService = false)
        }

        ensureNotificationChannel()
        val initialState = NovaAcExportCoordinator.state.value
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                buildProgressNotification(initialState),
                fgType,
            )
        }

        NovaAcExportCoordinator.executePendingExport(applicationContext)

        if (observerJob?.isActive != true) {
            observerJob = serviceScope.launch {
                NovaAcExportCoordinator.state.collectLatest { st ->
                    if (st.isRunning) {
                        notifySafely(NOTIFICATION_ID, buildProgressNotification(st))
                    } else {
                        runCatching {
                            ServiceCompat.stopForeground(
                                this@NovaAcExportService,
                                ServiceCompat.STOP_FOREGROUND_REMOVE,
                            )
                        }
                        if (st.completedArchive != null || st.failedProgress != null || st.awaitingDestination) {
                            notifySafely(NOTIFICATION_RESULT_ID, buildTerminalNotification(st))
                        }
                        stopSelf()
                    }
                }
            }
        }
        return if (NovaAcExportCoordinator.state.value.isRunning) START_STICKY else START_NOT_STICKY
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    @SuppressLint("MissingPermission")
    private fun notifySafely(id: Int, notification: Notification) {
        val canPost = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!canPost) return
        runCatching {
            NotificationManagerCompat.from(this).notify(id, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "NovaAc Archive Exports",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Background progress and completion notifications for .novaac archive exports"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun contentPendingIntent(): PendingIntent {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this,
            101,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun cancelPendingIntent(): PendingIntent {
        val cancelIntent = Intent(this, NovaAcExportService::class.java).apply {
            action = ACTION_CANCEL
        }
        return PendingIntent.getService(
            this,
            102,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun buildProgressNotification(st: NovaAcExportCoordinator.ExportUiState): Notification {
        val prog = st.progress
        val pct = ((prog?.fraction ?: 0f) * 100f).toInt().coerceIn(0, 100)
        val title = when {
            st.cancelRequested -> "Cancelling ${st.collectionName.ifBlank { "NovaAc export" }}…"
            st.resumedFromCrash -> "Resuming ${st.collectionName.ifBlank { "NovaAc export" }}"
            else -> "Exporting ${st.collectionName.ifBlank { "NovaAc archive" }}"
        }
        val text = if (prog != null) {
            val mb = prog.sourceBytesProcessed / (1024.0 * 1024.0)
            val totalMb = prog.sourceBytesPlanned / (1024.0 * 1024.0)
            String.format(
                Locale.US,
                "Track %d/%d · %.1f / %.1f MiB",
                prog.currentTrackIndex,
                prog.totalTrackCount,
                mb,
                totalMb,
            )
        } else {
            if (st.resumedFromCrash) "Restoring export checkpoint…" else "Preparing archive pipeline…"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_spotui_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent())
            .setProgress(100, pct, prog == null)
            .addAction(0, "Cancel", cancelPendingIntent())
            .build()
    }

    private fun buildTerminalNotification(st: NovaAcExportCoordinator.ExportUiState): Notification {
        val done = st.completedArchive
        val fail = st.failedProgress
        val title = when {
            done != null -> "NovaAc export complete"
            st.awaitingDestination -> "NovaAc ready — choose save location"
            else -> "NovaAc export needs attention"
        }
        val text = when {
            done != null -> String.format(
                Locale.US,
                "%s · %d/%d tracks (%.1f MiB)",
                st.collectionName.ifBlank { "Archive" },
                done.includedAudioTrackCount,
                done.trackCount,
                done.archiveBytes / (1024.0 * 1024.0),
            )
            st.awaitingDestination ->
                st.crashNoticeMessage?.takeIf { it.isNotBlank() }
                    ?: "Open SpotUI to choose where to save ${st.collectionName.ifBlank { "your archive" }}"
            fail != null -> fail.message.ifBlank { "Archive export stopped" }
            else -> "Archive export finished"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_spotui_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent())
            .build()
    }

    companion object {
        const val ACTION_START = "com.music.spotui.action.NOVAAC_EXPORT_START"
        const val ACTION_RESUME = "com.music.spotui.action.NOVAAC_EXPORT_RESUME"
        const val ACTION_CANCEL = "com.music.spotui.action.NOVAAC_EXPORT_CANCEL"
        private const val CHANNEL_ID = "spotui_novaac_export"
        private const val NOTIFICATION_ID = 4107
        private const val NOTIFICATION_RESULT_ID = 4108
    }
}
