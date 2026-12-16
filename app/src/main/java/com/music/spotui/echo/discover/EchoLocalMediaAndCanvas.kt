package com.music.spotui.echo.discover

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.widget.Toast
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.bumptech.glide.integration.compose.ExperimentalGlideComposeApi
import com.bumptech.glide.integration.compose.GlideImage
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.ui.viewmodel.PlayerViewModel
import echo.music.iad1tya.applecanvas.AppleMusicCanvasProvider
import echo.music.iad1tya.artistvideo.ArtistVideo
import echo.music.iad1tya.artistvideo.ArtistVideoCanvasProvider
import echo.music.iad1tya.canvas.CanvasArtwork
import echo.music.iad1tya.echomusiccanvas.EchoMusicCanvasProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Echo Odesli / Song.link universal cross-platform share link resolver.
 */
object OdesliShareHelper {
    suspend fun resolveUniversalLink(trackUrlOrQuery: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = trackUrlOrQuery.trim()
            if (trimmed.isBlank()) return@runCatching null
            val targetUrl = if (trimmed.startsWith("http")) {
                trimmed
            } else {
                "https://open.spotify.com/search/${URLEncoder.encode(trimmed, "UTF-8")}"
            }
            val api = "https://api.song.link/v1-alpha.1/links?url=${URLEncoder.encode(targetUrl, "UTF-8")}"
            val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "SpotUI-EchoOdesli/1.0")
            }
            if (conn.responseCode !in 200..299) return@runCatching null
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            json.optString("pageUrl").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    fun shareTrackUniversal(context: Context, title: String, artist: String, resolvedUrl: String?) {
        val text = buildString {
            append("$title — $artist")
            if (!resolvedUrl.isNullOrBlank()) append("\n$resolvedUrl")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Share Track via Echo Odesli"))
    }
}

/**
 * On-device MediaStore audio scanner (Echo Local Media Hub).
 */
object LocalMediaScanner {
    suspend fun scanDeviceAudio(context: Context, minDurationMs: Long = 15_000L): List<SongsModel> =
        withContext(Dispatchers.IO) {
            runCatching {
                val results = mutableListOf<SongsModel>()
                val projection = arrayOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID,
                    MediaStore.Audio.Media.DURATION,
                )
                val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
                val args = arrayOf(minDurationMs.toString())
                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projection,
                    selection,
                    args,
                    "${MediaStore.Audio.Media.DATE_ADDED} DESC",
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    while (cursor.moveToNext() && results.size < 400) {
                        val id = cursor.getLong(idCol)
                        val title = cursor.getString(titleCol).orEmpty().ifBlank { "Audio Track" }
                        val artist = cursor.getString(artistCol).orEmpty().ifBlank { "Unknown Artist" }
                        val album = cursor.getString(albumCol).orEmpty()
                        val albumId = cursor.getLong(albumIdCol)
                        val dur = cursor.getLong(durCol).toInt().coerceAtLeast(0)
                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                        val artUri = ContentUris.withAppendedId(
                            android.net.Uri.parse("content://media/external/audio/albumart"),
                            albumId,
                        )
                        results.add(
                            SongsModel(
                                id = (id.toInt() and 0x7FFFFFFF).coerceAtLeast(1),
                                title = title,
                                album = album,
                                singer = artist,
                                coverUri = artUri.toString(),
                                url = contentUri.toString(),
                                durationMs = dur,
                                mediaType = "local",
                            ),
                        )
                    }
                }
                results
            }.getOrDefault(emptyList())
        }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun LocalMediaScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var songs by remember { mutableStateOf<List<SongsModel>>(emptyList()) }
    var filterQuery by remember { mutableStateOf("") }
    var scanning by remember { mutableStateOf(false) }

    fun scan() {
        scanning = true
        scope.launch {
            songs = LocalMediaScanner.scanDeviceAudio(context)
            scanning = false
        }
    }

    LaunchedEffect(Unit) { scan() }

    val visible = remember(songs, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) songs else songs.filter {
            it.title.lowercase().contains(q) || it.singer.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Local Media Scanner", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("local_media_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { scan() }, modifier = Modifier.testTag("local_media_rescan")) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Rescan local audio")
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
                OutlinedTextField(
                    value = filterQuery,
                    onValueChange = { filterQuery = it },
                    label = { Text("Filter local audio (${songs.size} found)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("local_media_search"),
                )
            }
            if (visible.isEmpty()) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Folder, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (scanning) "Scanning device storage for music…" else "No local audio files found. Grant audio access in Settings if you have offline MP3/FLAC files.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            } else {
                items(visible, key = { it.url }) { song ->
                    NothingCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val idx = visible.indexOf(song).coerceAtLeast(0)
                                playerViewModel.updateQueue(visible)
                                playerViewModel.updateSongState(song.coverUri, song.title, song.singer, true, song.id, idx, song.album)
                                SongPlayer.playSong(song.url, context, "local/${song.id}")
                            },
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(song.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${song.singer} • ${song.album}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Play")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Echo Canvas & Artist Video Studio:
 * Inspects & previews Apple Music motion artwork, Echo Music Canvas, Tidal Canvas,
 * Artist Video hero clips (Echo bug fix #20), and Odesli Universal Share Links.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalGlideComposeApi::class)
@Composable
fun CanvasStudioScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curTitle = playerViewModel.currentSongTitle.value
    val curArtist = playerViewModel.currentSongSinger.value

    var songInput by remember(curTitle) { mutableStateOf(curTitle.ifBlank { "Blinding Lights" }) }
    var artistInput by remember(curArtist) { mutableStateOf(curArtist.ifBlank { "The Weeknd" }) }
    var resolvedCanvas by remember { mutableStateOf<CanvasArtwork?>(null) }
    var resolvedArtistVideo by remember { mutableStateOf<ArtistVideo?>(null) }
    var odesliUrl by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("Resolve animated album canvas, artist motion hero & universal share link") }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Canvas, Motion & Odesli", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("canvas_studio_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Multi-Provider Canvas & Artist Video Resolver", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = songInput,
                            onValueChange = { songInput = it },
                            label = { Text("Song Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = artistInput,
                            onValueChange = { artistInput = it },
                            label = { Text("Artist") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        NothingPillButton(
                            text = "Resolve Canvas & Artist Motion",
                            onClick = {
                                status = "Querying Apple Canvas, Echo Canvas, Tidal & Artist Video…"
                                scope.launch {
                                    val c = withContext(Dispatchers.IO) {
                                        AppleMusicCanvasProvider.getBySongArtist(songInput, artistInput)
                                            ?: EchoMusicCanvasProvider.getBySongArtist(songInput, artistInput)
                                    }
                                    val av = withContext(Dispatchers.IO) {
                                        ArtistVideoCanvasProvider.resolveArtistBackground(artistInput, songInput)
                                    }
                                    val link = OdesliShareHelper.resolveUniversalLink("$songInput $artistInput")
                                    resolvedCanvas = c
                                    resolvedArtistVideo = av
                                    odesliUrl = link
                                    status = buildString {
                                        append(if (c != null) "Canvas: ${c.source}" else "No track canvas found")
                                        append(" • ")
                                        append(if (av != null) "Artist Video: ${av.source}" else "No artist video")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("canvas_studio_resolve"),
                        )
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            resolvedCanvas?.let { canvas ->
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Movie, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text("Resolved Canvas (${canvas.source})", fontWeight = FontWeight.Bold)
                            }
                            canvas.staticUrl?.takeIf { it.isNotBlank() }?.let { img ->
                                GlideImage(
                                    model = img,
                                    contentDescription = canvas.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(14.dp)),
                                )
                            }
                            canvas.animatedUrl?.takeIf { it.isNotBlank() }?.let { url ->
                                Text("Motion Stream: $url", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            resolvedArtistVideo?.let { av ->
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                NothingStatusPill(label = "ARTIST HERO", active = true)
                                av.sourceTrackTitle?.let { NothingStatusPill(label = it, active = false) }
                            }
                            Text(av.artistName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("Hero Video URL: ${av.videoUrl}", style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Odesli Universal Share Link", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            odesliUrl ?: "Share any track across Spotify, Apple Music, YouTube Music & Tidal with one universal song.link URL.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        NothingPillButton(
                            text = "Share Universal Link",
                            icon = Icons.Rounded.Share,
                            onClick = {
                                scope.launch {
                                    val url = odesliUrl ?: OdesliShareHelper.resolveUniversalLink("$songInput $artistInput")
                                    odesliUrl = url
                                    OdesliShareHelper.shareTrackUniversal(context, songInput, artistInput, url)
                                    Toast.makeText(context, "Opened share sheet", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("canvas_studio_share_odesli"),
                        )
                    }
                }
            }
        }
    }
}
