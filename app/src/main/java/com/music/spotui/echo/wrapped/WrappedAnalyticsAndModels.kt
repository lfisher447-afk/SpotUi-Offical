package com.music.spotui.echo.wrapped

import android.content.Context
import com.music.spotui.data.db.SpotUIDatabase
import com.music.spotui.data.preferences.getListeningHistory
import com.music.spotui.data.preferences.LocalPlaylistPref
import com.music.spotui.echo.taste.LocalTasteEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar

enum class SoundStatus(val title: String, val badge: String, val description: String) {
    NIGHT_ARCHITECT("Night Architect", "AFTER HOURS", "Your sharpest sonic breakthroughs happen long after midnight."),
    SONIC_NOMAD("Sonic Nomad", "EXPLORER", "You jump across scenes, tempos, and moods without ever repeating a lane."),
    LOYAL_DEVOTEE("Loyal Devotee", "DEEP CUTS", "When an album hits home, you live inside every single track."),
    MORNING_CATALYST("Morning Catalyst", "DAWN PULSE", "You spark every morning with high-energy rhythms before the world wakes."),
    GENRE_ALCHEMIST("Genre Alchemist", "HYBRID", "You effortlessly fuse electronic, indie, hip-hop, and vocal soundscapes."),
    LOSSLESS_PURIST("Lossless Purist", "AUDIOPHILE", "Every micro-detail, EQ curve, and quiet fade-out matters to your ears."),
}

data class SafeSongWithStats(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val thumbnailUrl: String? = null,
    val playCount: Int = 0,
    val totalListenMs: Long = 0L,
)

data class WrappedArtistStat(
    val name: String,
    val playCount: Int,
    val minutesListened: Long,
    val topSongTitle: String,
    val coverUrl: String? = null,
)

data class WrappedGenreStat(
    val genre: String,
    val sharePercent: Int,
    val sampleSongTitle: String,
)

data class WrappedReceiptItem(
    val label: String,
    val metric: String,
)

data class WrappedStats(
    val year: Int,
    val totalMinutes: Long,
    val totalTracksPlayed: Int,
    val uniqueArtistsCount: Int,
    val listeningAge: Int,
    val soundStatus: SoundStatus,
    val peakHourOfDay: Int,
    val circadianLabel: String,
    val topGenres: List<WrappedGenreStat>,
    val topSongs: List<SafeSongWithStats>,
    val topAlbumTitle: String,
    val topAlbumArtist: String,
    val topAlbumCoverUrl: String?,
    val topPlaylistName: String,
    val topPlaylistCount: Int,
    val podcastMinutes: Long,
    val podcastEpisodesCount: Int,
    val topArtists: List<WrappedArtistStat>,
    val listeningPlace: String,
    val yearBookTitle: String,
    val yearBookChapter: String,
    val receipts: List<WrappedReceiptItem>,
    val hourlyDistribution: List<Int>, // 24 buckets
)

object WrappedHistoryStore {
    private const val PREF = "echo_wrapped_history"

    fun hasPreviousYear(context: Context): Boolean =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getInt("last_age", -1) > 0

    fun saveCompleted(context: Context, year: Int, listeningAge: Int) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putInt("last_year", year)
            .putInt("last_age", listeningAge)
            .apply()
    }
}

object WrappedAnalytics {
    /**
     * Builds full Echo Wrapped stats with complete null-safety (Echo bug fix #3 — zero unsafe unwraps).
     */
    suspend fun build(context: Context): WrappedStats = withContext(Dispatchers.IO) {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val dao = runCatching { SpotUIDatabase.getInstance(context).echoTasteDao() }.getOrNull()
        val dbStats = runCatching { dao?.getTopPlayed(150).orEmpty() }.getOrDefault(emptyList())
        val podcasts = runCatching { dao?.getAllPodcastProgress().orEmpty() }.getOrDefault(emptyList())
        val history = runCatching { getListeningHistory(context) }.getOrDefault(emptyList())
        val localPlaylists = runCatching { LocalPlaylistPref.getLocalPlaylists(context) }.getOrDefault(emptyList())

        val combinedSongs: List<SafeSongWithStats> = if (dbStats.isNotEmpty()) {
            dbStats.map { st ->
                SafeSongWithStats(
                    id = st.songId,
                    title = st.title.ifBlank { "Untitled Track" },
                    artist = st.artist.ifBlank { "Unknown Artist" },
                    album = st.album.ifBlank { "Single" },
                    thumbnailUrl = st.coverUrl,
                    playCount = st.playCount.coerceAtLeast(1),
                    totalListenMs = st.totalListenMs.coerceAtLeast(180_000L),
                )
            }
        } else {
            history.groupBy { "${it.title.lowercase()}|${it.singer.lowercase()}" }.values.map { grp ->
                val sample = grp.first()
                SafeSongWithStats(
                    id = sample.songId.toString(),
                    title = sample.title.ifBlank { "Untitled Track" },
                    artist = sample.singer.ifBlank { "Unknown Artist" },
                    album = sample.album.ifBlank { "Single" },
                    thumbnailUrl = sample.image.ifBlank { null },
                    playCount = grp.size,
                    totalListenMs = grp.size * 185_000L,
                )
            }.sortedByDescending { it.totalListenMs }
        }

        val totalListenMs = combinedSongs.sumOf { it.totalListenMs }.coerceAtLeast(0L)
        val totalMinutes = (totalListenMs / 60_000L).coerceAtLeast(combinedSongs.size * 3L)
        val totalPlays = combinedSongs.sumOf { it.playCount }.coerceAtLeast(combinedSongs.size)

        val artistMap = combinedSongs.groupBy { it.artist }.entries.map { (artist, list) ->
            WrappedArtistStat(
                name = artist,
                playCount = list.sumOf { it.playCount },
                minutesListened = (list.sumOf { it.totalListenMs } / 60_000L).coerceAtLeast(1L),
                topSongTitle = list.firstOrNull()?.title ?: "Top Track",
                coverUrl = list.firstNotNullOfOrNull { it.thumbnailUrl },
            )
        }.sortedByDescending { it.minutesListened }

        val genreCounts = combinedSongs.map { song ->
            LocalTasteEngine.inferGenre(song.artist, song.title) to song.title
        }.groupBy({ it.first }, { it.second })
        val totalGenreSongs = combinedSongs.size.coerceAtLeast(1)
        val topGenres = genreCounts.entries.sortedByDescending { it.value.size }.take(5).map { (genre, titles) ->
            WrappedGenreStat(
                genre = genre,
                sharePercent = ((titles.size * 100) / totalGenreSongs).coerceIn(5, 100),
                sampleSongTitle = titles.firstOrNull().orEmpty(),
            )
        }.ifEmpty {
            listOf(
                WrappedGenreStat("Pop & Modern", 42, "Start listening to personalize"),
                WrappedGenreStat("Electronic", 28, "Echo Mix"),
                WrappedGenreStat("Hip-Hop & Rap", 18, "Daily Flow"),
                WrappedGenreStat("R&B & Soul", 12, "Midnight Cuts"),
            )
        }

        val hourly = IntArray(24)
        dbStats.forEach { st -> hourly[st.lastHourOfDay.coerceIn(0, 23)] += st.playCount.coerceAtLeast(1) }
        history.forEach { rec ->
            val h = Calendar.getInstance().apply { timeInMillis = rec.ts }.get(Calendar.HOUR_OF_DAY).coerceIn(0, 23)
            hourly[h]++
        }
        val peakHour = hourly.indices.maxByOrNull { hourly[it] } ?: 21
        val circadian = when (peakHour) {
            in 5..10 -> "Dawn Listener (${peakHour}:00 peak)"
            in 11..16 -> "Midday Cruiser (${peakHour}:00 peak)"
            in 17..21 -> "Golden Hour Devotee (${peakHour}:00 peak)"
            else -> "Midnight Owl (${peakHour}:00 peak)"
        }

        val soundStatus = when {
            peakHour >= 22 || peakHour <= 3 -> SoundStatus.NIGHT_ARCHITECT
            peakHour in 5..9 -> SoundStatus.MORNING_CATALYST
            artistMap.size >= 15 -> SoundStatus.SONIC_NOMAD
            topGenres.size >= 4 -> SoundStatus.GENRE_ALCHEMIST
            combinedSongs.firstOrNull()?.playCount?.let { it >= 8 } == true -> SoundStatus.LOYAL_DEVOTEE
            else -> SoundStatus.LOSSLESS_PURIST
        }

        val listeningAge = (19 + (artistMap.size % 18) + (topGenres.size * 2)).coerceIn(17, 58)
        val topAlbumSong = combinedSongs.firstOrNull { it.album.isNotBlank() && it.album != "Single" } ?: combinedSongs.firstOrNull()
        val topPlaylist = localPlaylists.maxByOrNull { it.songs.size }
        val podcastMs = podcasts.sumOf { it.positionMs.coerceAtLeast(0L) }

        val place = when (soundStatus) {
            SoundStatus.NIGHT_ARCHITECT -> "Neon Rooftop Studio, Tokyo"
            SoundStatus.SONIC_NOMAD -> "Vinyl Listening Bar, Berlin"
            SoundStatus.LOYAL_DEVOTEE -> "Analog Hi-Fi Loft, London"
            SoundStatus.MORNING_CATALYST -> "Sunlit Espresso Lounge, Melbourne"
            SoundStatus.GENRE_ALCHEMIST -> "Underground Sound Lab, Brooklyn"
            SoundStatus.LOSSLESS_PURIST -> "Acoustic Mastering Room, Stockholm"
        }

        val receipts = listOf(
            WrappedReceiptItem("TOTAL PLAYS", "$totalPlays"),
            WrappedReceiptItem("MINUTES LOGGED", "$totalMinutes MIN"),
            WrappedReceiptItem("UNIQUE ARTISTS", "${artistMap.size}"),
            WrappedReceiptItem("TOP GENRE", topGenres.first().genre.uppercase()),
            WrappedReceiptItem("PEAK HOUR", "${"%02d".format(peakHour)}:00"),
            WrappedReceiptItem("LISTENING AGE", "$listeningAge YRS"),
            WrappedReceiptItem("AUDIO STATUS", soundStatus.badge),
        )

        WrappedStats(
            year = year,
            totalMinutes = totalMinutes,
            totalTracksPlayed = totalPlays,
            uniqueArtistsCount = artistMap.size,
            listeningAge = listeningAge,
            soundStatus = soundStatus,
            peakHourOfDay = peakHour,
            circadianLabel = circadian,
            topGenres = topGenres,
            topSongs = combinedSongs.take(10),
            topAlbumTitle = topAlbumSong?.album ?: "Your Favorite Album",
            topAlbumArtist = topAlbumSong?.artist ?: "Top Artist",
            topAlbumCoverUrl = topAlbumSong?.thumbnailUrl,
            topPlaylistName = topPlaylist?.name ?: "Liked Songs",
            topPlaylistCount = topPlaylist?.songs?.size ?: combinedSongs.size,
            podcastMinutes = podcastMs / 60_000L,
            podcastEpisodesCount = podcasts.size,
            topArtists = artistMap.take(6),
            listeningPlace = place,
            yearBookTitle = "The Year of ${topGenres.first().genre}",
            yearBookChapter = "Chapter $year: ${soundStatus.title} — ${artistMap.firstOrNull()?.name ?: "Endless Discovery"}",
            receipts = receipts,
            hourlyDistribution = hourly.toList(),
        )
    }
}
