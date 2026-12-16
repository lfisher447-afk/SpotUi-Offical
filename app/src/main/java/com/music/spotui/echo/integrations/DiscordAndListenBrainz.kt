package com.music.spotui.echo.integrations

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Discord Rich Presence Manager (Echo Music integration):
 * Connects to the Discord Gateway (v10) when user provides their user token and toggles RPC on,
 * publishing Listening activities with track title, artist, album, and timestamps.
 */
object DiscordPresenceManager {
    private const val PREF = "echo_discord_rpc"
    private val okHttp by lazy { OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build() }
    private var ws: WebSocket? = null

    data class RpcStatus(
        val enabled: Boolean = false,
        val connected: Boolean = false,
        val lastTrack: String = "",
        val message: String = "Disconnected",
    )

    private val _status = MutableStateFlow(RpcStatus())
    val status: StateFlow<RpcStatus> = _status.asStateFlow()

    fun isEnabled(context: Context): Boolean = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("enabled", false)
    fun getToken(context: Context): String = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("token", "").orEmpty()
    fun saveConfig(context: Context, enabled: Boolean, token: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", enabled)
            .putString("token", token.trim())
            .apply()
        _status.value = _status.value.copy(enabled = enabled)
        if (!enabled) disconnect()
    }

    fun updatePresence(context: Context, title: String, artist: String, album: String, durationMs: Long, positionMs: Long) {
        if (!isEnabled(context)) return
        val token = getToken(context)
        if (token.isBlank()) {
            _status.value = _status.value.copy(message = "Add Discord token to activate RPC")
            return
        }
        val now = System.currentTimeMillis()
        val start = (now - positionMs.coerceAtLeast(0L))
        val end = if (durationMs > 0L) start + durationMs else null

        val activity = JSONObject().apply {
            put("name", "SpotUI Music")
            put("type", 2) // LISTENING
            put("details", title.take(128))
            put("state", artist.take(128))
            if (end != null) {
                put("timestamps", JSONObject().apply { put("start", start); put("end", end) })
            }
            put("assets", JSONObject().apply { put("large_text", album.ifBlank { title }.take(128)) })
        }
        val payload = JSONObject().apply {
            put("op", 3)
            put("d", JSONObject().apply {
                put("since", JSONObject.NULL)
                put("activities", JSONArray().put(activity))
                put("status", "online")
                put("afk", false)
            })
        }

        if (ws == null) {
            val req = Request.Builder().url("wss://gateway.discord.gg/?v=10&encoding=json").build()
            ws = okHttp.newWebSocket(
                req,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        val identify = JSONObject().apply {
                            put("op", 2)
                            put("d", JSONObject().apply {
                                put("token", token)
                                put("properties", JSONObject().apply {
                                    put("os", "Android")
                                    put("browser", "SpotUI")
                                    put("device", "SpotUI")
                                })
                            })
                        }
                        webSocket.send(identify.toString())
                        webSocket.send(payload.toString())
                        _status.value = RpcStatus(true, true, "$title — $artist", "Connected • Listening to $title")
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        ws = null
                        _status.value = _status.value.copy(connected = false, message = "Gateway error: ${t.message}")
                    }
                },
            )
        } else {
            ws?.send(payload.toString())
            _status.value = RpcStatus(true, true, "$title — $artist", "Updated • $title")
        }
    }

    fun disconnect() {
        runCatching { ws?.close(1000, "Disabled") }
        ws = null
        _status.value = _status.value.copy(connected = false, message = "Disconnected")
    }
}

/**
 * ListenBrainz API v1 real scrobbler (https://api.listenbrainz.org/1/submit-listens).
 */
object ListenBrainzManager {
    private const val PREF = "echo_listenbrainz"
    private val client by lazy {
        HttpClient(OkHttp) { install(HttpTimeout) { connectTimeoutMillis = 5_000; requestTimeoutMillis = 7_000 } }
    }

    fun isEnabled(context: Context): Boolean = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("enabled", false)
    fun getToken(context: Context): String = context.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("token", "").orEmpty()
    fun saveConfig(context: Context, enabled: Boolean, token: String) {
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putBoolean("enabled", enabled)
            .putString("token", token.trim())
            .apply()
    }

    suspend fun validateToken(token: String): Boolean = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext false
        runCatching {
            val resp = client.get("https://api.listenbrainz.org/1/validate-token") {
                header("Authorization", "Token ${token.trim()}")
            }
            resp.status == HttpStatusCode.OK
        }.getOrDefault(false)
    }

    suspend fun submitListen(
        context: Context,
        title: String,
        artist: String,
        album: String,
        playingNow: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        if (!isEnabled(context)) return@withContext false
        val token = getToken(context)
        if (token.isBlank()) return@withContext false
        runCatching {
            val listenObj = JSONObject().apply {
                if (!playingNow) put("listened_at", System.currentTimeMillis() / 1000L)
                put("track_metadata", JSONObject().apply {
                    put("artist_name", artist)
                    put("track_name", title)
                    if (album.isNotBlank()) put("release_name", album)
                })
            }
            val body = JSONObject().apply {
                put("listen_type", if (playingNow) "playing_now" else "single")
                put("payload", JSONArray().put(listenObj))
            }.toString()
            val resp = client.post("https://api.listenbrainz.org/1/submit-listens") {
                header("Authorization", "Token $token")
                contentType(ContentType.Application.Json)
                setBody(body)
            }
            resp.status == HttpStatusCode.OK
        }.getOrDefault(false)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiscordAndListenBrainzSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val rpcStatus by DiscordPresenceManager.status.collectAsStateWithLifecycle()

    var discordEnabled by remember { mutableStateOf(DiscordPresenceManager.isEnabled(context)) }
    var discordToken by remember { mutableStateOf(DiscordPresenceManager.getToken(context)) }
    var lbEnabled by remember { mutableStateOf(ListenBrainzManager.isEnabled(context)) }
    var lbToken by remember { mutableStateOf(ListenBrainzManager.getToken(context)) }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Discord RPC & ListenBrainz") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("discord_lb_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Discord Rich Presence", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Switch(
                                checked = discordEnabled,
                                onCheckedChange = {
                                    discordEnabled = it
                                    DiscordPresenceManager.saveConfig(context, it, discordToken)
                                },
                            )
                        }
                        NothingStatusPill(label = rpcStatus.message, active = rpcStatus.connected)
                        OutlinedTextField(
                            value = discordToken,
                            onValueChange = { discordToken = it },
                            label = { Text("Discord Gateway Token") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        NothingPillButton(
                            text = "Save & Test Discord RPC",
                            onClick = {
                                DiscordPresenceManager.saveConfig(context, discordEnabled, discordToken)
                                DiscordPresenceManager.updatePresence(context, "SpotUI Listening Session", "Echo RPC", "Live", 180_000L, 12_000L)
                                Toast.makeText(context, "Discord RPC settings saved", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("ListenBrainz Scrobbling", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Switch(
                                checked = lbEnabled,
                                onCheckedChange = {
                                    lbEnabled = it
                                    ListenBrainzManager.saveConfig(context, it, lbToken)
                                },
                            )
                        }
                        OutlinedTextField(
                            value = lbToken,
                            onValueChange = { lbToken = it },
                            label = { Text("ListenBrainz User Token") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        NothingPillButton(
                            text = "Validate & Save ListenBrainz Token",
                            accent = false,
                            onClick = {
                                ListenBrainzManager.saveConfig(context, lbEnabled, lbToken)
                                scope.launch {
                                    val valid = ListenBrainzManager.validateToken(lbToken)
                                    Toast.makeText(
                                        context,
                                        if (valid) "ListenBrainz token verified!" else "Could not verify ListenBrainz token",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}
