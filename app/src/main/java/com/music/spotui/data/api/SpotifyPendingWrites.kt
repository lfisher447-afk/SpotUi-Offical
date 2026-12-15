package com.music.spotui.data.api

import android.content.Context
import com.metrolist.spotify.Spotify
import com.music.spotui.util.DevConsoleManager
import org.json.JSONArray
import org.json.JSONObject

data class PendingWriteEntry(
    val kind: String,
    val target: String,
    val trackId: String? = null,
    val track: String = trackId.orEmpty(),
    val saved: Boolean = true,
    val session: String = "",
    val queuedAtMs: Long = System.currentTimeMillis(),
)

/**
 * Executes real Spotify Web Player mutations (like/unlike track, save/follow album & artist,
 * add/remove playlist tracks, add/remove playlist from library) and persists failed/offline
 * mutations for automatic retry on next flush.
 */
object SpotifyPendingWrites {
    private const val PREFS_NAME = "spotui_spotify_pending_writes"
    private const val KEY_QUEUE = "pending_queue_json"
    private val queueLock = Any()

    suspend fun enqueue(
        context: Context,
        kind: String,
        target: String,
        trackId: String? = null,
        saved: Boolean = true,
        expectedSession: String? = null,
    ): Boolean {
        val app = context.applicationContext
        val currentSession = SpotifySession.spDc(app)
        if (!expectedSession.isNullOrBlank() && expectedSession != currentSession) {
            DevConsoleManager.logPlaylistSync(
                "Skipped stale write ($kind:$target) due to session change",
                DevConsoleManager.LogLevel.WARNING,
            )
            return false
        }

        val entry = PendingWriteEntry(
            kind = kind,
            target = target,
            trackId = trackId,
            track = trackId.orEmpty(),
            saved = saved,
            session = currentSession.orEmpty(),
        )

        val tokenReady = runCatching { SpotifyTokenProvider.ensureToken(app) }.getOrDefault(false)
        if (tokenReady && executeRemoteWrite(app, entry)) {
            removeMatchingQueued(app, entry)
            com.music.spotui.sync.OwnLibraryChanges.changed("spotify_$kind", target)
            return true
        }

        upsertQueued(app, entry)
        DevConsoleManager.logPlaylistSync(
            "Queued offline/retry write ($kind:$target saved=$saved)",
            DevConsoleManager.LogLevel.WARNING,
        )
        return false
    }

    suspend fun flushPendingWrites(context: Context): Int {
        val app = context.applicationContext
        val currentSession = SpotifySession.spDc(app).orEmpty()
        val pending = entries(app)
        if (pending.isEmpty()) return 0
        if (!runCatching { SpotifyTokenProvider.ensureToken(app) }.getOrDefault(false)) return 0

        var flushed = 0
        val remaining = mutableListOf<PendingWriteEntry>()
        for (item in pending) {
            if (item.session.isNotBlank() && currentSession.isNotBlank() && item.session != currentSession) {
                continue // discard writes from old account
            }
            if (executeRemoteWrite(app, item)) {
                flushed++
            } else {
                remaining.add(item)
            }
        }
        saveQueue(app, remaining)
        if (flushed > 0) {
            com.music.spotui.sync.OwnLibraryChanges.changed("spotify_flush_$flushed")
        }
        return flushed
    }

    private suspend fun executeRemoteWrite(context: Context, entry: PendingWriteEntry): Boolean {
        return runCatching {
            when (entry.kind) {
                "track", "album", "artist" -> {
                    val uri = "spotify:${entry.kind}:${entry.target}"
                    if (entry.saved) {
                        Spotify.addToLibrary(listOf(uri)).getOrThrow()
                    } else {
                        Spotify.removeFromLibrary(listOf(uri)).getOrThrow()
                    }
                    DevConsoleManager.logPlaylistSync("Spotify ${entry.kind} ${if (entry.saved) "saved" else "removed"}: ${entry.target}")
                    true
                }
                "playlist" -> {
                    val tr = entry.track.ifBlank { entry.trackId.orEmpty() }
                    if (tr.isBlank()) return@runCatching false
                    val uri = "spotify:track:$tr"
                    if (entry.saved) {
                        Spotify.addTracksToPlaylist(entry.target, listOf(uri)).getOrThrow()
                        DevConsoleManager.logPlaylistSync("Added track $tr to Spotify playlist ${entry.target}")
                    } else {
                        val uidMatches = mutableListOf<Spotify.PlaylistItemRef>()
                        var offset = 0
                        while (true) {
                            val page = Spotify.playlistTracks(entry.target, limit = 100, offset = offset).getOrThrow()
                            page.items.forEach { item ->
                                val itemId = item.track?.id?.let(SpotifySync::cleanTrackId)
                                val itemUriId = item.track?.uri?.let(SpotifySync::cleanTrackId)
                                val uid = item.uid?.takeIf { it.isNotBlank() }
                                if ((itemId == tr || itemUriId == tr) && uid != null) {
                                    uidMatches += Spotify.PlaylistItemRef(uri = uri, uid = uid)
                                }
                            }
                            val next = page.offset + page.limit.coerceAtLeast(1)
                            if (next <= offset || next >= page.total) break
                            offset = next
                        }
                        if (uidMatches.isNotEmpty()) {
                            Spotify.removeTracksFromPlaylist(entry.target, uidMatches).getOrThrow()
                            DevConsoleManager.logPlaylistSync("Removed track $tr (${uidMatches.size} ref) from playlist ${entry.target}")
                        } else {
                            DevConsoleManager.logPlaylistSync("Track $tr already absent in playlist ${entry.target}")
                        }
                    }
                    true
                }
                "playlist_library" -> {
                    val userId = Spotify.me().getOrNull()?.id.orEmpty()
                    if (userId.isBlank()) return@runCatching false
                    Spotify.setPlaylistInLibrary(userId, entry.target, entry.saved).getOrThrow()
                    DevConsoleManager.logPlaylistSync("Spotify library playlist ${entry.target} saved=${entry.saved}")
                    true
                }
                else -> false
            }
        }.onFailure { err ->
            DevConsoleManager.logPlaylistSync(
                "Spotify write error (${entry.kind}:${entry.target}): ${err.message}",
                DevConsoleManager.LogLevel.WARNING,
            )
        }.getOrDefault(false)
    }

    suspend fun removePlaylistConfirmed(context: Context, session: String?, target: String) {
        val app = context.applicationContext
        SpotifyTokenProvider.ensureToken(app)
        val userId = Spotify.me().getOrNull()?.id.orEmpty()
        require(userId.isNotBlank()) { "Unable to resolve Spotify user ID" }
        SpotifySync.writePlaylistMembership(
            context = app,
            session = session.orEmpty(),
            userId = userId,
            playlistId = target,
            saved = false,
        )
        removeMatchingQueued(app, PendingWriteEntry(kind = "playlist_library", target = target, saved = false))
    }

    fun entries(context: Context): List<PendingWriteEntry> = synchronized(queueLock) {
        val raw = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_QUEUE, null)
            ?: return emptyList()
        runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val trackId = o.optString("trackId").takeIf { it.isNotBlank() }
                    add(
                        PendingWriteEntry(
                            kind = o.optString("kind"),
                            target = o.optString("target"),
                            trackId = trackId,
                            track = o.optString("track", trackId.orEmpty()),
                            saved = o.optBoolean("saved", true),
                            session = o.optString("session", ""),
                            queuedAtMs = o.optLong("queuedAtMs", System.currentTimeMillis()),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun desired(context: Context, kind: String, target: String): Boolean? =
        entries(context).lastOrNull { it.kind == kind && it.target == target }?.saved

    private fun upsertQueued(context: Context, entry: PendingWriteEntry) {
        synchronized(queueLock) {
            val current = entries(context).filterNot {
                it.kind == entry.kind && it.target == entry.target && it.track == entry.track
            }.toMutableList()
            current.add(entry)
            saveQueue(context, current)
        }
    }

    private fun removeMatchingQueued(context: Context, entry: PendingWriteEntry) {
        synchronized(queueLock) {
            val filtered = entries(context).filterNot {
                it.kind == entry.kind && it.target == entry.target && it.track == entry.track
            }
            saveQueue(context, filtered)
        }
    }

    private fun saveQueue(context: Context, list: List<PendingWriteEntry>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("kind", item.kind)
                    put("target", item.target)
                    put("trackId", item.trackId.orEmpty())
                    put("track", item.track)
                    put("saved", item.saved)
                    put("session", item.session)
                    put("queuedAtMs", item.queuedAtMs)
                },
            )
        }
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_QUEUE, arr.toString())
            .apply()
    }
}
