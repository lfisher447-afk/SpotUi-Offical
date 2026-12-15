package com.music.spotui.data.api

import android.content.Context
import com.metrolist.spotify.models.SpotifyPlaylist
import com.music.spotui.util.DevConsoleManager

object LibraryCatalogCache {
    @Volatile
    private var cachedList: List<SpotifyPlaylist>? = null

    @Volatile
    private var cachedSession: String? = null

    @Volatile
    private var loadedAtMs: Long = 0L

    @Synchronized
    fun invalidatePlaylist(context: Context, playlistId: String) {
        cachedList = null
        loadedAtMs = 0L
        DevConsoleManager.logPlaylistSync("Invalidated playlist catalog cache ($playlistId)")
    }

    @Synchronized
    fun peek(context: Context): List<SpotifyPlaylist>? {
        val currentSession = runCatching { SpotifySession.spDc(context) }.getOrNull()
        if (currentSession != null && cachedSession != null && currentSession != cachedSession) {
            cachedList = null
            cachedSession = null
            return null
        }
        return cachedList
    }

    @Synchronized
    fun playlistRemovalConfirmed(context: Context, session: String, clean: String) {
        if (cachedSession == null || cachedSession == session) {
            cachedList = cachedList?.filterNot { it.id == clean }
        }
        DevConsoleManager.logPlaylistSync("Removed playlist $clean from local catalog cache")
    }

    @Synchronized
    fun playlistsLoaded(context: Context, session: String, list: List<SpotifyPlaylist>) {
        cachedSession = session
        cachedList = list
        loadedAtMs = System.currentTimeMillis()
        DevConsoleManager.logPlaylistSync("Cached ${list.size} Spotify library playlists")
    }
}

// Cached entries are always Spotify playlists, identified by their Spotify id.
// These let SpotifySync.cachedPlaylistMembership read them without changing its logic.
internal val SpotifyPlaylist.isPlaylist: Boolean get() = true
internal val SpotifyPlaylist.spotifyId: String get() = id
