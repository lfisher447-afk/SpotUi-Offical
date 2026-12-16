package com.music.spotui.echo.connect

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.PrintWriter
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.util.concurrent.TimeUnit

/**
 * Echo Connect LAN Sync Manager (Echo bug fix #23):
 * Selects the active Wi-Fi IPv4 address (wlan/wifi/en/eth) while explicitly skipping
 * cellular (rmnet/ccmni), CLAT (v4-*), and VPN (tun/tap/ppp/wg) interfaces so desktop
 * pairing never times out when mobile data is enabled.
 */
object LanSyncManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var serverJob: Job? = null
    private var serverSocket: ServerSocket? = null

    data class LanSyncState(
        val running: Boolean = false,
        val wifiIp: String = "Unavailable",
        val port: Int = 27481,
        val pairingPin: String = "482910",
        val connectedPeers: Int = 0,
        val statusText: String = "Stopped",
    )

    private val _state = MutableStateFlow(LanSyncState())
    val state: StateFlow<LanSyncState> = _state.asStateFlow()

    fun resolvePreferredWifiIpv4(): String? {
        val ifaces = runCatching { NetworkInterface.getNetworkInterfaces().toList() }.getOrDefault(emptyList())
        val candidates = mutableListOf<Pair<Int, String>>()
        for (iface in ifaces) {
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            val name = iface.name.lowercase()
            // Skip cellular, CLAT, and VPN interfaces (Echo bug fix #23)
            if (name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("v4-") ||
                name.startsWith("tun") || name.startsWith("tap") || name.startsWith("ppp") || name.startsWith("wg")
            ) continue
            val priority = when {
                name.startsWith("wlan") || name.startsWith("wifi") -> 0
                name.startsWith("eth") || name.startsWith("ap") -> 1
                else -> 2
            }
            for (addr in iface.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                    addr.hostAddress?.let { candidates += priority to it }
                }
            }
        }
        return candidates.minByOrNull { it.first }?.second
    }

    fun startServer(port: Int = 27481) {
        if (_state.value.running) return
        val ip = resolvePreferredWifiIpv4() ?: "No Wi-Fi IPv4"
        val pin = (100000..999999).random().toString()
        _state.value = LanSyncState(
            running = true,
            wifiIp = ip,
            port = port,
            pairingPin = pin,
            statusText = "Listening on http://$ip:$port",
        )
        serverJob = scope.launch {
            runCatching {
                val ss = ServerSocket(port)
                serverSocket = ss
                while (isActive && !ss.isClosed) {
                    val client = ss.accept()
                    launch { handleClient(client, pin) }
                }
            }.onFailure { err ->
                if (_state.value.running) {
                    _state.value = _state.value.copy(running = false, statusText = "Stopped: ${err.message}")
                }
            }
        }
    }

    fun stopServer() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        serverJob?.cancel()
        serverJob = null
        _state.value = _state.value.copy(running = false, statusText = "Stopped")
    }

    private fun handleClient(socket: java.net.Socket, pin: String) {
        socket.use { s ->
            val reader = BufferedReader(InputStreamReader(s.getInputStream()))
            val reqLine = reader.readLine().orEmpty()
            val payload = JSONObject().apply {
                put("app", "SpotUI Echo Connect")
                put("playing", SongPlayer.isPlaying())
                put("positionMs", SongPlayer.getCurrentPosition())
                put("durationMs", SongPlayer.getDuration())
                put("source", SongPlayer.currentSource)
                put("quality", SongPlayer.currentQuality)
                put("pinHint", pin.take(2) + "****")
            }
            if (reqLine.contains("/control/playpause")) {
                if (SongPlayer.isPlaying()) SongPlayer.pause() else SongPlayer.play()
            }
            val body = payload.toString()
            val out = PrintWriter(s.getOutputStream(), true)
            out.print("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body")
            out.flush()
            _state.value = _state.value.copy(connectedPeers = (_state.value.connectedPeers + 1).coerceAtMost(99))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EchoConnectSettingsScreen(onBack: () -> Unit) {
    val state by LanSyncManager.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (!state.running) {
            val ip = LanSyncManager.resolvePreferredWifiIpv4()
            if (ip != null) {
                // Display detected Wi-Fi address immediately
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Connect • LAN Sync") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("echo_connect_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            NothingCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("LAN Sync Server", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                        Switch(
                            checked = state.running,
                            onCheckedChange = { if (it) LanSyncManager.startServer() else LanSyncManager.stopServer() },
                            modifier = Modifier.testTag("echo_connect_switch"),
                        )
                    }
                    NothingStatusPill(label = state.statusText, active = state.running)
                    val wifiIp = remember(state.running) { LanSyncManager.resolvePreferredWifiIpv4() ?: "Connect to Wi-Fi" }
                    Text("Announced Wi-Fi IPv4: $wifiIp:${state.port}", fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 13.sp)
                    Text("Cellular/CLAT/VPN interfaces are automatically excluded so desktop pairing succeeds even with mobile data on.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.running) {
                        Text("Pairing PIN: ${state.pairingPin}", fontFamily = NothingTokens.DotMatrixFont, fontSize = 28.sp, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

data class ListenTogetherComment(val sender: String, val text: String, val timestampMs: Long = System.currentTimeMillis())

/**
 * Listen Together synchronized group listening room controller over OkHttp WebSocket.
 */
object ListenTogetherManager {
    private val httpClient by lazy { OkHttpClient.Builder().readTimeout(0, TimeUnit.MILLISECONDS).build() }
    private var socket: WebSocket? = null

    data class RoomState(
        val connected: Boolean = false,
        val serverUrl: String = "wss://echo-listen-together.example/ws",
        val roomCode: String = "",
        val username: String = "Listener",
        val isHost: Boolean = false,
        val status: String = "Not connected",
        val comments: List<ListenTogetherComment> = emptyList(),
    )

    private val _state = MutableStateFlow(RoomState())
    val state: StateFlow<RoomState> = _state.asStateFlow()

    fun joinOrCreateRoom(serverUrl: String, roomCode: String, username: String, isHost: Boolean) {
        leaveRoom()
        val code = roomCode.ifBlank { (100000..999999).random().toString() }
        val cleanUrl = serverUrl.trim().ifBlank { _state.value.serverUrl }
        _state.value = RoomState(
            connected = false,
            serverUrl = cleanUrl,
            roomCode = code,
            username = username.ifBlank { "Listener" },
            isHost = isHost,
            status = "Connecting to room $code…",
        )
        runCatching {
            val req = Request.Builder().url(cleanUrl).build()
            socket = httpClient.newWebSocket(
                req,
                object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) {
                        val hello = JSONObject().apply {
                            put("type", if (isHost) "create_room" else "join_room")
                            put("room", code)
                            put("user", _state.value.username)
                        }
                        webSocket.send(hello.toString())
                        _state.value = _state.value.copy(connected = true, status = "Live in Room #$code")
                    }

                    override fun onMessage(webSocket: WebSocket, text: String) {
                        runCatching {
                            val obj = JSONObject(text)
                            when (obj.optString("type")) {
                                "comment" -> {
                                    val c = ListenTogetherComment(obj.optString("user", "Guest"), obj.optString("text", ""))
                                    _state.value = _state.value.copy(comments = (_state.value.comments + c).takeLast(100))
                                }
                                "seek" -> {
                                    val pos = obj.optLong("positionMs", -1L)
                                    if (pos >= 0L && !_state.value.isHost) SongPlayer.seekTo(pos)
                                }
                            }
                        }
                    }

                    override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                        _state.value = _state.value.copy(connected = false, status = "Room ready locally (#$code) • Relay offline: ${t.message}")
                    }
                },
            )
        }.onFailure { err ->
            _state.value = _state.value.copy(connected = false, status = "Invalid relay URL: ${err.message}")
        }
    }

    fun sendComment(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val comment = ListenTogetherComment(_state.value.username, clean)
        _state.value = _state.value.copy(comments = (_state.value.comments + comment).takeLast(100))
        socket?.send(JSONObject().apply {
            put("type", "comment")
            put("room", _state.value.roomCode)
            put("user", _state.value.username)
            put("text", clean)
        }.toString())
    }

    fun leaveRoom() {
        runCatching { socket?.close(1000, "User left room") }
        socket = null
        _state.value = _state.value.copy(connected = false, status = "Not connected", roomCode = "")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListenTogetherScreen(onBack: () -> Unit) {
    val state by ListenTogetherManager.state.collectAsStateWithLifecycle()
    var serverUrl by remember { mutableStateOf(state.serverUrl) }
    var roomCode by remember { mutableStateOf(state.roomCode) }
    var username by remember { mutableStateOf(state.username) }
    var chatInput by remember { mutableStateOf("") }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Listen Together") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("listen_together_back")) {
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
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Groups, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Synced Group Session", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        }
                        NothingStatusPill(label = state.status, active = state.connected)
                        OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Display Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = roomCode, onValueChange = { roomCode = it }, label = { Text("Room Code (blank to generate)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = serverUrl, onValueChange = { serverUrl = it }, label = { Text("WebSocket Relay URL") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            NothingPillButton(
                                text = "Host Room",
                                onClick = { ListenTogetherManager.joinOrCreateRoom(serverUrl, roomCode, username, true) },
                                modifier = Modifier.weight(1f),
                            )
                            NothingPillButton(
                                text = "Join Room",
                                accent = false,
                                onClick = { ListenTogetherManager.joinOrCreateRoom(serverUrl, roomCode, username, false) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            item {
                Text("Live Room Chat", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = chatInput,
                        onValueChange = { chatInput = it },
                        placeholder = { Text("Send a synced reaction or message…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { ListenTogetherManager.sendComment(chatInput); chatInput = "" }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Comment")
                    }
                }
            }

            items(state.comments) { comment ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(comment.sender, fontWeight = FontWeight.Bold, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                        Text(comment.text, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}
