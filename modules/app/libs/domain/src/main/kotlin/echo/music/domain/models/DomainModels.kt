package echo.music.domain.models

import kotlinx.serialization.Serializable

@Serializable
data class ArtistRef(
    val id: String,
    val name: String,
)

@Serializable
data class AlbumRef(
    val id: String,
    val title: String,
)

@Serializable
data class Song(
    val id: String,
    val title: String,
    val artists: List<ArtistRef> = emptyList(),
    val album: AlbumRef? = null,
    val durationMs: Long = 0L,
    val thumbnailUrl: String? = null,
    val explicit: Boolean = false,
    val liked: Boolean = false,
    val totalPlayTimeMs: Long = 0L,
    val isLocal: Boolean = false,
)

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    val description: String = "",
    val thumbnailUrl: String? = null,
    val songCount: Int = 0,
    val isEditable: Boolean = true,
)
