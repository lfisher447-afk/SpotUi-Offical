package echo.music.iad1tya.artistvideo

import echo.music.iad1tya.canvas.AppleMusicArtistBackgroundProvider
import echo.music.iad1tya.canvas.CanvasArtwork
import echo.music.iad1tya.canvas.TidalCanvasProvider

data class ArtistVideo(
    val artistName: String,
    val videoUrl: String,
    val sourceTrackTitle: String? = null,
    val source: String = "",
)

/**
 * Resolves full-bleed motion hero backgrounds for Artist pages:
 * prefers Apple Music artist editorial motion, then Apple Music top song motion
 * (carrying the song name for the artist-page song chip), then Tidal canvas fallback.
 */
object ArtistVideoCanvasProvider {
    suspend fun resolveArtistBackground(
        artistName: String,
        topSongTitle: String? = null,
    ): ArtistVideo? {
        val apple = AppleMusicArtistBackgroundProvider.getByArtistName(artistName)
        val appleUrl = apple?.animatedUrl
        if (apple != null && !appleUrl.isNullOrBlank()) {
            return ArtistVideo(
                artistName = artistName,
                videoUrl = appleUrl,
                sourceTrackTitle = if (apple.source.contains("Song", ignoreCase = true)) apple.name else null,
                source = apple.source,
            )
        }
        if (!topSongTitle.isNullOrBlank()) {
            val tidal: CanvasArtwork? = TidalCanvasProvider.getBySongArtist(topSongTitle, artistName)
            val tidalUrl = tidal?.animatedUrl
            if (tidal != null && !tidalUrl.isNullOrBlank()) {
                return ArtistVideo(
                    artistName = artistName,
                    videoUrl = tidalUrl,
                    sourceTrackTitle = topSongTitle,
                    source = tidal.source,
                )
            }
        }
        return null
    }
}
