package com.music.spotui.data.preferences

import android.content.Context
import android.net.Uri
import com.music.spotui.data.entity.SongsModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

/**
 * Backwards-compatible ID helpers + full [SongsModel] persistence store for
 * tracks, YouTube videos, podcasts, and offline-liked items.
 */
object LocalLikedSongsStore {
    private const val LEGACY_PREF = "LikedSongs"
    private const val FULL_PREF = "LocalLikedSongs"
    private val lock = Any()

    private val _likedRevision = MutableStateFlow(0)
    val likedRevision: StateFlow<Int> = _likedRevision.asStateFlow()

    fun bumpRevision() {
        _likedRevision.value = _likedRevision.value + 1
    }

    fun extractYouTubeVideoId(url: String): String? {
        if (url.isBlank()) return null
        val trimmed = url.trim()
        if (trimmed.startsWith("yt:")) {
            return trimmed.removePrefix("yt:").substringBefore('|').takeIf { it.isNotBlank() }
        }
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val host = parsed.host.orEmpty().lowercase()
        return when {
            host.contains("youtu.be") -> parsed.lastPathSegment?.takeIf { it.isNotBlank() }
            host.contains("youtube.com") -> {
                parsed.getQueryParameter("v")?.takeIf { it.isNotBlank() }
                    ?: parsed.pathSegments.takeIf { it.size >= 2 && (it[0] == "shorts" || it[0] == "embed" || it[0] == "live") }?.get(1)
            }
            else -> null
        }
    }

    fun canonicalLikedKey(song: SongsModel): String {
        val spId = song.spotifyTrackId.trim()
        if (spId.isNotBlank()) return "spotify:track:$spId"
        val ytId = extractYouTubeVideoId(song.url)
        if (!ytId.isNullOrBlank()) return "video:$ytId"
        if (song.isVideo || song.mediaType.equals("video", ignoreCase = true)) {
            return "video_id:${song.id}"
        }
        return "song:${song.id}"
    }

    private fun allLookupKeys(song: SongsModel): List<String> = buildList {
        add(canonicalLikedKey(song))
        if (song.id != 0) add(song.id.toString())
        if (song.spotifyTrackId.isNotBlank()) {
            add("spotify:track:${song.spotifyTrackId.trim()}")
            add(song.spotifyTrackId.trim())
        }
        extractYouTubeVideoId(song.url)?.let { yt ->
            add("video:$yt")
            add("yt:$yt")
        }
    }.distinct()

    fun isSongLiked(context: Context, song: SongsModel): Boolean {
        val appCtx = context.applicationContext
        val legacy = appCtx.getSharedPreferences(LEGACY_PREF, Context.MODE_PRIVATE)
        val full = appCtx.getSharedPreferences(FULL_PREF, Context.MODE_PRIVATE)
        return allLookupKeys(song).any { k ->
            full.contains(k) || legacy.contains(k)
        }
    }

    fun addLikedSong(context: Context, song: SongsModel) {
        val appCtx = context.applicationContext
        val canonicalKey = canonicalLikedKey(song)
        val payload = encodeSong(song)
        synchronized(lock) {
            val legacyEditor = appCtx.getSharedPreferences(LEGACY_PREF, Context.MODE_PRIVATE).edit()
            if (song.id != 0) legacyEditor.putString(song.id.toString(), song.id.toString())
            legacyEditor.putString(canonicalKey, canonicalKey)
            legacyEditor.apply()

            appCtx.getSharedPreferences(FULL_PREF, Context.MODE_PRIVATE).edit()
                .putString(canonicalKey, payload)
                .apply()
        }
        bumpRevision()
    }

    fun removeLikedSong(context: Context, song: SongsModel) {
        val appCtx = context.applicationContext
        val keys = allLookupKeys(song)
        synchronized(lock) {
            val legacyEditor = appCtx.getSharedPreferences(LEGACY_PREF, Context.MODE_PRIVATE).edit()
            val fullEditor = appCtx.getSharedPreferences(FULL_PREF, Context.MODE_PRIVATE).edit()
            keys.forEach { k ->
                legacyEditor.remove(k)
                fullEditor.remove(k)
            }
            legacyEditor.apply()
            fullEditor.apply()
        }
        bumpRevision()
    }

    fun getLocallyLikedSongs(context: Context): List<SongsModel> {
        val appCtx = context.applicationContext
        val full = appCtx.getSharedPreferences(FULL_PREF, Context.MODE_PRIVATE)
        val parsed = full.all.values.mapNotNull { raw ->
            (raw as? String)?.let { decodeSong(it) }
        }
        return parsed.distinctBy { canonicalLikedKey(it) }
    }

    fun encodeSong(song: SongsModel): String = JSONObject().apply {
        put("id", song.id)
        put("title", song.title)
        put("album", song.album)
        put("singer", song.singer)
        put("coverUri", song.coverUri)
        put("url", song.url)
        put("spotifyTrackId", song.spotifyTrackId)
        put("explicit", song.explicit)
        put("durationMs", song.durationMs)
        put("artistIds", song.artistIds)
        put("mediaType", song.mediaType)
        put("isVideo", song.isVideo)
    }.toString()

    fun decodeSong(json: String): SongsModel? = runCatching {
        val o = JSONObject(json)
        val mediaType = o.optString("mediaType", "track").ifBlank { "track" }
        val isVideo = o.optBoolean("isVideo", mediaType.equals("video", ignoreCase = true))
        SongsModel(
            id = o.getInt("id"),
            title = o.getString("title"),
            album = o.optString("album"),
            singer = o.getString("singer"),
            coverUri = o.optString("coverUri"),
            url = o.getString("url"),
            spotifyTrackId = o.optString("spotifyTrackId"),
            explicit = o.optBoolean("explicit", false),
            durationMs = o.optInt("durationMs", 0),
            artistIds = o.optString("artistIds", ""),
            mediaType = if (isVideo) "video" else mediaType,
            isVideo = isVideo,
        )
    }.getOrNull()
}

fun addLikedSongId(context: Context, songId: String) {
    if (songId.isBlank()) return
    val sharedPreferences = context.applicationContext.getSharedPreferences("LikedSongs", Context.MODE_PRIVATE)
    sharedPreferences.edit().putString(songId, songId).apply()
    LocalLikedSongsStore.bumpRevision()
}

fun removeLikedSongId(context: Context, songId: String) {
    if (songId.isBlank()) return
    val appCtx = context.applicationContext
    appCtx.getSharedPreferences("LikedSongs", Context.MODE_PRIVATE).edit().remove(songId).apply()
    val fullPrefs = appCtx.getSharedPreferences("LocalLikedSongs", Context.MODE_PRIVATE)
    val matchingKeys = fullPrefs.all.entries.mapNotNull { (k, v) ->
        val decodedId = (v as? String)?.let { LocalLikedSongsStore.decodeSong(it)?.id?.toString() }
        if (k == songId || decodedId == songId) k else null
    }
    if (matchingKeys.isNotEmpty()) {
        val editor = fullPrefs.edit()
        matchingKeys.forEach { editor.remove(it) }
        editor.apply()
    }
    LocalLikedSongsStore.bumpRevision()
}

fun isSongLiked(context: Context, songId: String): Boolean {
    if (songId.isBlank()) return false
    val appCtx = context.applicationContext
    val legacy = appCtx.getSharedPreferences("LikedSongs", Context.MODE_PRIVATE)
    if (legacy.contains(songId)) return true
    val full = appCtx.getSharedPreferences("LocalLikedSongs", Context.MODE_PRIVATE)
    return full.contains(songId) || full.contains("song:$songId") || full.contains("video_id:$songId")
}

fun getLikedSongIds(context: Context): Set<Int> {
    val sharedPreferences = context.applicationContext.getSharedPreferences("LikedSongs", Context.MODE_PRIVATE)
    val legacyIds = sharedPreferences.all.keys.mapNotNull { it.toIntOrNull() }
    val localIds = LocalLikedSongsStore.getLocallyLikedSongs(context).map { it.id }
    return (legacyIds + localIds).toSet()
}

fun getSongsByIds(songIds: Set<Int>, songs: List<SongsModel>): List<SongsModel> {
    return songs.filter { song -> song.id in songIds }
}