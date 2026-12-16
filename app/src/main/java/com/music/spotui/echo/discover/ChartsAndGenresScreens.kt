package com.music.spotui.echo.discover

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.metrolist.innertube.YouTube
import com.metrolist.innertube.models.SongItem
import com.music.echo.metadata.cleaner.ApiText
import com.music.spotui.data.db.SpotUIDatabase
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingTokens
import com.music.spotui.ui.viewmodel.PlayerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ChartCountry(val code: String, val name: String)

object EchoChartCountries {
    val countries = listOf(
        ChartCountry("ZZ", "Worldwide"),
        ChartCountry("US", "United States"),
        ChartCountry("GB", "United Kingdom"),
        ChartCountry("CA", "Canada"),
        ChartCountry("IN", "India"),
        ChartCountry("JP", "Japan"),
        ChartCountry("KR", "South Korea"),
        ChartCountry("DE", "Germany"),
        ChartCountry("FR", "France"),
        ChartCountry("BR", "Brazil"),
        ChartCountry("MX", "Mexico"),
        ChartCountry("AU", "Australia"),
        ChartCountry("ES", "Spain"),
        ChartCountry("IT", "Italy"),
        ChartCountry("NL", "Netherlands"),
        ChartCountry("SE", "Sweden"),
        ChartCountry("PH", "Philippines"),
        ChartCountry("ID", "Indonesia"),
        ChartCountry("TR", "Turkey"),
        ChartCountry("NG", "Nigeria"),
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun EchoChartsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val playerViewModel: PlayerViewModel = hiltViewModel()

    var selectedCountry by remember { mutableStateOf(EchoChartCountries.countries.first()) }
    var chartSongs by remember { mutableStateOf<List<SongsModel>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(selectedCountry) {
        loading = true
        errorMsg = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val query = if (selectedCountry.code == "ZZ") "Top 100 global songs hits" else "Top 50 ${selectedCountry.name} music hits"
                val page = YouTube.search(query, YouTube.SearchFilter.FILTER_SONG).getOrNull()
                page?.items.orEmpty().filterIsInstance<SongItem>().take(50).mapIndexed { idx, s ->
                    val title = ApiText.clean(s.title)
                    val artist = ApiText.clean(s.artists.joinToString(", ") { it.name })
                    SongsModel(
                        id = (s.id.hashCode() and 0x7FFFFFFF).coerceAtLeast(1) + idx,
                        title = title,
                        album = ApiText.clean(s.album?.name.orEmpty()),
                        singer = artist,
                        coverUri = s.thumbnail,
                        url = "$title $artist",
                        durationMs = (s.duration ?: 0) * 1000,
                        explicit = s.explicit,
                    )
                }
            }.getOrElse {
                errorMsg = it.message ?: "Unable to load charts"
                emptyList()
            }
        }
        chartSongs = loaded
        loading = false
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Charts • ${selectedCountry.name}") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("charts_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(EchoChartCountries.countries, key = { it.code }) { country ->
                    FilterChip(
                        selected = selectedCountry.code == country.code,
                        onClick = { selectedCountry = country },
                        label = { Text(country.name) },
                        leadingIcon = if (country.code == "ZZ") {
                            { Icon(Icons.Rounded.Public, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        } else null,
                    )
                }
            }

            when {
                loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                chartSongs.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(errorMsg ?: "No chart entries returned for ${selectedCountry.name}")
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(chartSongs, key = { idx, s -> "${s.id}_$idx" }) { idx, song ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    playerViewModel.updateQueue(chartSongs)
                                    playerViewModel.updateSongState(song.coverUri, song.title, song.singer, true, song.id, idx, song.album)
                                    SongPlayer.playSong(song.url, context, "song/${song.id}")
                                },
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(
                                    text = "#${idx + 1}",
                                    fontFamily = NothingTokens.DotMatrixFont,
                                    fontSize = 18.sp,
                                    color = if (idx < 3) NothingTokens.Red else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.width(38.dp),
                                )
                                if (song.coverUri.isNotBlank()) {
                                    GlideImage(
                                        model = song.coverUri,
                                        contentDescription = song.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(song.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(song.singer, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                Icon(Icons.Rounded.TrendingUp, contentDescription = null, tint = Color(0xFF10B981), modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

data class MoodGenreTile(val title: String, val query: String, val colorA: Color, val colorB: Color)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MoodAndGenresScreen(
    onBack: () -> Unit,
    onOpenCategory: (genre: String, title: String) -> Unit,
) {
    val tiles = remember {
        listOf(
            MoodGenreTile("Chill & Lo-Fi", "chill lofi beats", Color(0xFF0EA5E9), Color(0xFF1E3A8A)),
            MoodGenreTile("Workout Energy", "workout pump hip hop edm", Color(0xFFEF4444), Color(0xFF7F1D1D)),
            MoodGenreTile("Focus & Study", "deep focus ambient piano", Color(0xFF10B981), Color(0xFF064E3B)),
            MoodGenreTile("Late Night Drive", "synthwave midnight drive", Color(0xFF8B5CF6), Color(0xFF312E81)),
            MoodGenreTile("Hip-Hop & Trap", "hip hop rap hits", Color(0xFFF59E0B), Color(0xFF78350F)),
            MoodGenreTile("Pop Anthems", "pop hits top songs", Color(0xFFEC4899), Color(0xFF831843)),
            MoodGenreTile("R&B & Soul", "modern r&b soul", Color(0xFF6366F1), Color(0xFF1E1B4B)),
            MoodGenreTile("Rock & Metal", "alternative rock classics", Color(0xFF64748B), Color(0xFF0F172A)),
            MoodGenreTile("Electronic & House", "melodic house electronic", Color(0xFF06B6D4), Color(0xFF164E63)),
            MoodGenreTile("Indie & Acoustic", "indie acoustic sessions", Color(0xFF84CC16), Color(0xFF365314)),
            MoodGenreTile("Jazz & Instrumental", "modern jazz instrumental", Color(0xFFD97706), Color(0xFF451A03)),
            MoodGenreTile("Party & Club", "club dance party hits", Color(0xFFD946EF), Color(0xFF581C87)),
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Moods & Genres") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("moods_back_btn")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyVerticalGrid(
            columns = GridCells.Adaptive(156.dp),
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(tiles, key = { it.title }) { tile ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(104.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Brush.linearGradient(listOf(tile.colorA, tile.colorB)))
                        .clickable { onOpenCategory(tile.query, tile.title) }
                        .padding(16.dp),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    Text(tile.title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PodcastsHubScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val dao = remember { SpotUIDatabase.getInstance(context).echoTasteDao() }
    val continueEpisodes by dao.observeContinueListening().collectAsStateWithLifecycle(initialValue = emptyList())
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Podcasts") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("podcasts_hub_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Podcast Playback Speed: ${"%.2fx".format(playbackSpeed)}", fontWeight = FontWeight.Bold)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(0.8f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)) { sp ->
                                FilterChip(
                                    selected = kotlin.math.abs(playbackSpeed - sp) < 0.05f,
                                    onClick = {
                                        playbackSpeed = sp
                                        SongPlayer.setPlaybackParameters(sp)
                                    },
                                    label = { Text("${sp}x") },
                                )
                            }
                        }
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Podcasts, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Continue Listening", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
            }

            if (continueEpisodes.isEmpty()) {
                item {
                    Text(
                        "Episodes you play from Search or Shows will automatically resume right where you left off here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(continueEpisodes, key = { it.episodeId }) { ep ->
                    val frac = if (ep.durationMs > 0L) (ep.positionMs.toFloat() / ep.durationMs).coerceIn(0f, 1f) else 0f
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(ep.episodeTitle, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(ep.showTitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            LinearProgressIndicator(progress = { frac }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp)))
                            Text("${ep.positionMs / 60_000}m / ${(ep.durationMs / 60_000).coerceAtLeast(1)}m", fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
