package com.music.spotui.echo.discover

import android.content.Context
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Send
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.data.preferences.HistoryEntry
import com.music.spotui.data.preferences.getListeningHistory
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingSectionHeader
import com.music.spotui.echo.theme.NothingTokens
import com.music.spotui.ui.viewmodel.PlayerViewModel
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailedListeningHistoryScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    var query by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<HistoryEntry>>(emptyList()) }

    LaunchedEffect(Unit) {
        entries = getListeningHistory(context)
    }

    val filtered = remember(entries, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) entries else entries.filter {
            it.title.lowercase().contains(q) || it.singer.lowercase().contains(q) || it.album.lowercase().contains(q)
        }
    }

    val dayFormat = remember { SimpleDateFormat("EEEE, MMM d", Locale.getDefault()) }
    val timeFormat = remember { SimpleDateFormat("HH:mm", Locale.getDefault()) }
    val grouped = remember(filtered) { filtered.groupBy { dayFormat.format(Date(it.ts)) } }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Detailed Activity History", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("detailed_history_back")) {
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
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Search ${entries.size} played tracks…") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("detailed_history_search"),
                )
            }
            if (filtered.isEmpty()) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.History, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text("Your detailed day-by-day listening timeline will appear here as you play tracks.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            } else {
                grouped.forEach { (dayLabel, itemsOnDay) ->
                    item(key = "day_$dayLabel") { NothingSectionHeader(title = dayLabel, trailing = "${itemsOnDay.size} PLAYS") }
                    items(itemsOnDay, key = { "${it.ts}_${it.songId}" }) { item ->
                        NothingCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val song = SongsModel(
                                        id = item.songId,
                                        title = item.title,
                                        album = item.album,
                                        singer = item.singer,
                                        coverUri = item.image,
                                        url = item.url,
                                    )
                                    playerViewModel.updateQueue(listOf(song))
                                    playerViewModel.updateSongState(song.coverUri, song.title, song.singer, true, song.id, 0, song.album)
                                    SongPlayer.playSong(song.url, context, "song/${song.id}")
                                },
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${item.singer} • ${timeFormat.format(Date(item.ts))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(Icons.Rounded.PlayArrow, contentDescription = "Replay", tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

data class TrackComment(
    val id: Long,
    val author: String,
    val text: String,
    val timestampLabel: String,
    val createdAtMs: Long,
)

private object EchoCommentStore {
    private const val PREF = "echo_track_comments"

    fun load(context: Context, trackKey: String): List<TrackComment> {
        val raw = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(trackKey, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                TrackComment(
                    id = o.optLong("id", i.toLong()),
                    author = o.optString("author", "Listener"),
                    text = o.optString("text"),
                    timestampLabel = o.optString("timestampLabel", "0:00"),
                    createdAtMs = o.optLong("createdAtMs", 0L),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun append(context: Context, trackKey: String, comment: TrackComment): List<TrackComment> {
        val updated = listOf(comment) + load(context, trackKey)
        val arr = JSONArray()
        updated.take(100).forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("id", c.id)
                    put("author", c.author)
                    put("text", c.text)
                    put("timestampLabel", c.timestampLabel)
                    put("createdAtMs", c.createdAtMs)
                },
            )
        }
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(trackKey, arr.toString()).apply()
        return updated
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoCommentsScreen(
    onBack: () -> Unit,
    playerViewModel: PlayerViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val title = playerViewModel.currentSongTitle.value.ifBlank { "Now Playing" }
    val artist = playerViewModel.currentSongSinger.value.ifBlank { "Track Notes" }
    val trackKey = remember(title, artist) { "${title.lowercase()}|${artist.lowercase()}" }

    var comments by remember(trackKey) { mutableStateOf(EchoCommentStore.load(context, trackKey)) }
    var draft by remember { mutableStateOf("") }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Comment Together", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("echo_comments_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("$title — $artist", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            label = { Text("Drop a timestamped reaction or lyric note…") },
                            modifier = Modifier.fillMaxWidth().testTag("echo_comment_input"),
                        )
                        NothingPillButton(
                            text = "Post Timestamped Note",
                            icon = Icons.Rounded.Send,
                            onClick = {
                                val text = draft.trim()
                                if (text.isNotEmpty()) {
                                    val posSec = (SongPlayer.getCurrentPosition().coerceAtLeast(0L) / 1000L)
                                    val label = "%d:%02d".format(posSec / 60L, posSec % 60L)
                                    comments = EchoCommentStore.append(
                                        context,
                                        trackKey,
                                        TrackComment(
                                            id = System.currentTimeMillis(),
                                            author = "You",
                                            text = text,
                                            timestampLabel = label,
                                            createdAtMs = System.currentTimeMillis(),
                                        ),
                                    )
                                    draft = ""
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("echo_comment_post"),
                        )
                    }
                }
            }

            if (comments.isEmpty()) {
                item {
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = null)
                            Spacer(Modifier.width(10.dp))
                            Text("No timestamped notes on this track yet. Drop the first reaction above!", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            } else {
                items(comments, key = { it.id }) { c ->
                    NothingCard(modifier = Modifier.fillMaxWidth()) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(c.author, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                Text("@${c.timestampLabel}", fontFamily = NothingTokens.JetBrainsMonoFont, color = NothingTokens.Red, style = MaterialTheme.typography.labelMedium)
                            }
                            Text(c.text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}
