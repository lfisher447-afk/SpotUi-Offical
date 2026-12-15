package com.music.spotui.data.api

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

object SavedTrackLibrary {
    private const val PREFS_NAME = "spotui_saved_library_tracks"
    private const val KEY_MAP = "playlist_track_map"
    private val playlistTracks = ConcurrentHashMap<String, MutableSet<String>>()
    @Volatile
    private var loaded = false

    data class Mutation(
        val playlistId: String,
        val trackId: String,
        val saved: Boolean,
        val previousPresent: Boolean,
    )

    fun ensureLoaded(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_MAP, null)
            if (!raw.isNullOrBlank()) {
                runCatching {
                    val obj = JSONObject(raw)
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val plId = keys.next()
                        val arr = obj.optJSONArray(plId) ?: continue
                        val set = ConcurrentHashMap.newKeySet<String>()
                        for (i in 0 until arr.length()) {
                            arr.optString(i).takeIf { it.isNotBlank() }?.let(set::add)
                        }
                        playlistTracks[plId] = set
                    }
                }
            }
            loaded = true
        }
    }

    fun containsTrack(context: Context, playlistId: String, trackId: String): Boolean {
        ensureLoaded(context)
        return playlistTracks[playlistId]?.contains(trackId) == true
    }

    fun trackIdsForPlaylist(context: Context, playlistId: String): Set<String> {
        ensureLoaded(context)
        return playlistTracks[playlistId]?.toSet().orEmpty()
    }

    fun optimistic(context: Context, playlistId: String, trackId: String, saved: Boolean): Mutation {
        ensureLoaded(context)
        val set = playlistTracks.computeIfAbsent(playlistId) { ConcurrentHashMap.newKeySet() }
        val prev = set.contains(trackId)
        if (saved) set.add(trackId) else set.remove(trackId)
        persist(context)
        return Mutation(playlistId, trackId, saved, prev)
    }

    fun settle(
        mutation: Mutation,
        playlistId: String,
        trackId: String,
        saved: Boolean,
        accepted: Boolean,
        context: Context? = null,
    ) {
        val set = playlistTracks.computeIfAbsent(playlistId) { ConcurrentHashMap.newKeySet() }
        if (accepted) {
            if (saved) set.add(trackId) else set.remove(trackId)
        } else {
            // Rollback optimistic mutation if rejected
            if (mutation.previousPresent) set.add(trackId) else set.remove(trackId)
        }
        if (context != null) persist(context)
    }

    fun created(context: Context, playlistId: String, name: String, tracks: Set<String>) {
        ensureLoaded(context)
        val set = ConcurrentHashMap.newKeySet<String>().apply { addAll(tracks) }
        playlistTracks[playlistId] = set
        persist(context)
    }

    private fun persist(context: Context) {
        runCatching {
            val root = JSONObject()
            for ((plId, tracks) in playlistTracks) {
                root.put(plId, JSONArray(tracks.toList()))
            }
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_MAP, root.toString())
                .apply()
        }
    }
}
