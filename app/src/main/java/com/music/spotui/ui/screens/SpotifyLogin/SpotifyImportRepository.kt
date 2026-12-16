/*
 * EchoMusic (2026)
 * © Chartreux Westia — github.com/koiverse
 * GPL-3.0 License | Contributors: see git history
 * Do not remove or alter this notice. - Per GPL-3.0 Section 4 & Section 5
 */
package com.music.spotui.ui.screens.SpotifyLogin

import android.content.Context
import com.metrolist.spotify.Spotify
import com.metrolist.spotify.SpotifyAuth
import com.metrolist.spotify.models.SpotifyPlaylist
import com.metrolist.spotify.models.SpotifyTrack
import com.music.spotui.data.api.SpotifyTokenProvider
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.LocalPlaylist
import com.music.spotui.data.preferences.LocalPlaylistPref
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SpotifyImportSessionInfo(
    val isConnected: Boolean = false,
    val accountName: String? = null,
    val accountAvatarUrl: String? = null,
)

sealed interface SpotifyImportSource {
    val id: String
    val name: String
    val subtitle: String
    val trackCount: Int
    val thumbnailUrl: String?

    data class Playlist(
        override val id: String,
        override val name: String,
        val ownerName: String,
        override val trackCount: Int,
        override val thumbnailUrl: String?,
    ) : SpotifyImportSource {
        override val subtitle: String
            get() = if (ownerName.isNotBlank()) "$ownerName • $trackCount tracks" else "$trackCount tracks"
    }

    data class LikedSongs(
        override val trackCount: Int,
    ) : SpotifyImportSource {
        override val id: String = LIKED_SONGS_ID
        override val name: String = "Liked Songs"
        override val subtitle: String = "$trackCount saved Spotify tracks"
        override val thumbnailUrl: String? = null
    }

    companion object {
        const val LIKED_SONGS_ID = "__spotify_liked_songs__"
    }
}

data class SpotifyImportSummary(
    val playlistsImported: Int,
    val totalTracksImported: Int,
)

/**
 * Port of login.zip's SpotifyImportRepository adapted directly to SpotUI's `:spotify` client,
 * [SpotifySessionManager], and [LocalPlaylistPref].
 */
object SpotifyImportRepository {

    suspend fun restoreSession(context: Context): SpotifyImportSessionInfo = withContext(Dispatchers.IO) {
        val token = SpotifySessionManager.getValidAccessToken(context)
        val session = SpotifySessionManager.getSession(context)
        if (token.isNullOrBlank() || session == null) {
            return@withContext SpotifyImportSessionInfo(isConnected = false)
        }
        var name = session.accountName
        var avatar = session.accountAvatarUrl
        if (name.isNullOrBlank()) {
            val me = Spotify.me().getOrNull()
            if (me != null) {
                name = me.displayName ?: me.id
                avatar = me.images.firstOrNull()?.url
                SpotifySessionManager.saveSession(
                    context,
                    session.copy(accountName = name, accountAvatarUrl = avatar),
                )
            }
        }
        SpotifyImportSessionInfo(isConnected = true, accountName = name, accountAvatarUrl = avatar)
    }

    suspend fun connectWithCookies(
        context: Context,
        spDc: String,
        spKey: String = "",
    ): Result<SpotifyImportSessionInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val token = SpotifyAuth.fetchAccessToken(spDc, spKey).getOrThrow()
            Spotify.accessToken = token.accessToken
            val me = Spotify.me().getOrNull()
            val name = me?.displayName ?: me?.id ?: "Spotify User"
            val avatar = me?.images?.firstOrNull()?.url
            SpotifySessionManager.saveSession(
                context,
                SpotifySessionData(
                    spDc = spDc,
                    spKey = spKey.ifBlank { null },
                    accessToken = token.accessToken,
                    expiresAt = token.accessTokenExpirationTimestampMs,
                    accountName = name,
                    accountAvatarUrl = avatar,
                ),
            )
            SpotifyTokenProvider.signIn(context, spDc, spKey)
            SpotifyImportSessionInfo(isConnected = true, accountName = name, accountAvatarUrl = avatar)
        }
    }

    suspend fun logout(context: Context) {
        SpotifySessionManager.clearSession(context)
    }

    suspend fun loadSources(context: Context): Result<List<SpotifyImportSource>> = withContext(Dispatchers.IO) {
        runCatching {
            val token = SpotifySessionManager.getValidAccessToken(context)
                ?: error("Connect your Spotify account first")
            Spotify.accessToken = token
            val out = mutableListOf<SpotifyImportSource>()

            val liked = Spotify.likedSongs(limit = 1, offset = 0).getOrNull()
            if (liked != null && liked.total > 0) {
                out.add(SpotifyImportSource.LikedSongs(trackCount = liked.total))
            }

            val playlists = fetchAllPlaylists()
            playlists.forEach { pl ->
                out.add(
                    SpotifyImportSource.Playlist(
                        id = pl.id,
                        name = pl.name.ifBlank { "Untitled Playlist" },
                        ownerName = pl.owner?.displayName ?: pl.owner?.id.orEmpty(),
                        trackCount = pl.tracks?.total ?: 0,
                        thumbnailUrl = pl.images.firstOrNull()?.url,
                    ),
                )
            }
            out
        }
    }

    suspend fun addPlaylistByUrl(context: Context, url: String): Result<SpotifyImportSource.Playlist> =
        withContext(Dispatchers.IO) {
            runCatching {
                val id = parsePlaylistId(url) ?: error("Invalid Spotify playlist link or URI")
                val token = SpotifySessionManager.getValidAccessToken(context)
                    ?: error("Connect your Spotify account first")
                Spotify.accessToken = token
                val pl = Spotify.playlist(id).getOrThrow()
                SpotifyImportSource.Playlist(
                    id = pl.id.ifBlank { id },
                    name = pl.name.ifBlank { "Imported Spotify Playlist" },
                    ownerName = pl.owner?.displayName ?: pl.owner?.id.orEmpty(),
                    trackCount = pl.tracks?.total ?: 0,
                    thumbnailUrl = pl.images.firstOrNull()?.url,
                )
            }
        }

    suspend fun importSources(
        context: Context,
        sources: List<SpotifyImportSource>,
        onProgress: (label: String, fraction: Float) -> Unit,
    ): Result<SpotifyImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val token = SpotifySessionManager.getValidAccessToken(context)
                ?: error("Connect your Spotify account first")
            Spotify.accessToken = token
            var importedPlaylists = 0
            var importedTracks = 0
            val totalSources = sources.size.coerceAtLeast(1)

            sources.forEachIndexed { idx, source ->
                onProgress("Fetching ${source.name}…", idx.toFloat() / totalSources)
                val tracks = fetchAllTracks(source)
                val songs = tracks.mapIndexedNotNull { tIdx, tr ->
                    if (tr.name.isBlank()) return@mapIndexedNotNull null
                    val artists = tr.artists.joinToString(", ") { it.name }.ifBlank { "Unknown Artist" }
                    SongsModel(
                        id = ((tr.id.hashCode() and 0x7FFFFFFF).takeIf { it > 0 } ?: (tIdx + 1)),
                        title = tr.name,
                        album = tr.album?.name.orEmpty(),
                        singer = artists,
                        coverUri = tr.album?.images?.firstOrNull()?.url.orEmpty(),
                        url = "",
                        spotifyTrackId = tr.id,
                        explicit = tr.explicit,
                        durationMs = tr.durationMs,
                        artistIds = tr.artists.mapNotNull { it.id }.joinToString(","),
                    )
                }
                val pl = LocalPlaylist(
                    id = "spotify_import_${source.id}",
                    name = source.name,
                    coverUri = source.thumbnailUrl ?: songs.firstOrNull()?.coverUri.orEmpty(),
                    songs = songs,
                    syncedSpotifyId = if (source is SpotifyImportSource.Playlist) source.id else null,
                )
                LocalPlaylistPref.savePlaylist(context, pl)
                importedPlaylists++
                importedTracks += songs.size
                onProgress("Saved ${source.name} (${songs.size} tracks)", (idx + 1).toFloat() / totalSources)
            }
            SpotifyImportSummary(importedPlaylists, importedTracks)
        }
    }

    private suspend fun fetchAllPlaylists(): List<SpotifyPlaylist> {
        val result = mutableListOf<SpotifyPlaylist>()
        var offset = 0
        val limit = 50
        repeat(10) {
            val page = Spotify.myPlaylists(limit = limit, offset = offset).getOrNull() ?: return result
            result.addAll(page.items)
            if (page.items.size < limit || result.size >= page.total) return result
            offset += limit
        }
        return result
    }

    private suspend fun fetchAllTracks(source: SpotifyImportSource): List<SpotifyTrack> {
        val out = mutableListOf<SpotifyTrack>()
        var offset = 0
        val limit = 50
        repeat(20) {
            when (source) {
                is SpotifyImportSource.LikedSongs -> {
                    val page = Spotify.likedSongs(limit = limit, offset = offset).getOrNull() ?: return out
                    out.addAll(page.items.map { it.track })
                    if (page.items.size < limit || out.size >= page.total) return out
                }
                is SpotifyImportSource.Playlist -> {
                    val page = Spotify.playlistTracks(source.id, limit = limit, offset = offset).getOrNull() ?: return out
                    out.addAll(page.items.mapNotNull { it.track })
                    if (page.items.size < limit || out.size >= page.total) return out
                }
            }
            offset += limit
        }
        return out
    }

    fun parsePlaylistId(input: String): String? {
        val trimmed = input.trim()
        val uriMatch = Regex("""spotify:playlist:([A-Za-z0-9]+)""").find(trimmed)
        if (uriMatch != null) return uriMatch.groupValues[1]
        val urlMatch = Regex("""open\.spotify\.com/(?:intl-[a-z]+/)?playlist/([A-Za-z0-9]+)""").find(trimmed)
        if (urlMatch != null) return urlMatch.groupValues[1]
        return trimmed.takeIf { it.matches(Regex("[A-Za-z0-9]{15,32}")) }
    }
}
