package com.music.spotui.echo.cloud

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.music.spotui.data.entity.SongsModel
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.ui.viewmodel.PlayerViewModel
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Self-hosted Navidrome (Subsonic REST API) & Jellyfin Audio API clients ported from Echo Music.
 */
object CloudMusicServers {
    private const val PREF = "echo_cloud_servers"
    private val client by lazy {
        HttpClient(OkHttp) { install(HttpTimeout) { connectTimeoutMillis = 6_000; requestTimeoutMillis = 10_000 } }
    }

    data class ServerConfig(val url: String = "", val username: String = "", val password: String = "")

    fun loadNavidrome(context: Context): ServerConfig {
        val p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        return ServerConfig(p.getString("navi_url", "").orEmpty(), p.getString("navi_user", "").orEmpty(), p.getString("navi_pass", "").orEmpty())
    }

    fun saveNavidrome(context: Context, cfg: ServerConfig) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("navi_url", cfg.url.trim().trimEnd('/'))
            .putString("navi_user", cfg.username.trim())
            .putString("navi_pass", cfg.password)
            .apply()
    }

    fun loadJellyfin(context: Context): ServerConfig {
        val p = context.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        return ServerConfig(p.getString("jf_url", "").orEmpty(), p.getString("jf_user", "").orEmpty(), p.getString("jf_pass", "").orEmpty())
    }

    fun saveJellyfin(context: Context, cfg: ServerConfig) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("jf_url", cfg.url.trim().trimEnd('/'))
            .putString("jf_user", cfg.username.trim())
            .putString("jf_pass", cfg.password)
            .apply()
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5").digest(input.toByteArray()).joinToString("") { "%02x".format(it) }

    suspend fun fetchNavidromeTracks(cfg: ServerConfig): Result<List<SongsModel>> = withContext(Dispatchers.IO) {
        runCatching {
            require(cfg.url.isNotBlank() && cfg.username.isNotBlank()) { "Enter Navidrome URL and username" }
            val salt = "spotui${System.currentTimeMillis() % 99999}"
            val token = md5Hex(cfg.password + salt)
            val resp = client.get("${cfg.url}/rest/getRandomSongs.view") {
                parameter("u", cfg.username)
                parameter("t", token)
                parameter("s", salt)
                parameter("v", "1.16.1")
                parameter("c", "SpotUI")
                parameter("f", "json")
                parameter("size", 40)
            }
            require(resp.status == HttpStatusCode.OK) { "HTTP ${resp.status.value}" }
            val root = JSONObject(resp.bodyAsText()).getJSONObject("subsonic-response")
            require(root.optString("status") == "ok") { root.optJSONObject("error")?.optString("message") ?: "Navidrome auth failed" }
            val songs = root.optJSONObject("randomSongs")?.optJSONArray("song") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until songs.length()) {
                    val s = songs.getJSONObject(i)
                    val id = s.optString("id")
                    val streamUrl = "${cfg.url}/rest/stream.view?id=$id&u=${cfg.username}&t=$token&s=$salt&v=1.16.1&c=SpotUI"
                    val coverUrl = s.optString("coverArt").takeIf { it.isNotBlank() }?.let {
                        "${cfg.url}/rest/getCoverArt.view?id=$it&u=${cfg.username}&t=$token&s=$salt&v=1.16.1&c=SpotUI"
                    }.orEmpty()
                    add(
                        SongsModel(
                            id = (id.hashCode() and 0x7FFFFFFF).coerceAtLeast(1),
                            title = s.optString("title", "Track"),
                            album = s.optString("album", ""),
                            singer = s.optString("artist", "Unknown"),
                            coverUri = coverUrl,
                            url = streamUrl,
                            durationMs = s.optInt("duration", 0) * 1000,
                        ),
                    )
                }
            }
        }
    }

    suspend fun fetchJellyfinTracks(cfg: ServerConfig): Result<List<SongsModel>> = withContext(Dispatchers.IO) {
        runCatching {
            require(cfg.url.isNotBlank() && cfg.username.isNotBlank()) { "Enter Jellyfin URL and username" }
            val authResp = client.post("${cfg.url}/Users/AuthenticateByName") {
                header("X-Emby-Authorization", "MediaBrowser Client=\"SpotUI\", Device=\"Android\", DeviceId=\"spotui-echo\", Version=\"1.0.0\"")
                contentType(ContentType.Application.Json)
                setBody(JSONObject().apply { put("Username", cfg.username); put("Pw", cfg.password) }.toString())
            }
            require(authResp.status == HttpStatusCode.OK) { "Jellyfin auth failed (${authResp.status.value})" }
            val authJson = JSONObject(authResp.bodyAsText())
            val accessToken = authJson.getString("AccessToken")
            val userId = authJson.getJSONObject("User").getString("Id")

            val itemsResp = client.get("${cfg.url}/Users/$userId/Items") {
                header("X-Emby-Token", accessToken)
                parameter("IncludeItemTypes", "Audio")
                parameter("Recursive", "true")
                parameter("Limit", "40")
            }
            require(itemsResp.status == HttpStatusCode.OK) { "Failed to list Jellyfin audio (${itemsResp.status.value})" }
            val items = JSONObject(itemsResp.bodyAsText()).optJSONArray("Items") ?: return@runCatching emptyList()
            buildList {
                for (i in 0 until items.length()) {
                    val item = items.getJSONObject(i)
                    val id = item.optString("Id")
                    val streamUrl = "${cfg.url}/Audio/$id/universal?UserId=$userId&DeviceId=spotui-echo&api_key=$accessToken&Container=opus,mp3,flac,aac"
                    val coverUrl = "${cfg.url}/Items/$id/Images/Primary?api_key=$accessToken"
                    val artists = item.optJSONArray("Artists")?.let { arr ->
                        (0 until arr.length()).joinToString(", ") { arr.optString(it) }
                    }.orEmpty().ifBlank { item.optString("AlbumArtist", "Unknown") }
                    add(
                        SongsModel(
                            id = (id.hashCode() and 0x7FFFFFFF).coerceAtLeast(1),
                            title = item.optString("Name", "Track"),
                            album = item.optString("Album", ""),
                            singer = artists,
                            coverUri = coverUrl,
                            url = streamUrl,
                            durationMs = (item.optLong("RunTimeTicks", 0L) / 10_000L).toInt(),
                        ),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CloudServersScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playerViewModel: PlayerViewModel = hiltViewModel()

    var selectedTab by remember { mutableStateOf("NAVIDROME") }
    var naviCfg by remember { mutableStateOf(CloudMusicServers.loadNavidrome(context)) }
    var jfCfg by remember { mutableStateOf(CloudMusicServers.loadJellyfin(context)) }
    var statusText by remember { mutableStateOf("Configure your self-hosted server") }
    var tracks by remember { mutableStateOf<List<SongsModel>>(emptyList()) }

    val activeCfg = if (selectedTab == "NAVIDROME") naviCfg else jfCfg

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Navidrome & Jellyfin Cloud") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("cloud_servers_back")) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilterChip(selected = selectedTab == "NAVIDROME", onClick = { selectedTab = "NAVIDROME" }, label = { Text("Navidrome / Subsonic") })
                    FilterChip(selected = selectedTab == "JELLYFIN", onClick = { selectedTab = "JELLYFIN" }, label = { Text("Jellyfin Audio") })
                }
            }

            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        NothingStatusPill(label = statusText, active = tracks.isNotEmpty())
                        OutlinedTextField(
                            value = activeCfg.url,
                            onValueChange = { v ->
                                if (selectedTab == "NAVIDROME") naviCfg = naviCfg.copy(url = v) else jfCfg = jfCfg.copy(url = v)
                            },
                            label = { Text("Server URL (https://music.example.com)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = activeCfg.username,
                            onValueChange = { v ->
                                if (selectedTab == "NAVIDROME") naviCfg = naviCfg.copy(username = v) else jfCfg = jfCfg.copy(username = v)
                            },
                            label = { Text("Username") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = activeCfg.password,
                            onValueChange = { v ->
                                if (selectedTab == "NAVIDROME") naviCfg = naviCfg.copy(password = v) else jfCfg = jfCfg.copy(password = v)
                            },
                            label = { Text("Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        NothingPillButton(
                            text = "Connect & Browse Library",
                            icon = Icons.Rounded.CloudDone,
                            onClick = {
                                if (selectedTab == "NAVIDROME") CloudMusicServers.saveNavidrome(context, naviCfg)
                                else CloudMusicServers.saveJellyfin(context, jfCfg)
                                statusText = "Connecting…"
                                scope.launch {
                                    val res = if (selectedTab == "NAVIDROME") {
                                        CloudMusicServers.fetchNavidromeTracks(naviCfg)
                                    } else {
                                        CloudMusicServers.fetchJellyfinTracks(jfCfg)
                                    }
                                    res.onSuccess { list ->
                                        tracks = list
                                        statusText = "Connected • ${list.size} tracks loaded"
                                    }.onFailure { err ->
                                        statusText = "Error: ${err.message}"
                                        Toast.makeText(context, err.message ?: "Connection failed", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("cloud_connect_btn"),
                        )
                    }
                }
            }

            items(tracks, key = { "${it.id}_${it.title}" }) { song ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val idx = tracks.indexOf(song).coerceAtLeast(0)
                            playerViewModel.updateQueue(tracks)
                            playerViewModel.updateSongState(song.coverUri, song.title, song.singer, true, song.id, idx, song.album)
                            SongPlayer.playSong(song.url, context, "song/${song.id}")
                        },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(song.title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.singer, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}
