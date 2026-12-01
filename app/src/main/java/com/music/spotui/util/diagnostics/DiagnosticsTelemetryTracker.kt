package com.music.spotui.util.diagnostics

import android.content.Context
import android.os.Build
import android.webkit.WebView
import androidx.media3.common.Player
import com.metrolist.spotify.Spotify
import com.music.spotui.BuildConfig
import com.music.spotui.audio.AudioEffectController
import com.music.spotui.data.preferences.getDnsPreset
import com.music.spotui.data.preferences.getUpdateRepoUrl
import com.music.spotui.di.SongPlayer
import com.music.spotui.ui.screens.SpotifyLogin.module.AuthWebStudioEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.eclipse.Mrbean.client.MrbeanDownloadClient
import org.eclipse.Mrbean.client.MrbeanNovaAcController
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * High-resolution circular telemetry tracker + live network endpoint & storage I/O prober.
 */
object DiagnosticsTelemetryTracker {
    private const val MAX_SAMPLES = 90

    data class TelemetrySnapshot(
        val heapUsedMb: Float = 0f,
        val heapMaxMb: Float = 1f,
        val heapPercent: Int = 0,
        val activeThreads: Int = 0,
        val exoStateLabel: String = "IDLE",
        val bufferPct: Int = 0,
        val sessionId: Int = 0,
        val swDspActive: Boolean = false,
        val hwFxActive: Boolean = false,
        val novaAcWorkers: Int = 0,
        val novaAcUncapped: Boolean = false,
        val mrbeanDlKbps: Float = 0f,
        val lastApiRttMs: Float = 0f,
        val spot429CooldownSec: Long = 0L,
        val spotTop429Sec: Long = 0L,
        val webViewTotalRequests: Int = 0,
        val webViewBlockedRequests: Int = 0,
        val webViewProvider: String = "Unknown",
        val sampledAtMs: Long = 0L,
    )

    data class TelemetrySeries(
        val heapUsedMb: List<Float> = emptyList(),
        val threadCount: List<Float> = emptyList(),
        val dlSpeedKbps: List<Float> = emptyList(),
        val apiRttMs: List<Float> = emptyList(),
        val bufferPercent: List<Float> = emptyList(),
    )

    data class EndpointProbeResult(
        val id: String,
        val name: String,
        val url: String,
        val reachable: Boolean,
        val statusCode: Int,
        val latencyMs: Long,
        val note: String,
    )

    data class StorageBenchmarkResult(
        val testSizeMb: Int,
        val writeMbPerSec: Double,
        val readMbPerSec: Double,
        val writeMs: Long,
        val readMs: Long,
        val internalFreeMb: Long,
    )

    private val lock = Any()
    private val heapSamples = ArrayDeque<Float>(MAX_SAMPLES)
    private val threadSamples = ArrayDeque<Float>(MAX_SAMPLES)
    private val dlSamples = ArrayDeque<Float>(MAX_SAMPLES)
    private val rttSamples = ArrayDeque<Float>(MAX_SAMPLES)
    private val bufferSamples = ArrayDeque<Float>(MAX_SAMPLES)

    @Volatile
    private var latestRecordedRttMs: Float = 0f

    private val _snapshot = MutableStateFlow(TelemetrySnapshot())
    val snapshot: StateFlow<TelemetrySnapshot> = _snapshot.asStateFlow()

    private val _series = MutableStateFlow(TelemetrySeries())
    val series: StateFlow<TelemetrySeries> = _series.asStateFlow()

    private val probeClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(6, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun recordApiRtt(rttMs: Long) {
        val clamped = rttMs.coerceIn(1L, 30_000L).toFloat()
        latestRecordedRttMs = clamped
        synchronized(lock) {
            appendCapped(rttSamples, clamped)
            emitSeriesLocked()
        }
    }

    fun sampleNow(context: Context): TelemetrySnapshot {
        val appCtx = context.applicationContext
        val rt = Runtime.getRuntime()
        val maxMb = (rt.maxMemory() / (1024f * 1024f)).coerceAtLeast(1f)
        val usedMb = ((rt.totalMemory() - rt.freeMemory()) / (1024f * 1024f)).coerceAtLeast(0f)
        val heapPct = ((usedMb / maxMb) * 100f).toInt().coerceIn(0, 100)
        val threads = Thread.activeCount().coerceAtLeast(1)

        val playerTel = runCatching { SongPlayer.telemetrySnapshot(appCtx) }.getOrNull()
        val exoLabel = when (playerTel?.playbackState) {
            Player.STATE_IDLE -> "IDLE"
            Player.STATE_BUFFERING -> "BUFFER"
            Player.STATE_READY -> "READY"
            Player.STATE_ENDED -> "ENDED"
            else -> "IDLE"
        }
        val bufPct = (playerTel?.bufferedPercentage ?: 0).coerceIn(0, 100)
        val caps = AudioEffectController.capabilityReport()
        val novaSnap = runCatching { MrbeanNovaAcController.snapshot(appCtx) }.getOrNull()
        val dlKbps = (MrbeanDownloadClient.throughputBytesPerSec.value / 1024f).coerceAtLeast(0f)

        val now = System.currentTimeMillis()
        val g429 = ((Spotify.globalRateLimitUntilMs - now) / 1000L).coerceAtLeast(0L)
        val t429 = ((Spotify.meTopRateLimitUntilMs - now) / 1000L).coerceAtLeast(0L)

        val webStudio = AuthWebStudioEngine.state.value
        val wvProvider = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { WebView.getCurrentWebViewPackage()?.packageName ?: "System WebView" }.getOrDefault("System WebView")
        } else {
            "Legacy WebView"
        }

        val snap = TelemetrySnapshot(
            heapUsedMb = usedMb,
            heapMaxMb = maxMb,
            heapPercent = heapPct,
            activeThreads = threads,
            exoStateLabel = exoLabel,
            bufferPct = bufPct,
            sessionId = playerTel?.sessionId ?: caps.sessionId,
            swDspActive = playerTel?.softwareDspActive ?: caps.softwareDspAttached,
            hwFxActive = playerTel?.hardwareEqActive ?: caps.equalizerAvailable,
            novaAcWorkers = novaSnap?.effectiveWorkerCount ?: 0,
            novaAcUncapped = novaSnap?.uncappedSpeedMode ?: false,
            mrbeanDlKbps = dlKbps,
            lastApiRttMs = latestRecordedRttMs,
            spot429CooldownSec = g429,
            spotTop429Sec = t429,
            webViewTotalRequests = webStudio.totalRequests,
            webViewBlockedRequests = webStudio.blockedRequests,
            webViewProvider = wvProvider,
            sampledAtMs = now,
        )
        _snapshot.value = snap

        synchronized(lock) {
            appendCapped(heapSamples, usedMb)
            appendCapped(threadSamples, threads.toFloat())
            appendCapped(dlSamples, dlKbps)
            appendCapped(rttSamples, latestRecordedRttMs)
            appendCapped(bufferSamples, bufPct.toFloat())
            emitSeriesLocked()
        }
        return snap
    }

    fun resetSeries() {
        synchronized(lock) {
            heapSamples.clear()
            threadSamples.clear()
            dlSamples.clear()
            rttSamples.clear()
            bufferSamples.clear()
            _series.value = TelemetrySeries()
        }
    }

    suspend fun probeAllEndpoints(context: Context): List<EndpointProbeResult> = withContext(Dispatchers.IO) {
        val repoUrl = getUpdateRepoUrl(context).trim().trimEnd('/').removeSuffix(".git")
        val ownerRepo = repoUrl.substringAfter("github.com/", "SpotUi-Offical/SpotUI")
            .split("/").filter { it.isNotBlank() }.take(2).joinToString("/")
            .ifBlank { "SpotUi-Offical/SpotUI" }
        val dohName = getDnsPreset(context).displayName

        val targets = listOf(
            Triple("connectivity", "Google 204 ($dohName)", "https://clients3.google.com/generate_204"),
            Triple("spotify_gql", "Spotify Web GraphQL", "https://api-partner.spotify.com/"),
            Triple("spotify_auth", "Spotify Accounts", "https://accounts.spotify.com/"),
            Triple("yt_innertube", "YouTube Music", "https://music.youtube.com/"),
            Triple("lrclib", "LRCLIB Lyrics API", "https://lrclib.net/api/get?artist_name=test&track_name=test"),
            Triple("github_api", "GitHub Releases ($ownerRepo)", "https://api.github.com/repos/$ownerRepo/releases/latest"),
        )

        coroutineScope {
            targets.map { (id, name, url) ->
                async { probeSingle(id, name, url) }
            }.awaitAll()
        }
    }

    private fun probeSingle(id: String, name: String, url: String): EndpointProbeResult {
        val start = System.currentTimeMillis()
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "SpotUI/${BuildConfig.VERSION_NAME}")
                .build()
            probeClient.newCall(req).execute().use { resp ->
                val ms = (System.currentTimeMillis() - start).coerceAtLeast(1L)
                recordApiRtt(ms)
                EndpointProbeResult(
                    id = id,
                    name = name,
                    url = url,
                    reachable = resp.code in 200..499,
                    statusCode = resp.code,
                    latencyMs = ms,
                    note = "HTTP ${resp.code} (${resp.protocol.name})",
                )
            }
        }.getOrElse { err ->
            val ms = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            EndpointProbeResult(
                id = id,
                name = name,
                url = url,
                reachable = false,
                statusCode = -1,
                latencyMs = ms,
                note = err.message?.take(60) ?: err.javaClass.simpleName,
            )
        }
    }

    suspend fun runStorageBenchmark(context: Context, sizeMb: Int = 8): StorageBenchmarkResult = withContext(Dispatchers.IO) {
        val clampedMb = sizeMb.coerceIn(2, 16)
        val benchFile = File(context.cacheDir, "spotui_io_bench_${System.currentTimeMillis()}.tmp")
        val chunk = ByteArray(256 * 1024) { 0x5A }
        val totalChunks = clampedMb * 4

        val wStart = System.currentTimeMillis()
        FileOutputStream(benchFile).use { fos ->
            repeat(totalChunks) { fos.write(chunk) }
            fos.fd.sync()
        }
        val wMs = (System.currentTimeMillis() - wStart).coerceAtLeast(1L)

        val rBuf = ByteArray(256 * 1024)
        val rStart = System.currentTimeMillis()
        FileInputStream(benchFile).use { fis ->
            while (fis.read(rBuf) != -1) {
                // drain benchmark stream
            }
        }
        val rMs = (System.currentTimeMillis() - rStart).coerceAtLeast(1L)
        runCatching { benchFile.delete() }

        val wMbps = clampedMb / (wMs / 1000.0)
        val rMbps = clampedMb / (rMs / 1000.0)
        val freeMb = context.cacheDir.usableSpace / (1024L * 1024L)
        StorageBenchmarkResult(
            testSizeMb = clampedMb,
            writeMbPerSec = wMbps,
            readMbPerSec = rMbps,
            writeMs = wMs,
            readMs = rMs,
            internalFreeMb = freeMb,
        )
    }

    private fun appendCapped(queue: ArrayDeque<Float>, value: Float) {
        while (queue.size >= MAX_SAMPLES) queue.removeFirst()
        queue.addLast(value)
    }

    private fun emitSeriesLocked() {
        _series.value = TelemetrySeries(
            heapUsedMb = heapSamples.toList(),
            threadCount = threadSamples.toList(),
            dlSpeedKbps = dlSamples.toList(),
            apiRttMs = rttSamples.toList(),
            bufferPercent = bufferSamples.toList(),
        )
    }
}
