package com.music.spotui.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * SpotUIConfigStore (v2.5.7)
 * Centralized reactive configuration store for playback, offline mode, search quick-like,
 * video liking, logger behavior, and export preferences.
 */
class SpotUIConfigStore(context: Context) {
    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var isPodcastFilterEnabled: Boolean
        get() = prefs.getBoolean("podcast_filter", false)
        set(value) {
            prefs.edit().putBoolean("podcast_filter", value).apply()
            notifyUpdated()
        }

    var isExplicitContentBlocked: Boolean
        get() = prefs.getBoolean("block_explicit", false)
        set(value) {
            prefs.edit().putBoolean("block_explicit", value).apply()
            notifyUpdated()
        }

    var crossfadeDurationSeconds: Int
        get() = prefs.getInt("crossfade_sec", 0)
        set(value) {
            prefs.edit().putInt("crossfade_sec", value.coerceIn(0, 15)).apply()
            notifyUpdated()
        }

    var forceMaxBitrate: Boolean
        get() = prefs.getBoolean("max_bitrate", true)
        set(value) {
            prefs.edit().putBoolean("max_bitrate", value).apply()
            notifyUpdated()
        }

    var isOfflineOnlyMode: Boolean
        get() = prefs.getBoolean("offline_only_mode", false)
        set(value) {
            prefs.edit().putBoolean("offline_only_mode", value).apply()
            notifyUpdated()
        }

    var isSearchDirectLikeEnabled: Boolean
        get() = prefs.getBoolean("search_direct_like", true)
        set(value) {
            prefs.edit().putBoolean("search_direct_like", value).apply()
            notifyUpdated()
        }

    var isVideoLikedSupportEnabled: Boolean
        get() = prefs.getBoolean("video_liked_support", true)
        set(value) {
            prefs.edit().putBoolean("video_liked_support", value).apply()
            notifyUpdated()
        }

    var isAutoFaultWatchdogEnabled: Boolean
        get() = prefs.getBoolean("auto_fault_watchdog", true)
        set(value) {
            prefs.edit().putBoolean("auto_fault_watchdog", value).apply()
            notifyUpdated()
        }

    var exportWorkerThreadsOverride: Int
        get() = prefs.getInt("export_worker_threads", 0).coerceIn(0, 32)
        set(value) {
            prefs.edit().putInt("export_worker_threads", value.coerceIn(0, 32)).apply()
            notifyUpdated()
        }

    fun snapshotSummary(): String =
        "offline=$isOfflineOnlyMode, directLike=$isSearchDirectLikeEnabled, videoLike=$isVideoLikedSupportEnabled, watchdog=$isAutoFaultWatchdogEnabled, workers=${if (exportWorkerThreadsOverride == 0) "auto" else exportWorkerThreadsOverride}"

    companion object {
        const val PREFS_NAME = "spotui_config_store"

        private val _configRevision = MutableStateFlow(0)
        val configRevision: StateFlow<Int> = _configRevision.asStateFlow()

        private fun notifyUpdated() {
            _configRevision.value = _configRevision.value + 1
        }
    }
}
