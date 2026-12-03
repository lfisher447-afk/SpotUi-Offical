package com.music.spotui.data.export

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Debug
import com.music.spotui.util.AppDiagnostics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Real-time memory pressure monitor and backpressure coordinator for NovaAc pipelines.
 *
 * Implements pause/resume hysteresis at 75% pause / 60% resume on ART JVM heap plus system
 * `ActivityManager.getMemoryInfo()`, `isLowRamDevice`, `Debug.getNativeHeapAllocatedSize()`, and
 * `onTrimMemory` callbacks so background exports never starve Jetpack Compose or Audio playback.
 */
object MemoryGuard {

    const val PAUSE_HEAP_FRACTION = 0.75f
    const val RESUME_HEAP_FRACTION = 0.60f

    private const val MIN_GC_HINT_INTERVAL_MS = 3_000L
    private const val TRIM_HOLD_MAX_MS = 2_500L

    data class MemorySnapshot(
        val jvmUsedBytes: Long,
        val jvmMaxBytes: Long,
        val jvmUsedFraction: Float,
        val systemAvailBytes: Long,
        val systemTotalBytes: Long,
        val systemLowMemory: Boolean,
        val isLowRamDevice: Boolean,
        val nativeHeapAllocatedBytes: Long,
        val nativePoolAllocatedBytes: Long,
        val isPaused: Boolean,
        val pauseReason: String = "",
    ) {
        val jvmUsedPct: Int get() = (jvmUsedFraction * 100f).toInt().coerceIn(0, 100)
        val jvmUsedMb: Float get() = jvmUsedBytes / (1024f * 1024f)
        val jvmMaxMb: Float get() = jvmMaxBytes / (1024f * 1024f)
        val nativePoolMb: Float get() = nativePoolAllocatedBytes / (1024f * 1024f)
    }

    private val pausedFlag = AtomicBoolean(false)
    private val systemTrimFlag = AtomicBoolean(false)
    private val systemTrimUntilMs = AtomicLong(0L)
    private val lastGcHintMs = AtomicLong(0L)

    @Volatile
    private var pauseFractionOverride: Float = PAUSE_HEAP_FRACTION

    @Volatile
    private var resumeFractionOverride: Float = RESUME_HEAP_FRACTION

    private val _state = MutableStateFlow(captureSnapshot(null))
    val state: StateFlow<MemorySnapshot> = _state.asStateFlow()

    /** Captures live JVM heap, native heap, native buffer pool, and system RAM telemetry. */
    fun captureSnapshot(context: Context? = null): MemorySnapshot {
        val rt = Runtime.getRuntime()
        val maxMem = rt.maxMemory().takeIf { it in 1L..Long.MAX_VALUE / 2 } ?: (512L * 1024L * 1024L)
        val totalMem = rt.totalMemory().coerceAtLeast(0L)
        val freeMem = rt.freeMemory().coerceAtLeast(0L)
        val usedMem = (totalMem - freeMem).coerceIn(0L, maxMem)
        val fraction = (usedMem.toDouble() / maxMem.toDouble()).toFloat().coerceIn(0f, 1f)

        var sysAvail = 0L
        var sysTotal = 0L
        var sysLow = false
        var lowRam = false
        if (context != null) {
            runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    val info = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(info)
                    sysAvail = info.availMem
                    sysTotal = info.totalMem
                    sysLow = info.lowMemory
                    lowRam = am.isLowRamDevice
                }
            }
        }

        val nativeHeap = runCatching { Debug.getNativeHeapAllocatedSize() }.getOrDefault(0L)
        val poolBytes = NativeNovaAc.getBufferPoolStats()?.activePoolBytes ?: 0L

        val now = System.currentTimeMillis()
        if (systemTrimFlag.get() && now >= systemTrimUntilMs.get()) {
            systemTrimFlag.set(false)
        }

        val trimActive = systemTrimFlag.get()
        val reason = when {
            trimActive -> "Android onTrimMemory critical pressure"
            sysLow -> "System low-memory flag active"
            pausedFlag.get() -> "JVM heap ${(fraction * 100f).toInt()}% (resume <= ${(resumeFractionOverride * 100f).toInt()}%)"
            else -> ""
        }

        return MemorySnapshot(
            jvmUsedBytes = usedMem,
            jvmMaxBytes = maxMem,
            jvmUsedFraction = fraction,
            systemAvailBytes = sysAvail,
            systemTotalBytes = sysTotal,
            systemLowMemory = sysLow,
            isLowRamDevice = lowRam,
            nativeHeapAllocatedBytes = nativeHeap,
            nativePoolAllocatedBytes = poolBytes,
            isPaused = pausedFlag.get() || trimActive || sysLow,
            pauseReason = reason,
        )
    }

    /** Evaluates current pause/resume state using hysteresis (75% pause, 60% resume). */
    fun evaluateShouldPause(context: Context? = null): Boolean {
        val snap = captureSnapshot(context)
        val currentlyPaused = pausedFlag.get()
        val nextPaused = if (currentlyPaused) {
            snap.jvmUsedFraction > resumeFractionOverride || snap.systemLowMemory || systemTrimFlag.get()
        } else {
            snap.jvmUsedFraction >= pauseFractionOverride || snap.systemLowMemory || systemTrimFlag.get()
        }

        if (nextPaused != currentlyPaused) {
            pausedFlag.set(nextPaused)
            NativeNovaAc.setAllActivePaused(nextPaused)
            if (nextPaused) {
                AppDiagnostics.warning(
                    "MemoryGuard",
                    "Paused NovaAc pipeline under memory pressure: heap=${snap.jvmUsedPct}% (${snap.jvmUsedMb.toInt()}/${snap.jvmMaxMb.toInt()} MiB), sysLow=${snap.systemLowMemory}",
                )
                requestGcHintIfRateLimited()
            } else {
                AppDiagnostics.info(
                    "MemoryGuard",
                    "Resumed NovaAc pipeline after memory recovery: heap=${snap.jvmUsedPct}%",
                )
            }
        }
        val updated = snap.copy(isPaused = nextPaused)
        _state.value = updated
        return nextPaused
    }

    /**
     * Blocks the calling background worker safely while memory pressure exceeds safe bounds,
     * waking on recovery or cancellation. Never spins CPU or triggers a GC storm.
     */
    fun awaitSafeMemoryWindow(
        context: Context? = null,
        shouldCancel: () -> Boolean = { false },
        onPauseChanged: ((Boolean, MemorySnapshot) -> Unit)? = null,
    ) {
        var wasPaused = false
        while (evaluateShouldPause(context)) {
            if (shouldCancel()) throw CancellationException("NovaAc export cancelled while waiting for memory headroom")
            val snap = _state.value
            if (!wasPaused) {
                wasPaused = true
                onPauseChanged?.invoke(true, snap)
            }
            requestGcHintIfRateLimited()
            Thread.sleep(60L)
        }
        if (wasPaused) {
            onPauseChanged?.invoke(false, _state.value)
        }
    }

    /** Notification from `MyApplication.onTrimMemory` or `onLowMemory`. */
    fun onTrimMemory(level: Int) {
        val critical = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
            level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE
        if (critical) {
            systemTrimUntilMs.set(System.currentTimeMillis() + TRIM_HOLD_MAX_MS)
            systemTrimFlag.set(true)
            pausedFlag.set(true)
            NativeNovaAc.setAllActivePaused(true)
            _state.value = captureSnapshot(null)
            AppDiagnostics.warning("MemoryGuard", "onTrimMemory(level=$level) temporarily paused NovaAc workers")
        }
    }

    /** Recommends bounded frame bytes (256 KiB .. 1 MiB) based on hardware RAM headroom. */
    fun recommendedFrameBytes(context: Context?, requestedFrameBytes: Int): Int {
        val snap = captureSnapshot(context)
        val maxSafe = when {
            snap.isLowRamDevice || snap.jvmMaxBytes <= 256L * 1024L * 1024L -> 256 * 1024
            snap.systemAvailBytes in 1L..(1024L * 1024L * 1024L) -> 512 * 1024
            else -> 1024 * 1024
        }
        return requestedFrameBytes.coerceIn(256 * 1024, maxSafe)
    }

    /** Clamps concurrent crypto/IO workers cleanly to 2..4 (1 only if explicitly chosen). */
    fun recommendedWorkerCount(context: Context?, requestedWorkers: Int): Int {
        val snap = captureSnapshot(context)
        val hardCap = if (snap.isLowRamDevice) 2 else 4
        return requestedWorkers.coerceIn(1, hardCap)
    }

    /** Test-only hook to exercise hysteresis deterministically in JVM unit tests. */
    internal fun setThresholdsForTesting(pauseFraction: Float, resumeFraction: Float) {
        pauseFractionOverride = pauseFraction.coerceIn(0.01f, 0.99f)
        resumeFractionOverride = resumeFraction.coerceIn(0.0f, pauseFractionOverride)
        if (!evaluateShouldPause(null)) {
            pausedFlag.set(false)
            systemTrimFlag.set(false)
        }
    }

    internal fun resetStateForTesting() {
        pauseFractionOverride = PAUSE_HEAP_FRACTION
        resumeFractionOverride = RESUME_HEAP_FRACTION
        pausedFlag.set(false)
        systemTrimFlag.set(false)
        systemTrimUntilMs.set(0L)
        _state.value = captureSnapshot(null)
    }

    private fun requestGcHintIfRateLimited() {
        val now = System.currentTimeMillis()
        val prev = lastGcHintMs.get()
        if (now - prev >= MIN_GC_HINT_INTERVAL_MS && lastGcHintMs.compareAndSet(prev, now)) {
            System.gc()
        }
    }
}
