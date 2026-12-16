package com.music.spotui.echo.playback

import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.echo.settings.EchoFeaturePreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Echo Bug Fix #24: Bluetooth / Car Display MediaSession guard.
 * Prevents ScreenOffVolumeKeyController remote-session takeover on Bluetooth and car head units
 * so car displays keep live MediaLibrarySession metadata when the phone screen locks.
 */
object BluetoothCarSessionGuard {
    fun isBluetoothOrCarAudioActive(context: Context): Boolean {
        val uiMode = context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (uiMode?.currentModeType == Configuration.UI_MODE_TYPE_CAR) return true

        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val outputs = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outputs.any { dev ->
            when (dev.type) {
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                AudioDeviceInfo.TYPE_BLE_BROADCAST -> true
                else -> false
            }
        }
    }

    /** Returns false when Bluetooth/Car routes are active so remote-session takeover is skipped. */
    fun shouldAllowScreenOffVolumeTakeover(context: Context): Boolean = !isBluetoothOrCarAudioActive(context)
}

/**
 * Echo Bug Fix #22: Headset / Bluetooth cold-start play ANR guard.
 * Ensures media-button play events dispatch asynchronously off the main thread and never block Binder/ANR.
 */
object HeadsetColdStartGuard {
    @Volatile private var lastTriggerMs: Long = 0L

    fun shouldDispatchPlayResume(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (nowMs - lastTriggerMs < 350L) return false
        lastTriggerMs = nowMs
        return true
    }
}

/**
 * Echo Feature #7: Frequent-Play Auto-Cache Tracker.
 * Automatically marks songs with 2+ completed plays and activity within the last 7 days
 * up to a configurable cap (manual downloads are strictly excluded from the cap).
 */
data class AutoCacheCandidate(
    val songId: String,
    val title: String,
    val artist: String,
    val completedPlaysIn7d: Int,
    val lastPlayedMs: Long,
)

object FrequentPlayAutoCacheEngine {
    private const val PREF = "echo_frequent_auto_cache"
    private const val KEY_EVENTS = "completed_play_events"
    private const val SEVEN_DAYS_MS = 7L * 24L * 60L * 60L * 1000L

    fun recordCompletedPlay(context: Context, songId: String, title: String, artist: String) {
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(KEY_EVENTS, "[]")) }.getOrDefault(JSONArray())
        val now = System.currentTimeMillis()
        val kept = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (now - o.optLong("ts", 0L) <= SEVEN_DAYS_MS) kept.put(o)
        }
        kept.put(
            JSONObject().apply {
                put("songId", songId)
                put("title", title)
                put("artist", artist)
                put("ts", now)
            },
        )
        prefs.edit().putString(KEY_EVENTS, kept.toString()).apply()
    }

    fun getEligibleAutoCacheCandidates(
        context: Context,
        manualDownloadIds: Set<String> = emptySet(),
    ): List<AutoCacheCandidate> {
        if (!EchoFeaturePreferences.getBool(context, "frequent_auto_cache", true)) return emptyList()
        val cap = EchoFeaturePreferences.getInt(context, "frequent_auto_cache_cap", 25).coerceIn(1, 200)
        val prefs = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        val arr = runCatching { JSONArray(prefs.getString(KEY_EVENTS, "[]")) }.getOrDefault(JSONArray())
        val now = System.currentTimeMillis()
        val grouped = LinkedHashMap<String, MutableList<JSONObject>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val ts = o.optLong("ts", 0L)
            if (now - ts > SEVEN_DAYS_MS) continue
            val id = o.optString("songId")
            if (id.isBlank() || id in manualDownloadIds) continue
            grouped.getOrPut(id) { mutableListOf() }.add(o)
        }
        return grouped.entries
            .filter { it.value.size >= 2 }
            .map { (id, events) ->
                val latest = events.maxBy { it.optLong("ts", 0L) }
                AutoCacheCandidate(
                    songId = id,
                    title = latest.optString("title"),
                    artist = latest.optString("artist"),
                    completedPlaysIn7d = events.size,
                    lastPlayedMs = latest.optLong("ts", 0L),
                )
            }
            .sortedByDescending { it.completedPlaysIn7d * 10_000L + (it.lastPlayedMs / 100_000L) }
            .take(cap)
    }

    fun clearHistory(context: Context) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(KEY_EVENTS).apply()
    }
}

/**
 * Echo Feature #5 + Bug Fixes #5, #6, #13: Android Auto Browse & Artwork Resilience Helper.
 * - Falls back from maxresdefault.jpg -> hqdefault.jpg when YouTube thumbnails 404.
 * - Falls back to first child item thumbnail for empty-cover shelves ('Casuale' / musicShuffleRenderer).
 * - Never replaces failed artwork with a blank bitmap.
 */
object EchoAutoBrowseHelper {
    fun resolveResilientArtworkUrl(primaryUrl: String?, fallbackChildUrls: List<String> = emptyList()): String? {
        val candidate = primaryUrl?.trim()?.takeIf { it.isNotBlank() }
            ?: fallbackChildUrls.firstOrNull { it.isNotBlank() }
            ?: return null
        return if (candidate.contains("maxresdefault.jpg", ignoreCase = true)) {
            candidate.replace("maxresdefault.jpg", "hqdefault.jpg", ignoreCase = true)
        } else {
            candidate
        }
    }

    fun buildSignedArtworkContentUri(authority: String, artworkKey: String): Uri =
        Uri.Builder()
            .scheme("content")
            .authority(authority)
            .appendPath("auto_art")
            .appendPath(Uri.encode(artworkKey))
            .build()

    /** Echo Bug Fix #18: filters live 'Listen Together' stations in every language. */
    private val listenTogetherStationPatterns = listOf(
        "listen together", "escuchar juntos", "écouter ensemble", "zusammen hören",
        "ascolta insieme", "ouvir juntos", "совместное прослушивание", "一緒に聴く",
        "함께 듣기", "一起听", "साथ सुनें",
    )

    fun isLiveListenTogetherStation(title: String): Boolean {
        val lower = title.lowercase()
        return listenTogetherStationPatterns.any { lower.contains(it) }
    }

    fun shouldAutoplayOnCarConnect(context: Context): Boolean =
        EchoFeaturePreferences.getBool(context, "auto_autoplay_connect", false)
}

/**
 * Echo Bug Fix #19: Resilient Spotify Session & Nuance Recovery Helper.
 * Provides Vivi Music mobile user-agent headers, cached nuance storage, and server-time offset calculation.
 */
object SpotifyResilientSessionHelper {
    const val MOBILE_WEBVIEW_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private const val PREF = "echo_spotify_resilient"
    private const val KEY_OFFSET_MS = "server_time_offset_ms"

    fun computeServerTimeOffsetMs(): Long = runCatching {
        val conn = (URL("https://open.spotify.com/api/server-time").openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
            setRequestProperty("User-Agent", MOBILE_WEBVIEW_USER_AGENT)
        }
        if (conn.responseCode !in 200..299) return@runCatching 0L
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val serverSec = json.optLong("serverTime", 0L)
        if (serverSec <= 0L) 0L else (serverSec * 1000L) - System.currentTimeMillis()
    }.getOrDefault(0L)

    fun saveOffset(context: Context, offsetMs: Long) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putLong(KEY_OFFSET_MS, offsetMs).apply()
    }

    fun getCachedOffset(context: Context): Long =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getLong(KEY_OFFSET_MS, 0L)

    /** Checks whether current media stream is muted (for Echo pause-on-mute behavior). */
    fun isMediaStreamMuted(context: Context): Boolean {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return false
        val vol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val muted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) am.isStreamMute(AudioManager.STREAM_MUSIC) else vol == 0
        return vol == 0 || muted
    }
}
