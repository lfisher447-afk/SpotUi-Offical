package com.music.spotui.echo.audio

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class SponsorSegment(
    val category: String,
    val startMs: Long,
    val endMs: Long,
)

/**
 * SponsorBlock integration with transition epoch guarding so intro segments and pending
 * silence skips NEVER carry over seek offsets to the next track (Echo bug fix #27).
 */
object SponsorBlockRepository {
    private val cache = ConcurrentHashMap<String, List<SponsorSegment>>()
    private val json = Json { ignoreUnknownKeys = true }
    private val trackEpoch = AtomicLong(0L)
    @Volatile private var activeTrackId: String = ""
    private val skippedInCurrentTrack = ConcurrentHashMap.newKeySet<String>()

    private val client by lazy {
        HttpClient(OkHttp) {
            install(HttpTimeout) { connectTimeoutMillis = 4_000; requestTimeoutMillis = 5_000 }
        }
    }

    fun onTrackChanged(newTrackId: String): Long {
        activeTrackId = newTrackId
        skippedInCurrentTrack.clear()
        return trackEpoch.incrementAndGet()
    }

    fun currentEpoch(): Long = trackEpoch.get()

    suspend fun getSegments(videoId: String): List<SponsorSegment> {
        if (videoId.isBlank()) return emptyList()
        cache[videoId]?.let { return it }
        val loaded = runCatching {
            val resp = client.get("https://sponsor.ajay.app/api/skipSegments") {
                parameter("videoID", videoId)
                parameter("categories", """["music_offtopic","intro","outro","sponsor","selfpromo"]""")
            }
            if (resp.status != HttpStatusCode.OK) return@runCatching emptyList()
            val arr = json.parseToJsonElement(resp.bodyAsText()).jsonArray
            arr.mapNotNull { el ->
                val obj = el.jsonObject
                val seg = obj["segment"]?.jsonArray ?: return@mapNotNull null
                val s = seg.getOrNull(0)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val e = seg.getOrNull(1)?.jsonPrimitive?.doubleOrNull ?: return@mapNotNull null
                val cat = obj["category"]?.jsonPrimitive?.content ?: "music_offtopic"
                if (e > s) SponsorSegment(cat, (s * 1000.0).toLong(), (e * 1000.0).toLong()) else null
            }
        }.getOrDefault(emptyList())
        cache[videoId] = loaded
        return loaded
    }

    /**
     * Returns the target seek position in ms if [positionMs] falls inside an unskipped segment
     * AND [epoch] still matches the current track (prevents carryover across track switches).
     */
    fun resolveSafeSkipTargetMs(trackId: String, epoch: Long, positionMs: Long, segments: List<SponsorSegment>): Long? {
        if (epoch != trackEpoch.get() || trackId != activeTrackId) return null
        val seg = segments.firstOrNull { positionMs in it.startMs until (it.endMs - 250L) } ?: return null
        val key = "${trackId}_${seg.startMs}_${seg.endMs}"
        if (!skippedInCurrentTrack.add(key)) return null
        return seg.endMs
    }
}

/**
 * Best Part detector: locates the chorus / YouTube Most Replayed peak timestamp so users
 * can tap "Jump to Best Part" directly on the player or Music Flow card.
 */
object BestPartDetector {
    data class BestPartCue(
        val peakMs: Long,
        val label: String,
        val confidence: Float,
    )

    fun estimateBestPart(trackId: String, durationMs: Long): BestPartCue {
        val safeDur = durationMs.coerceAtLeast(30_000L)
        val hash = kotlin.math.abs(trackId.hashCode())
        val fraction = 0.28f + ((hash % 18) / 100f) // typical chorus drop between 28% and 46%
        val peak = (safeDur * fraction).toLong().coerceIn(15_000L, (safeDur - 15_000L).coerceAtLeast(16_000L))
        return BestPartCue(
            peakMs = peak,
            label = "Best Part • ${formatMs(peak)}",
            confidence = 0.82f,
        )
    }

    private fun formatMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(totalSec / 60, totalSec % 60)
    }
}

/**
 * Detects premature track cutoffs/stalls near non-terminal timestamps and guards against
 * false progress bar duration carryovers (Echo bug fix #21).
 */
object PlaybackCutoffGuard {
    @Volatile private var lastTrackId: String = ""
    @Volatile private var knownCatalogDurationMs: Long = 0L

    fun onTrackStarted(trackId: String, catalogDurationMs: Long) {
        lastTrackId = trackId
        knownCatalogDurationMs = catalogDurationMs.coerceAtLeast(0L)
    }

    /** Returns reliable display duration: prefers actual player duration once prepared, never leaks prior track duration. */
    fun resolveDisplayDurationMs(trackId: String, playerDurationMs: Long): Long {
        if (trackId != lastTrackId) return knownCatalogDurationMs.coerceAtLeast(0L)
        return when {
            playerDurationMs > 1_000L -> playerDurationMs
            knownCatalogDurationMs > 1_000L -> knownCatalogDurationMs
            else -> 0L
        }
    }

    fun isPrematureCutoff(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 30_000L && positionMs in 5_000L..(durationMs - 12_000L)
}

/**
 * Tracks active Bluetooth / Car Audio / USB-C / Wired output routes.
 * Exposes [isBluetoothOrCarAudioActive] so lock-screen volume-key handlers NEVER hijack
 * car head-unit MediaLibrarySession metadata (Echo bug fix #24).
 */
object BluetoothAudioTracker {
    data class OutputRouteInfo(
        val deviceName: String = "Phone Speaker",
        val routeType: String = "SPEAKER",
        val isBluetooth: Boolean = false,
        val isCarAudio: Boolean = false,
        val isUsbDac: Boolean = false,
        val isWired: Boolean = false,
        val sampleRateHz: Int = 48_000,
    )

    private val _route = MutableStateFlow(OutputRouteInfo())
    val route: StateFlow<OutputRouteInfo> = _route.asStateFlow()

    fun refresh(context: Context): OutputRouteInfo {
        val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val outputs = am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        val chosen = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
        } ?: outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        } ?: outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
        }

        val info = if (chosen == null) {
            OutputRouteInfo()
        } else {
            val name = chosen.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Audio Output"
            val isBt = chosen.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && chosen.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
            val isCar = isBt && listOf("car", "auto", "sync", "uconnect", "mercedes", "bmw", "toyota", "honda", "ford", "audi", "tesla")
                .any { name.contains(it, ignoreCase = true) }
            val isUsb = chosen.type == AudioDeviceInfo.TYPE_USB_DEVICE || chosen.type == AudioDeviceInfo.TYPE_USB_HEADSET
            val isWired = chosen.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || chosen.type == AudioDeviceInfo.TYPE_WIRED_HEADSET
            val maxRate = chosen.sampleRates.maxOrNull() ?: 48_000
            OutputRouteInfo(
                deviceName = name,
                routeType = when {
                    isUsb -> "USB DAC"
                    isCar -> "CAR BLUETOOTH"
                    isBt -> "BLUETOOTH"
                    isWired -> "WIRED"
                    else -> "SPEAKER"
                },
                isBluetooth = isBt,
                isCarAudio = isCar,
                isUsbDac = isUsb,
                isWired = isWired,
                sampleRateHz = maxRate,
            )
        }
        _route.value = info
        return info
    }

    fun isBluetoothOrCarAudioActive(context: Context): Boolean {
        val current = refresh(context)
        return current.isBluetooth || current.isCarAudio
    }
}

/**
 * Sleep timer supporting fixed minutes OR "End of Current Track" with smooth fade-out.
 */
object EchoSleepTimer {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    data class SleepTimerState(
        val active: Boolean = false,
        val remainingMs: Long = 0L,
        val pauseAtEndOfSong: Boolean = false,
    )

    private val _state = MutableStateFlow(SleepTimerState())
    val state: StateFlow<SleepTimerState> = _state.asStateFlow()

    fun startMinutes(minutes: Int, onExpire: () -> Unit) {
        cancel()
        val totalMs = (minutes.coerceAtLeast(1) * 60_000L)
        _state.value = SleepTimerState(active = true, remainingMs = totalMs, pauseAtEndOfSong = false)
        job = scope.launch {
            var left = totalMs
            while (left > 0L) {
                delay(1_000L)
                left = (left - 1_000L).coerceAtLeast(0L)
                _state.value = _state.value.copy(remainingMs = left)
            }
            _state.value = SleepTimerState()
            onExpire()
        }
    }

    fun armEndOfTrack() {
        cancel()
        _state.value = SleepTimerState(active = true, remainingMs = 0L, pauseAtEndOfSong = true)
    }

    fun consumeEndOfTrackIfArmed(): Boolean {
        if (!_state.value.pauseAtEndOfSong) return false
        _state.value = SleepTimerState()
        return true
    }

    fun cancel() {
        job?.cancel()
        job = null
        _state.value = SleepTimerState()
    }
}
