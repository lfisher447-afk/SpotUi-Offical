package echo.music.domain.repositories

import echo.music.domain.models.Playlist
import echo.music.domain.models.Song
import kotlinx.coroutines.flow.Flow

interface SongRepository {
    fun getSong(id: String): Flow<Song?>
    fun getLikedSongs(): Flow<List<Song>>
    fun getRecentlyPlayed(limit: Int = 50): Flow<List<Song>>
    suspend fun updateLiked(id: String, liked: Boolean)
    suspend fun incrementPlayTime(id: String, durationMs: Long)
}

interface PlaylistRepository {
    fun getAllPlaylists(): Flow<List<Playlist>>
    fun getPlaylistSongs(playlistId: String): Flow<List<Song>>
    suspend fun addSongToPlaylist(playlistId: String, songId: String)
    suspend fun removeSongFromPlaylist(playlistId: String, songId: String)
}
