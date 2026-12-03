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
    private const val KEY_DELIVERY_MODE = "delivery_mode"
    private const val KEY_LEGACY_KEYSTORE_DIRECT = "legacy_keystore_direct"
    private const val KEY_VOLUME_SPLIT_MIB = "volume_split_mib"
    private const val KEY_BENCH_ENVELOPE_MBPS = "bench_envelope_mbps"
    private const val KEY_BENCH_KEYSTORE_MBPS = "bench_keystore_mbps"
    private const val KEY_BENCH_AT_MS = "bench_at_ms"
    private const val KEY_LAST_SUMMARY = "last_summary"

    const val MIN_WORKERS = 1
    const val MAX_WORKERS = 4

    enum class DeliveryMode(val label: String, val detail: String) {
        AUTO("Auto", "Uses Direct for local/fast URIs and Staged for external SAF providers"),
        DIRECT("Direct", "Single-pass AES-GCM cipher output streamed straight to destination"),
        STAGED("Staged", "Builds verified private archive first, then delivers & verifies"),
    }

    enum class Profile(
        val archiveBufferBytes: Int,
        val deliveryBufferBytes: Int,
        val framePlaintextBytes: Int,
        val zeroDeflateAudio: Boolean,
        val label: String,
    ) {
        LIGHTNING(1 * 1024 * 1024, 1 * 1024 * 1024, 1 * 1024 * 1024, true, "Native Turbo"),
        FAST(512 * 1024, 512 * 1024, 512 * 1024, true, "Fast"),
        BALANCED(512 * 1024, 512 * 1024, 512 * 1024, false, "Balanced"),
        RESILIENT(256 * 1024, 256 * 1024, 256 * 1024, false, "Resilient (Low RAM)"),
    }

    data class Snapshot(
        val enabled: Boolean,
        val profile: Profile,
        val keepRecoveryCopies: Boolean,
        val configuredWorkerCount: Int = 0, // 0 = Auto (native-optimal 2..4 workers)
        val uncappedSpeedMode: Boolean = false,
        val skipPostReadbackVerify: Boolean = false,
        val directStreamToDestination: Boolean = true,
        val deliveryMode: DeliveryMode = DeliveryMode.AUTO,
        val legacyKeystoreDirect: Boolean = false,
        val volumeSplitMiB: Int = 0,
        val lastBenchmarkEnvelopeMbps: Float = 0f,
        val lastBenchmarkKeystoreMbps: Float = 0f,
        val lastBenchmarkAtMs: Long = 0L,
    ) {
        val archiveBufferBytes: Int
            get() = when {
                uncappedSpeedMode -> Profile.LIGHTNING.archiveBufferBytes
                enabled -> profile.archiveBufferBytes
                else -> 512 * 1024
            }

        val deliveryBufferBytes: Int
            get() = when {
                uncappedSpeedMode -> Profile.LIGHTNING.deliveryBufferBytes
                enabled -> profile.deliveryBufferBytes
                else -> 512 * 1024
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
                    cpuCount.coerceIn(3, 4)
                } else {
                    (cpuCount / 2).coerceIn(2, 3)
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
        val rawDelivery = p.getString(KEY_DELIVERY_MODE, DeliveryMode.AUTO.name)
        val deliveryMode = runCatching { DeliveryMode.valueOf(rawDelivery.orEmpty()) }.getOrDefault(DeliveryMode.AUTO)
        val rawWorkers = p.getInt(KEY_WORKER_COUNT, 0)
        val clampedWorkers = if (rawWorkers <= 0) 0 else rawWorkers.coerceIn(MIN_WORKERS, MAX_WORKERS)
        return Snapshot(
            enabled = p.getBoolean(KEY_ENABLED, true),
            profile = profile,
            keepRecoveryCopies = p.getBoolean(KEY_KEEP_RECOVERY, true),
            configuredWorkerCount = clampedWorkers,
            uncappedSpeedMode = p.getBoolean(KEY_UNCAPPED_SPEED, false),
            skipPostReadbackVerify = p.getBoolean(KEY_SKIP_READBACK_VERIFY, false),
            directStreamToDestination = p.getBoolean(KEY_DIRECT_STREAM, true),
            deliveryMode = deliveryMode,
            legacyKeystoreDirect = p.getBoolean(KEY_LEGACY_KEYSTORE_DIRECT, false),
            volumeSplitMiB = p.getInt(KEY_VOLUME_SPLIT_MIB, 0).coerceAtLeast(0),
            lastBenchmarkEnvelopeMbps = p.getFloat(KEY_BENCH_ENVELOPE_MBPS, 0f),
            lastBenchmarkKeystoreMbps = p.getFloat(KEY_BENCH_KEYSTORE_MBPS, 0f),
            lastBenchmarkAtMs = p.getLong(KEY_BENCH_AT_MS, 0L),
        )
    }

    fun setEnabled(context: Context, enabled: Boolean) =
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()

    fun setProfile(context: Context, profile: Profile) =
        prefs(context).edit().putString(KEY_PROFILE, profile.name).apply()

    fun setKeepRecoveryCopies(context: Context, keep: Boolean) =
        prefs(context).edit().putBoolean(KEY_KEEP_RECOVERY, keep).apply()

    fun setWorkerCount(context: Context, count: Int) {
        val clamped = if (count <= 0) 0 else count.coerceIn(MIN_WORKERS, MAX_WORKERS)
        prefs(context).edit().putInt(KEY_WORKER_COUNT, clamped).apply()
    }

    fun setUncappedSpeedMode(context: Context, uncapped: Boolean) =
        prefs(context).edit().putBoolean(KEY_UNCAPPED_SPEED, uncapped).apply()

    fun setSkipPostReadbackVerify(context: Context, skip: Boolean) =
        prefs(context).edit().putBoolean(KEY_SKIP_READBACK_VERIFY, skip).apply()

    fun setDirectStreamToDestination(context: Context, direct: Boolean) =
        prefs(context).edit().putBoolean(KEY_DIRECT_STREAM, direct).apply()

    fun setDeliveryMode(context: Context, mode: DeliveryMode) =
        prefs(context).edit().putString(KEY_DELIVERY_MODE, mode.name).apply()

    fun setLegacyKeystoreDirect(context: Context, legacy: Boolean) =
        prefs(context).edit().putBoolean(KEY_LEGACY_KEYSTORE_DIRECT, legacy).apply()

    fun setVolumeSplitMiB(context: Context, splitMiB: Int) =
        prefs(context).edit().putInt(KEY_VOLUME_SPLIT_MIB, if (splitMiB <= 0) 0 else splitMiB.coerceIn(64, 4096)).apply()

    fun recordBenchmarkResult(context: Context, envelopeMbps: Float, keystoreMbps: Float) =
        prefs(context).edit()
            .putFloat(KEY_BENCH_ENVELOPE_MBPS, envelopeMbps)
            .putFloat(KEY_BENCH_KEYSTORE_MBPS, keystoreMbps)
            .putLong(KEY_BENCH_AT_MS, System.currentTimeMillis())
            .apply()

    fun resetToDefaults(context: Context) {
        prefs(context).edit()
            .putBoolean(KEY_ENABLED, true)
            .putString(KEY_PROFILE, Profile.FAST.name)
            .putBoolean(KEY_KEEP_RECOVERY, true)
            .putInt(KEY_WORKER_COUNT, 0)
            .putBoolean(KEY_UNCAPPED_SPEED, false)
            .putBoolean(KEY_SKIP_READBACK_VERIFY, false)
            .putBoolean(KEY_DIRECT_STREAM, true)
            .putString(KEY_DELIVERY_MODE, DeliveryMode.AUTO.name)
            .putBoolean(KEY_LEGACY_KEYSTORE_DIRECT, false)
            .putInt(KEY_VOLUME_SPLIT_MIB, 0)
            .apply()
    }

    /**
     * Resolves active worker count (strictly bounded 1..4) while respecting thermal & battery saver state.
     */
    fun resolveAdaptiveWorkerCount(context: Context): Int {
        val snap = snapshot(context)
        val base = snap.effectiveWorkerCount
        val pm = runCatching {
            context.applicationContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        }.getOrNull() ?: return base.coerceIn(MIN_WORKERS, MAX_WORKERS)

        var target = base
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val thermal = runCatching { pm.currentThermalStatus }.getOrDefault(android.os.PowerManager.THERMAL_STATUS_NONE)
            when {
                thermal >= android.os.PowerManager.THERMAL_STATUS_CRITICAL -> target = 1
                thermal >= android.os.PowerManager.THERMAL_STATUS_SEVERE -> target = target.coerceAtMost(2)
                thermal >= android.os.PowerManager.THERMAL_STATUS_MODERATE -> target = target.coerceAtMost(3)
            }
        }
        val powerSave = runCatching { pm.isPowerSaveMode }.getOrDefault(false)
        if (powerSave && !snap.uncappedSpeedMode) {
            target = target.coerceAtMost(2)
        }
        return target.coerceIn(MIN_WORKERS, MAX_WORKERS)
    }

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
            workerCount = resolveAdaptiveWorkerCount(context),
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
