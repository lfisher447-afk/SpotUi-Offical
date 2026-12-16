package com.music.spotui.echo.discover

import android.widget.Toast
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.hilt.navigation.compose.hiltViewModel
import com.music.spotui.data.db.SpotUIDatabase
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.getListeningHistory
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.playback.FrequentPlayAutoCacheEngine
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingSectionHeader
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class NewReleaseItem(
    val id: String,
    val title: String,
    val artist: String,
    val releaseDate: String,
    val genre: String,
)

private val releaseRegions = listOf(
    "us" to "United States",
    "gb" to "United Kingdom",
    "jp" to "Japan",
    "kr" to "South Korea",
    "in" to "India",
    "de" to "Germany",
    "fr" to "France",
    "br" to "Brazil",
    "ca" to "Canada",
    "au" to "Australia",
)

/**
 * Echo New Releases & Regional Discovery Screen (NewReleaseScreen + AppleMusicScraper + SuggestionRegionSheet).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewReleasesScreen(
    onBack: () -> Unit,
    onOpenCategory: (genre: String, title: String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var region by remember { mutableStateOf("us") }
    var releases by remember { mutableStateOf<List<NewReleaseItem>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }

    fun loadRegion(code: String) {
        loading = true
        scope.launch {
            releases = withContext(Dispatchers.IO) {
                runCatching {
                    val url = "https://rss.applemarketingtools.com/api/v2/$code/music/most-played/25/albums.json"
                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 5000
                        readTimeout = 5000
                        setRequestProperty("User-Agent", "SpotUI-EchoReleases/1.0")
                    }
                    if (conn.responseCode !in 200..299) return@runCatching emptyList()
                    val root = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    val arr = root.optJSONObject("feed")?.optJSONArray("results") ?: return@runCatching emptyList()
                    (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        val genres = o.optJSONArray("genres")
                        val g = if (genres != null && genres.length() > 0) genres.getJSONObject(0).optString("name") else "Music"
                        NewReleaseItem(
                            id = o.optString("id", i.toString()),
                            title = o.optString("name"),
                            artist = o.optString("artistName"),
                            releaseDate = o.optString("releaseDate"),
                            genre = g,
                        )
                    }
                }.getOrDefault(emptyList())
            }
            loading = false
        }
    }

    LaunchedEffect(region) { loadRegion(region) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("New Releases & Drops", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("new_releases_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { loadRegion(region) }, modifier = Modifier.testTag("new_releases_refresh")) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(releaseRegions, key = { it.first }) { (code, name) ->
                        FilterChip(
                            selected = region == code,
                            onClick = { region = code },
                            label = { Text(name) },
                        )
                    }
                }
            }
            if (loading) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Text("Fetching regional new releases…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else {
                items(releases, key = { it.id }) { rel ->
                    NothingCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenCategory("${rel.title} ${rel.artist}", rel.title) },
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(rel.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${rel.artist} • ${rel.genre} • ${rel.releaseDate}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Explore release")
                        }
                    }
                }
            }
        }
    }
}

private enum class SmartAutoPlaylistTab(val label: String) {
    QUICK_PICKS("Quick Picks"),
    FORGOTTEN("Forgotten Favorites"),
    TOP_PLAYED("Top Played"),
    AUTO_CACHE("Auto-Cached (7d)"),
    BOTTOM("Least Played"),
}

/**
 * Echo Smart Auto-Playlists Hub:
 * Quick Picks, Forgotten Favorites (with Room-safe stable ID map — Echo Bug Fix #7),
 * Top Playlist, Cache Playlist (Frequent-Play 7-day Auto-Cache), and Bottom Playlist.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartAutoPlaylistsScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(SmartAutoPlaylistTab.QUICK_PICKS) }
    var tracks by remember { mutableStateOf<List<SongsModel>>(emptyList()) }

    LaunchedEffect(activeTab) {
        tracks = withContext(Dispatchers.IO) {
            val history = getListeningHistory(context)
            // Stable ID map prevents missing song-ID crashes across randomized queries (Echo Bug Fix #7)
            val byId = LinkedHashMap<String, SongsModel>()
            val counts = HashMap<String, Int>()
            val lastSeen = HashMap<String, Long>()
            history.forEach { h ->
                val key = "${h.title.lowercase()}|${h.singer.lowercase()}"
                counts[key] = (counts[key] ?: 0) + 1
                lastSeen[key] = maxOf(lastSeen[key] ?: 0L, h.ts)
                if (!byId.containsKey(key)) {
                    byId[key] = SongsModel(
                        id = h.songId,
                        title = h.title,
                        album = h.album,
                        singer = h.singer,
                        coverUri = h.image,
                        url = h.url,
                    )
                }
            }
            val now = System.currentTimeMillis()
            val daoStats = runCatching { SpotUIDatabase.getInstance(context).echoTasteDao().getTopPlayed(100) }.getOrDefault(emptyList())
            when (activeTab) {
                SmartAutoPlaylistTab.QUICK_PICKS -> byId.entries.sortedByDescending { (k, _) -> (counts[k] ?: 0) }.map { it.value }.take(30)
                SmartAutoPlaylistTab.FORGOTTEN -> byId.entries
                    .filter { (k, _) -> (counts[k] ?: 0) >= 2 && (now - (lastSeen[k] ?: now)) > 3L * 24 * 60 * 60 * 1000L }
                    .sortedBy { (k, _) -> lastSeen[k] ?: 0L }
                    .map { it.value }
                    .ifEmpty { byId.values.reversed().take(20) }
                SmartAutoPlaylistTab.TOP_PLAYED -> {
                    if (daoStats.isNotEmpty()) {
                        daoStats.mapIndexed { idx, s ->
                            SongsModel(
                                id = idx + 1,
                                title = s.title,
                                album = s.album,
                                singer = s.artist,
                                coverUri = s.coverUrl.orEmpty(),
                                url = "",
                            )
                        }
                    } else {
                        byId.entries.sortedByDescending { (k, _) -> counts[k] ?: 0 }.map { it.value }.take(40)
                    }
                }
                SmartAutoPlaylistTab.AUTO_CACHE -> {
                    FrequentPlayAutoCacheEngine.getEligibleAutoCacheCandidates(context).mapIndexed { idx, c ->
                        val matched = byId["${c.title.lowercase()}|${c.artist.lowercase()}"]
                        matched ?: SongsModel(id = idx + 1, title = c.title, album = "${c.completedPlaysIn7d} plays / 7d", singer = c.artist, coverUri = "", url = "")
                    }
                }
                SmartAutoPlaylistTab.BOTTOM -> byId.entries.sortedBy { (k, _) -> counts[k] ?: 0 }.map { it.value }.take(30)
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Smart Auto-Playlists", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("smart_auto_pl_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(SmartAutoPlaylistTab.entries, key = { it.name }) { tab ->
                        FilterChip(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            label = { Text(tab.label) },
                        )
                    }
                }
            }
            item {
                NothingSectionHeader(title = activeTab.label, trailing = "${tracks.size} TRACKS")
            }
            if (tracks.isEmpty()) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Play a few tracks to automatically build ${activeTab.label}.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } else {
                items(tracks, key = { "${it.id}_${it.title}_${it.singer}" }) { song ->
                    NothingCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (song.url.isNotBlank()) {
                                    val playable = tracks.filter { it.url.isNotBlank() }
                                    val idx = playable.indexOf(song).coerceAtLeast(0)
                                    playerViewModel.updateQueue(playable)
                                    playerViewModel.updateSongState(song.coverUri, song.title, song.singer, true, song.id, idx, song.album)
                                    SongPlayer.playSong(song.url, context, "song/${song.id}")
                                } else {
                                    Toast.makeText(context, "Search '${song.title}' to stream", Toast.LENGTH_SHORT).show()
                                }
                            },
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(song.singer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (activeTab == SmartAutoPlaylistTab.AUTO_CACHE) {
                                NothingStatusPill(label = "CACHED", active = true)
                            } else {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Play")
                            }
                        }
                    }
                }
            }
        }
    }
}
