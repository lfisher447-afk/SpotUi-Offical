package com.music.spotui.echo.taste

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import com.music.spotui.data.db.SpotUIDatabase
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.getListeningHistory
import com.music.spotui.data.preferences.LocalPlaylistPref
import com.music.spotui.data.preferences.getDownloadedSongs
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingTokens
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar

@Entity(tableName = "echo_song_play_stats")
data class SongPlayStatsEntity(
    @PrimaryKey val songId: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String? = null,
    val playCount: Int = 0,
    val completedPlays: Int = 0,
    val skipCount: Int = 0,
    val totalListenMs: Long = 0L,
    val lastPlayedAtMs: Long = System.currentTimeMillis(),
    val lastHourOfDay: Int = 12,
    val genreTag: String = "",
    val releaseYear: Int = 0,
)

@Entity(tableName = "echo_recommendation_exclusions")
data class RecommendationExclusionEntity(
    @PrimaryKey val targetId: String,
    val kind: String, // "SONG" or "ARTIST"
    val label: String,
    val reason: String = "NOT_INTERESTED", // "NOT_INTERESTED" or "LESS_LIKE_THIS"
    val createdAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "echo_taste_profile")
data class TasteProfileEntity(
    @PrimaryKey val id: Int = 1,
    val topArtistsCsv: String = "",
    val topGenresCsv: String = "",
    val peakHourOfDay: Int = 20,
    val totalListenMs: Long = 0L,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "echo_podcast_progress")
data class PodcastProgressEntity(
    @PrimaryKey val episodeId: String,
    val showId: String,
    val showTitle: String,
    val episodeTitle: String,
    val coverUrl: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Entity(tableName = "echo_recognition_history")
data class RecognitionHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String? = null,
    val matchedAtMs: Long = System.currentTimeMillis(),
)

@Dao
interface EchoTasteDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlayStats(stats: SongPlayStatsEntity)

    @Query("SELECT * FROM echo_song_play_stats WHERE songId = :songId LIMIT 1")
    suspend fun getPlayStats(songId: String): SongPlayStatsEntity?

    @Query("SELECT * FROM echo_song_play_stats ORDER BY totalListenMs DESC LIMIT :limit")
    suspend fun getTopPlayed(limit: Int = 100): List<SongPlayStatsEntity>

    @Query("SELECT * FROM echo_song_play_stats WHERE completedPlays >= 2 AND lastPlayedAtMs >= :sinceMs ORDER BY completedPlays DESC LIMIT :limit")
    suspend fun getAutoCacheCandidates(sinceMs: Long, limit: Int = 25): List<SongPlayStatsEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertExclusion(exclusion: RecommendationExclusionEntity)

    @Query("SELECT * FROM echo_recommendation_exclusions ORDER BY createdAtMs DESC")
    suspend fun getAllExclusions(): List<RecommendationExclusionEntity>

    @Query("DELETE FROM echo_recommendation_exclusions WHERE targetId = :targetId")
    suspend fun removeExclusion(targetId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveTasteProfile(profile: TasteProfileEntity)

    @Query("SELECT * FROM echo_taste_profile WHERE id = 1 LIMIT 1")
    suspend fun getTasteProfile(): TasteProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPodcastProgress(progress: PodcastProgressEntity)

    @Query("SELECT * FROM echo_podcast_progress WHERE completed = 0 ORDER BY updatedAtMs DESC LIMIT 30")
    fun observeContinueListening(): Flow<List<PodcastProgressEntity>>

    @Query("SELECT * FROM echo_podcast_progress ORDER BY updatedAtMs DESC LIMIT 50")
    suspend fun getAllPodcastProgress(): List<PodcastProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRecognition(entry: RecognitionHistoryEntity)

    @Query("SELECT * FROM echo_recognition_history ORDER BY matchedAtMs DESC LIMIT 100")
    fun observeRecognitionHistory(): Flow<List<RecognitionHistoryEntity>>

    @Query("DELETE FROM echo_recognition_history WHERE id = :id")
    suspend fun deleteRecognition(id: Long)
}

/**
 * Local Taste Engine ("Echo Brain"): tracks plays, completions, skips, exclusions,
 * frequent-play auto-cache eligibility, and builds personalized taste mixes without cloud tracking.
 */
object LocalTasteEngine {
    suspend fun recordPlay(
        context: Context,
        song: SongsModel,
        listenedMs: Long,
        completed: Boolean,
        skippedEarly: Boolean,
    ) = withContext(Dispatchers.IO) {
        runCatching {
            val dao = SpotUIDatabase.getInstance(context).echoTasteDao()
            val key = song.spotifyTrackId.ifBlank { "${song.title.lowercase()}|${song.singer.lowercase()}" }
            val existing = dao.getPlayStats(key)
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val updated = SongPlayStatsEntity(
                songId = key,
                title = song.title,
                artist = song.singer,
                album = song.album,
                coverUrl = song.coverUri.ifBlank { existing?.coverUrl },
                playCount = (existing?.playCount ?: 0) + 1,
                completedPlays = (existing?.completedPlays ?: 0) + if (completed) 1 else 0,
                skipCount = (existing?.skipCount ?: 0) + if (skippedEarly) 1 else 0,
                totalListenMs = (existing?.totalListenMs ?: 0L) + listenedMs.coerceAtLeast(0L),
                lastPlayedAtMs = System.currentTimeMillis(),
                lastHourOfDay = hour,
                genreTag = existing?.genreTag?.ifBlank { inferGenre(song.singer, song.title) } ?: inferGenre(song.singer, song.title),
                releaseYear = existing?.releaseYear ?: 0,
            )
            dao.upsertPlayStats(updated)
            rebuildProfile(dao)
        }
    }

    suspend fun excludeSong(context: Context, song: SongsModel, reason: String = "NOT_INTERESTED") = withContext(Dispatchers.IO) {
        runCatching {
            val dao = SpotUIDatabase.getInstance(context).echoTasteDao()
            val key = song.spotifyTrackId.ifBlank { song.title.lowercase() }
            dao.upsertExclusion(
                RecommendationExclusionEntity(
                    targetId = key,
                    kind = "SONG",
                    label = "${song.title} — ${song.singer}",
                    reason = reason,
                ),
            )
        }
    }

    suspend fun excludeArtist(context: Context, artistName: String) = withContext(Dispatchers.IO) {
        runCatching {
            val dao = SpotUIDatabase.getInstance(context).echoTasteDao()
            dao.upsertExclusion(
                RecommendationExclusionEntity(
                    targetId = "artist:${artistName.lowercase().trim()}",
                    kind = "ARTIST",
                    label = artistName.trim(),
                    reason = "BLOCKED_ARTIST",
                ),
            )
        }
    }

    suspend fun generateTasteMix(
        context: Context,
        mood: String,
        limit: Int = 25,
    ): List<SongsModel> = withContext(Dispatchers.IO) {
        val dao = SpotUIDatabase.getInstance(context).echoTasteDao()
        val exclusions = dao.getAllExclusions().map { it.targetId.lowercase() }.toSet()
        val stats = dao.getTopPlayed(120)
        val history = getListeningHistory(context).map { entry ->
            SongsModel(
                id = entry.songId,
                title = entry.title,
                album = entry.album,
                singer = entry.singer,
                coverUri = entry.image,
                url = entry.url,
            )
        }
        val downloaded = getDownloadedSongs(context)

        val merged = (history + downloaded).distinctBy { it.title.lowercase() + "|" + it.singer.lowercase() }
            .filterNot { song ->
                val idKey = song.spotifyTrackId.ifBlank { song.title.lowercase() }.lowercase()
                idKey in exclusions || "artist:${song.singer.lowercase().trim()}" in exclusions
            }

        val statsByKey = stats.associateBy { it.title.lowercase() + "|" + it.artist.lowercase() }
        val scored = merged.map { song ->
            val st = statsByKey[song.title.lowercase() + "|" + song.singer.lowercase()]
            var score = (st?.completedPlays ?: 1) * 15 - (st?.skipCount ?: 0) * 10
            val text = "${song.title} ${song.singer} ${song.album}".lowercase()
            when (mood.lowercase()) {
                "chill", "late night" -> if (listOf("night", "moon", "slow", "rain", "acoustic", "lo-fi", "chill").any { text.contains(it) }) score += 35
                "energy", "workout" -> if (listOf("run", "fire", "remix", "fast", "club", "beat", "power").any { text.contains(it) }) score += 35
                "focus" -> if (listOf("instrumental", "piano", "ambient", "study", "synth").any { text.contains(it) }) score += 35
                "discovery" -> score = 100 - (st?.playCount ?: 0) * 8
            }
            song to (score + (song.id % 11))
        }
        scored.sortedByDescending { it.second }.map { it.first }.take(limit)
    }

    private suspend fun rebuildProfile(dao: EchoTasteDao) {
        val top = dao.getTopPlayed(100)
        val artists = top.groupBy { it.artist }.entries.sortedByDescending { e -> e.value.sumOf { it.totalListenMs } }
            .map { it.key }.filter { it.isNotBlank() }.take(12)
        val genres = top.map { it.genreTag }.filter { it.isNotBlank() }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }.map { it.key }.take(8)
        val peakHour = top.groupingBy { it.lastHourOfDay }.eachCount().maxByOrNull { it.value }?.key ?: 20
        dao.saveTasteProfile(
            TasteProfileEntity(
                id = 1,
                topArtistsCsv = artists.joinToString(","),
                topGenresCsv = genres.joinToString(","),
                peakHourOfDay = peakHour,
                totalListenMs = top.sumOf { it.totalListenMs },
                updatedAtMs = System.currentTimeMillis(),
            ),
        )
    }

    fun inferGenre(artist: String, title: String): String {
        val text = "$artist $title".lowercase()
        return when {
            listOf("lofi", "lo-fi", "chill", "ambient").any { text.contains(it) } -> "Lo-Fi & Ambient"
            listOf("remix", "edm", "house", "techno", "synth", "dubstep").any { text.contains(it) } -> "Electronic"
            listOf("lil ", "travis", "drake", "kendrick", "kanye", "rap", "hip hop", "metro").any { text.contains(it) } -> "Hip-Hop & Rap"
            listOf("rock", "metal", "punk", "guitar", "band").any { text.contains(it) } -> "Rock & Alt"
            listOf("r&b", "soul", "weeknd", "sza", "frank ocean").any { text.contains(it) } -> "R&B & Soul"
            listOf("indie", "acoustic", "folk").any { text.contains(it) } -> "Indie & Acoustic"
            else -> "Pop & Modern"
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoTasteGenerateScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playerViewModel: PlayerViewModel = hiltViewModel()

    val moods = listOf("For You", "Late Night", "Energy", "Chill", "Focus", "Discovery")
    var selectedMood by remember { mutableStateOf("For You") }
    var generatedSongs by remember { mutableStateOf<List<SongsModel>>(emptyList()) }
    var profile by remember { mutableStateOf<TasteProfileEntity?>(null) }
    var showSaveDialog by remember { mutableStateOf(false) }

    fun regenerate(mood: String) {
        scope.launch {
            generatedSongs = LocalTasteEngine.generateTasteMix(context, mood)
            profile = withContext(Dispatchers.IO) {
                runCatching { SpotUIDatabase.getInstance(context).echoTasteDao().getTasteProfile() }.getOrNull()
            }
        }
    }

    LaunchedEffect(selectedMood) { regenerate(selectedMood) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Brain • Taste Mixes") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("taste_generate_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { regenerate(selectedMood) }, modifier = Modifier.testTag("taste_refresh_btn")) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Regenerate Mix")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("LOCAL TASTE ENGINE", fontFamily = NothingTokens.DotMatrixFont, fontSize = 14.sp)
                        }
                        val topGenres = profile?.topGenresCsv?.takeIf { it.isNotBlank() } ?: "Learning from your listens & library"
                        Text("Top Taste DNA: $topGenres", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            "100% on-device personalization • Skip-aware • Auto-caches your 7-day favorites",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(moods) { mood ->
                        FilterChip(
                            selected = selectedMood == mood,
                            onClick = { selectedMood = mood },
                            label = { Text(mood) },
                        )
                    }
                }
            }

            if (generatedSongs.isNotEmpty()) {
                item {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        NothingPillButton(
                            text = "Play Mix (${generatedSongs.size})",
                            icon = Icons.Rounded.PlayArrow,
                            onClick = {
                                val first = generatedSongs.first()
                                playerViewModel.updateQueue(generatedSongs)
                                playerViewModel.updateSongState(first.coverUri, first.title, first.singer, true, first.id, 0, first.album)
                                SongPlayer.playSong(first.url, context, "song/${first.id}")
                            },
                            modifier = Modifier.weight(1f).testTag("taste_play_mix_btn"),
                        )
                        NothingPillButton(
                            text = "Save Playlist",
                            icon = Icons.Rounded.PlaylistAdd,
                            accent = false,
                            onClick = { showSaveDialog = true },
                            modifier = Modifier.weight(1f).testTag("taste_save_playlist_btn"),
                        )
                    }
                }

                items(generatedSongs, key = { "${it.id}_${it.title}" }) { song ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val idx = generatedSongs.indexOf(song).coerceAtLeast(0)
                                playerViewModel.updateQueue(generatedSongs)
                                playerViewModel.updateSongState(song.coverUri, song.title, song.singer, true, song.id, idx, song.album)
                                SongPlayer.playSong(song.url, context, "song/${song.id}")
                            },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.singer, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            } else {
                item {
                    Text(
                        "Play or download a few tracks to seed your on-device Echo Brain taste mix.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
        }
    }

    if (showSaveDialog) {
        var name by remember { mutableStateOf("Echo $selectedMood Mix") }
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Create Playlist from Taste") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist Name") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val created = LocalPlaylistPref.createPlaylist(context, name.ifBlank { "Echo Mix" })
                    generatedSongs.forEach { LocalPlaylistPref.addSongToPlaylist(context, created.id, it) }
                    Toast.makeText(context, "Saved \"${created.name}\" (${generatedSongs.size} tracks)", Toast.LENGTH_SHORT).show()
                    showSaveDialog = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") } },
        )
    }
}
