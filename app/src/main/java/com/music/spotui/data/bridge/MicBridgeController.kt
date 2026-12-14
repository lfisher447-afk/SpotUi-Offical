package com.music.spotui.data.bridge

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * Controls the privileged MicBridgeDaemon (com.spotui.bridge.MicBridgeDaemon) running under
 * fOxygen / AxManager / Shizuku shell UID 2000 or root UID 0 via local loopback socket 127.0.0.1:8765.
 */
object MicBridgeController {
    private const val IPC_HOST = "127.0.0.1"
    private const val IPC_PORT = 8765
    private const val SOCKET_TIMEOUT_MS = 1_500

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isAxManagerInstalled = MutableStateFlow(false)
    val isAxManagerInstalled: StateFlow<Boolean> = _isAxManagerInstalled.asStateFlow()

    private val _isFoxygenInstalled = MutableStateFlow(false)
    val isFoxygenInstalled: StateFlow<Boolean> = _isFoxygenInstalled.asStateFlow()

    private val _installedManagerLabel = MutableStateFlow<String?>(null)
    val installedManagerLabel: StateFlow<String?> = _installedManagerLabel.asStateFlow()

    private val _isModuleInstalled = MutableStateFlow(false)
    val isModuleInstalled: StateFlow<Boolean> = _isModuleInstalled.asStateFlow()

    private val _isDaemonRunning = MutableStateFlow(false)
    val isDaemonRunning: StateFlow<Boolean> = _isDaemonRunning.asStateFlow()

    private val _isRoutingEnabled = MutableStateFlow(false)
    val isRoutingEnabled: StateFlow<Boolean> = _isRoutingEnabled.asStateFlow()

    private val _isPolicyActive = MutableStateFlow(false)
    val isPolicyActive: StateFlow<Boolean> = _isPolicyActive.asStateFlow()

    private val _musicGain = MutableStateFlow(0.85f)
    val musicGain: StateFlow<Float> = _musicGain.asStateFlow()

    private val _mixRealMic = MutableStateFlow(true)
    val mixRealMic: StateFlow<Boolean> = _mixRealMic.asStateFlow()

    private val _sampleRateHz = MutableStateFlow(0)
    val sampleRateHz: StateFlow<Int> = _sampleRateHz.asStateFlow()

    private val _spotuiUid = MutableStateFlow(-1)
    val spotuiUid: StateFlow<Int> = _spotuiUid.asStateFlow()

    private val _daemonPid = MutableStateFlow(0)
    val daemonPid: StateFlow<Int> = _daemonPid.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _recentLogs = MutableStateFlow<List<String>>(emptyList())
    val recentLogs: StateFlow<List<String>> = _recentLogs.asStateFlow()

    fun refreshStatus(context: Context? = null) {
        if (context != null) {
            _isAxManagerInstalled.value = AxModulePackager.isAxManagerInstalled(context)
            _isFoxygenInstalled.value = AxModulePackager.isFoxygenInstalled(context)
            _installedManagerLabel.value = AxModulePackager.getInstalledManagerLabel(context)
        }
        scope.launch {
            val statusJson = sendIpcCommand("STATUS")
            if (statusJson != null) {
                applyStatusJson(statusJson)
                val logsJson = sendIpcCommand("LOGS")
                if (logsJson != null) {
                    applyLogsJson(logsJson)
                }
            } else {
                _isDaemonRunning.value = false
                _isPolicyActive.value = false
                _isModuleInstalled.value = probeModuleInstalledOnDisk()
            }
        }
    }

    fun setRoutingEnabled(enabled: Boolean) {
        _isRoutingEnabled.value = enabled
        scope.launch {
            val payload = JSONObject().put("enabled", enabled).toString()
            val reply = sendIpcCommand("SET $payload")
            if (reply != null) {
                applyStatusJson(reply)
            } else {
                _isDaemonRunning.value = false
                _lastError.value = "Daemon not reachable on 127.0.0.1:$IPC_PORT. Flash & enable module in fOxygen / AxManager first."
            }
        }
    }

    fun setMusicGain(gain: Float) {
        val clamped = gain.coerceIn(0f, 1f)
        _musicGain.value = clamped
        scope.launch {
            val payload = JSONObject().put("gain", (clamped * 100f).toInt() / 100.0).toString()
            val reply = sendIpcCommand("SET $payload")
            if (reply != null) {
                applyStatusJson(reply)
            }
        }
    }

    fun setMixRealMic(mix: Boolean) {
        _mixRealMic.value = mix
        scope.launch {
            val payload = JSONObject().put("mix_mic", mix).toString()
            val reply = sendIpcCommand("SET $payload")
            if (reply != null) {
                applyStatusJson(reply)
            }
        }
    }

    fun restartAudioPolicy() {
        scope.launch {
            val reply = sendIpcCommand("RESTART_AUDIO")
            if (reply != null) {
                applyStatusJson(reply)
                sendIpcCommand("LOGS")?.let(::applyLogsJson)
            } else {
                _lastError.value = "Daemon not reachable on 127.0.0.1:$IPC_PORT"
            }
        }
    }

    private fun applyStatusJson(raw: String) {
        runCatching {
            val obj = JSONObject(raw)
            val running = obj.optBoolean("running", false)
            _isDaemonRunning.value = running
            if (running) {
                _isModuleInstalled.value = true
            }
            _isRoutingEnabled.value = obj.optBoolean("enabled", _isRoutingEnabled.value)
            _isPolicyActive.value = obj.optBoolean("policy_active", false)
            _musicGain.value = obj.optDouble("gain", _musicGain.value.toDouble()).toFloat().coerceIn(0f, 1f)
            _mixRealMic.value = obj.optBoolean("mix_mic", _mixRealMic.value)
            _sampleRateHz.value = obj.optInt("sample_rate", 0)
            _spotuiUid.value = obj.optInt("spotui_uid", -1)
            _daemonPid.value = obj.optInt("pid", 0)
            _lastError.value = obj.optString("last_error", "").ifBlank { null }
        }
    }

    private fun applyLogsJson(raw: String) {
        runCatching {
            val obj = JSONObject(raw)
            val arr = obj.optJSONArray("logs") ?: return
            val list = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                list.add(arr.optString(i))
            }
            _recentLogs.value = list
        }
    }

    private suspend fun sendIpcCommand(command: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(IPC_HOST, IPC_PORT), SOCKET_TIMEOUT_MS)
                socket.soTimeout = SOCKET_TIMEOUT_MS
                val writer = PrintWriter(OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8), true)
                val reader = BufferedReader(InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))
                writer.println(command)
                reader.readLine()
            }
        }.getOrNull()
    }

    private fun probeModuleInstalledOnDisk(): Boolean {
        val knownPaths = listOf(
            "/data/user_de/0/com.android.shell/axeron/plugins/spotui_mic_bridge/module.prop",
            "/data/data/com.android.shell/axeron/plugins/spotui_mic_bridge/module.prop",
            "/data/user_de/0/com.foxygen.manager/files/plugins/spotui_mic_bridge/module.prop",
            "/data/data/com.foxygen.manager/files/plugins/spotui_mic_bridge/module.prop",
            "/data/user_de/0/com.fhrz.axeron/files/plugins/spotui_mic_bridge/module.prop",
            "/data/data/com.fhrz.axeron/files/plugins/spotui_mic_bridge/module.prop",
            "/data/adb/modules/spotui_mic_bridge/module.prop",
        )
        return knownPaths.any { path ->
            runCatching { java.io.File(path).exists() }.getOrDefault(false)
        }
    }
}
