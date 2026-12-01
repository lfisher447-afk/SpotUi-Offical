package org.eclipse.Mrbean.client

import android.content.Context
import com.music.spotui.data.export.NovaAcExportManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Dedicated MrBean control plane for NovaAc archival work. This is intentionally
 * separate from MrBean media playback networking: it governs only local archive
 * staging, multi-worker prefetching, framed encryption throughput, SAF delivery,
 * and recovery telemetry.
 */
object MrbeanNovaAcController {
    private const val PREFS = "mrbean_novaac_controller"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_PROFILE = "profile"
    private const val KEY_KEEP_RECOVERY = "keep_recovery"
    private const val KEY_WORKER_COUNT = "worker_count"
    private const val KEY_UNCAPPED_SPEED = "uncapped_speed_mode"
    private const val KEY_SKIP_READBACK_VERIFY = "skip_post_readback_verify"
    private const val KEY_DIRECT_STREAM = "direct_stream_to_destination"
    private const val KEY_LAST_SUMMARY = "last_summary"

    const val MIN_WORKERS = 1
    const val MAX_WORKERS = 32

    enum class Profile(
        val archiveBufferBytes: Int,
        val deliveryBufferBytes: Int,
        val framePlaintextBytes: Int,
        val zeroDeflateAudio: Boolean,
        val label: String,
    ) {
        LIGHTNING(16 * 1024 * 1024, 16 * 1024 * 1024, 4 * 1024 * 1024, true, "Lightning (Uncapped)"),
        FAST(8 * 1024 * 1024, 8 * 1024 * 1024, 4 * 1024 * 1024, true, "Fast"),
        BALANCED(2 * 1024 * 1024, 2 * 1024 * 1024, 1 * 1024 * 1024, false, "Balanced"),
        RESILIENT(512 * 1024, 512 * 1024, 128 * 1024, false, "Resilient"),
    }

    data class Snapshot(
        val enabled: Boolean,
        val profile: Profile,
        val keepRecoveryCopies: Boolean,
        val configuredWorkerCount: Int = 0, // 0 = Auto (cores-scaled 4..16)
        val uncappedSpeedMode: Boolean = false,
        val skipPostReadbackVerify: Boolean = false,
        val directStreamToDestination: Boolean = true,
    ) {
        val archiveBufferBytes: Int
            get() = when {
                uncappedSpeedMode -> Profile.LIGHTNING.archiveBufferBytes
                enabled -> profile.archiveBufferBytes
                else -> 1 * 1024 * 1024
            }

        val deliveryBufferBytes: Int
            get() = when {
                uncappedSpeedMode -> Profile.LIGHTNING.deliveryBufferBytes
                enabled -> profile.deliveryBufferBytes
                else -> 1 * 1024 * 1024
            }

        val framePlaintextBytes: Int
            get() = when {
                uncappedSpeedMode -> Profile.LIGHTNING.framePlaintextBytes
                enabled -> profile.framePlaintextBytes
                else -> 512 * 1024
            }

        val zeroDeflateAudio: Boolean
            get() = uncappedSpeedMode || (enabled && profile.zeroDeflateAudio)

        val effectiveWorkerCount: Int
            get() {
                if (configuredWorkerCount in MIN_WORKERS..MAX_WORKERS) {
                    return configuredWorkerCount
                }
                val cpuCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
                return if (uncappedSpeedMode || profile == Profile.LIGHTNING) {
                    (cpuCount * 2).coerceIn(6, 16)
                } else {
                    cpuCount.coerceIn(4, 12)
                }
            }
    }

    data class OperationRecord(
        val operationId: String,
        val collectionName: String,
        val profile: Profile,
        val startedAtMillis: Long,
        val stage: NovaAcExportManager.ExportStage,
        val sourceBytes: Long,
        val archiveBytes: Long,
        val bytesPerSecond: Long,
        val etaMillis: Long,
        val includedCount: Int,
        val skippedCount: Int,
        val workerCount: Int = 1,
        val terminalMessage: String = "",
        val failureCode: String? = null,
    )

    private val active = ConcurrentHashMap<String, OperationRecord>()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun snapshot(context: Context): Snapshot {
        val p = prefs(context)
        val raw = p.getString(KEY_PROFILE, Profile.FAST.name)
        val profile = runCatching { Profile.valueOf(raw.orEmpty()) }.getOrDefault(Profile.FAST)
        return Snapshot(
            enabled = p.getBoolean(KEY_ENABLED, true),
            profile = profile,
            keepRecoveryCopies = p.getBoolean(KEY_KEEP_RECOVERY, true),
            configuredWorkerCount = p.getInt(KEY_WORKER_COUNT, 0).coerceIn(0, MAX_WORKERS),
            uncappedSpeedMode = p.getBoolean(KEY_UNCAPPED_SPEED, false),
            skipPostReadbackVerify = p.getBoolean(KEY_SKIP_READBACK_VERIFY, false),
            directStreamToDestination = p.getBoolean(KEY_DIRECT_STREAM, true),
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()

    fun setProfile(context: Context, profile: Profile) =
        prefs(context).edit().putString(KEY_PROFILE, profile.name).apply()

    fun setKeepRecoveryCopies(context: Context, keep: Boolean) =
        prefs(context).edit().putBoolean(KEY_KEEP_RECOVERY, keep).apply()

    fun setWorkerCount(context: Context, count: Int) =
        prefs(context).edit().putInt(KEY_WORKER_COUNT, count.coerceIn(0, MAX_WORKERS)).apply()

    fun setUncappedSpeedMode(context: Context, uncapped: Boolean) =
        prefs(context).edit().putBoolean(KEY_UNCAPPED_SPEED, uncapped).apply()

    fun setSkipPostReadbackVerify(context: Context, skip: Boolean) =
        prefs(context).edit().putBoolean(KEY_SKIP_READBACK_VERIFY, skip).apply()

    fun setDirectStreamToDestination(context: Context, direct: Boolean) =
        prefs(context).edit().putBoolean(KEY_DIRECT_STREAM, direct).apply()

    fun archiveBufferBytes(context: Context): Int = snapshot(context).archiveBufferBytes

    fun deliveryBufferBytes(context: Context): Int = snapshot(context).deliveryBufferBytes

    fun effectiveWorkerCount(context: Context): Int = snapshot(context).effectiveWorkerCount

    fun start(context: Context, operationId: String, collectionName: String): OperationRecord {
        val snap = snapshot(context)
        return OperationRecord(
            operationId = operationId,
            collectionName = collectionName,
            profile = snap.profile,
            startedAtMillis = System.currentTimeMillis(),
            stage = NovaAcExportManager.ExportStage.PLANNING,
            sourceBytes = 0L,
            archiveBytes = 0L,
            bytesPerSecond = 0L,
            etaMillis = 0L,
            includedCount = 0,
            skippedCount = 0,
            workerCount = snap.effectiveWorkerCount,
        ).also { active[operationId] = it }
    }

    fun record(operationId: String, progress: NovaAcExportManager.ExportProgress): OperationRecord? {
        val prior = active[operationId] ?: return null
        val next = prior.copy(
            stage = progress.stage,
            sourceBytes = progress.sourceBytesProcessed,
            archiveBytes = progress.archiveBytesWritten,
            bytesPerSecond = progress.bytesPerSecond,
            etaMillis = progress.etaMillis,
            includedCount = progress.includedAudioTrackCount,
            skippedCount = progress.skippedAudioTrackCount,
            workerCount = progress.activeWorkerCount.coerceAtLeast(1),
            terminalMessage = progress.message,
            failureCode = progress.failureCode,
        )
        active[operationId] = next
        return next
    }

    fun finish(context: Context, operationId: String, message: String, failureCode: String? = null) {
        val prior = active.remove(operationId) ?: return
        val terminal = prior.copy(terminalMessage = message, failureCode = failureCode)
        prefs(context).edit().putString(KEY_LAST_SUMMARY, summary(terminal)).apply()
    }

    fun activeRecord(operationId: String): OperationRecord? = active[operationId]

    fun lastSummary(context: Context): String =
        prefs(context).getString(KEY_LAST_SUMMARY, "No NovaAc MrBean operation recorded yet.").orEmpty()

    private fun summary(record: OperationRecord): String = buildString {
        append(record.profile.label).append(" NovaAc (x").append(record.workerCount).append("w) · ")
        append(record.stage.name).append(" · ")
        append(record.sourceBytes).append(" source bytes · ")
        append(record.archiveBytes).append(" archive bytes · ")
        append(record.bytesPerSecond).append(" B/s")
        if (!record.failureCode.isNullOrBlank()) append(" · failure ").append(record.failureCode)
        if (record.terminalMessage.isNotBlank()) append(" · ").append(record.terminalMessage)
    }
}
