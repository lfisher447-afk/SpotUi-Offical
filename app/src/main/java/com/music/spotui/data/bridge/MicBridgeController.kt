package com.music.spotui.data.bridge

import android.content.Context
import com.music.spotui.data.preferences.AudioFocusMode
import com.music.spotui.data.preferences.getAudioFocusMode
import com.music.spotui.data.preferences.setAudioFocusMode
import com.music.spotui.di.SongPlayer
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
import kotlin.math.roundToInt

/**
 * Controls the privileged MicBridgeDaemon (com.spotui.bridge.MicBridgeDaemon v2.0) running under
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

    private val _autoOnMic = MutableStateFlow(true)
    val autoOnMic: StateFlow<Boolean> = _autoOnMic.asStateFlow()

    private val _targetMode = MutableStateFlow("codm")
    val targetMode: StateFlow<String> = _targetMode.asStateFlow()

    private val _isPolicyActive = MutableStateFlow(false)
    val isPolicyActive: StateFlow<Boolean> = _isPolicyActive.asStateFlow()

    private val _bridgePhase = MutableStateFlow("OFFLINE")
    val bridgePhase: StateFlow<String> = _bridgePhase.asStateFlow()

    private val _musicGain = MutableStateFlow(0.45f)
    val musicGain: StateFlow<Float> = _musicGain.asStateFlow()

    private val _voiceMicGain = MutableStateFlow(1.30f)
    val voiceMicGain: StateFlow<Float> = _voiceMicGain.asStateFlow()

    private val _mixRealMic = MutableStateFlow(true)
    val mixRealMic: StateFlow<Boolean> = _mixRealMic.asStateFlow()

    private val _duckOnVoice = MutableStateFlow(true)
    val duckOnVoice: StateFlow<Boolean> = _duckOnVoice.asStateFlow()

    private val _preset = MutableStateFlow("codm")
    val preset: StateFlow<String> = _preset.asStateFlow()

    private val _micInUse = MutableStateFlow(false)
    val micInUse: StateFlow<Boolean> = _micInUse.asStateFlow()

    private val _activeMicPkg = MutableStateFlow<String?>(null)
    val activeMicPkg: StateFlow<String?> = _activeMicPkg.asStateFlow()

    private val _activeMicLabel = MutableStateFlow<String?>(null)
    val activeMicLabel: StateFlow<String?> = _activeMicLabel.asStateFlow()

    private val _activeMicSource = MutableStateFlow<String?>(null)
    val activeMicSource: StateFlow<String?> = _activeMicSource.asStateFlow()

    private val _keepPlayingInVoiceChat = MutableStateFlow(false)
    val keepPlayingInVoiceChat: StateFlow<Boolean> = _keepPlayingInVoiceChat.asStateFlow()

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

    fun refreshStatus(context: Context? = null, includeLogs: Boolean = true) {
        if (context != null) {
            _isAxManagerInstalled.value = AxModulePackager.isAxManagerInstalled(context)
            _isFoxygenInstalled.value = AxModulePackager.isFoxygenInstalled(context)
            _installedManagerLabel.value = AxModulePackager.getInstalledManagerLabel(context)
            _keepPlayingInVoiceChat.value =
                getAudioFocusMode(context) == AudioFocusMode.MIX_IGNORE_FOCUS
        }
        scope.launch {
            val statusJson = sendIpcCommand("STATUS")
            if (statusJson != null) {
                applyStatusJson(statusJson)
                if (includeLogs) {
                    val logsJson = sendIpcCommand("LOGS")
                    if (logsJson != null) {
                        applyLogsJson(logsJson)
                    }
                }
            } else {
                _isDaemonRunning.value = false
                _isPolicyActive.value = false
                _bridgePhase.value = "OFFLINE"
                _micInUse.value = false
                _activeMicPkg.value = null
                _activeMicLabel.value = null
                _activeMicSource.value = null
                _isModuleInstalled.value = probeModuleInstalledOnDisk()
            }
        }
    }

    fun setRoutingEnabled(enabled: Boolean) {
        _isRoutingEnabled.value = enabled
        sendPatch(JSONObject().put("enabled", enabled))
    }

    fun setAutoOnMic(enabled: Boolean) {
        _autoOnMic.value = enabled
        sendPatch(JSONObject().put("auto_on_mic", enabled))
    }

    fun setTargetMode(mode: String) {
        val normalized = when (mode.lowercase()) {
            "codm", "comms", "any" -> mode.lowercase()
            else -> "any"
        }
        _targetMode.value = normalized
        _preset.value = if (normalized == "codm") _preset.value else "custom"
        sendPatch(JSONObject().put("target_mode", normalized).put("preset", _preset.value))
    }

    fun setMusicGain(gain: Float) {
        val clamped = gain.coerceIn(0f, 1f)
        _musicGain.value = clamped
        _preset.value = "custom"
        val rounded = (clamped * 100f).roundToInt() / 100.0
        sendPatch(JSONObject().put("gain", rounded).put("preset", "custom"))
    }

    fun setVoiceMicGain(gain: Float) {
        val clamped = gain.coerceIn(0f, 2f)
        _voiceMicGain.value = clamped
        _preset.value = "custom"
        val rounded = (clamped * 100f).roundToInt() / 100.0
        sendPatch(JSONObject().put("mic_gain", rounded).put("preset", "custom"))
    }

    fun setMixRealMic(mix: Boolean) {
        _mixRealMic.value = mix
        sendPatch(JSONObject().put("mix_mic", mix))
    }

    fun setDuckOnVoice(duck: Boolean) {
        _duckOnVoice.value = duck
        sendPatch(JSONObject().put("duck_on_voice", duck))
    }

    fun setKeepPlayingInVoiceChat(context: Context, keepPlaying: Boolean) {
        val mode = if (keepPlaying) AudioFocusMode.MIX_IGNORE_FOCUS else AudioFocusMode.PAUSE_AND_DUCK
        setAudioFocusMode(context, mode)
        _keepPlayingInVoiceChat.value = keepPlaying
        SongPlayer.refreshAudioFocusPolicy(context)
    }

    /**
     * One-tap CODM Squad Talk + Music profile:
     * - Arms bridge ONLY when CODM/game turns on microphone (auto_on_mic=true, target_mode="codm")
     * - Keeps real mic active + boosted (130%) and music balanced (45%) with auto-duck when speaking
     * - Switches SpotUI AudioFocus to MIX_IGNORE_FOCUS so CODM voice chat never pauses SpotUI music
     */
    fun applyCodmPreset(context: Context) {
        setKeepPlayingInVoiceChat(context, true)
        _isRoutingEnabled.value = true
        _autoOnMic.value = true
        _targetMode.value = "codm"
        _musicGain.value = 0.45f
        _voiceMicGain.value = 1.30f
        _mixRealMic.value = true
        _duckOnVoice.value = true
        _preset.value = "codm"

        val patch = JSONObject()
            .put("enabled", true)
            .put("auto_on_mic", true)
            .put("target_mode", "codm")
            .put("gain", 0.45)
            .put("mic_gain", 1.30)
            .put("mix_mic", true)
            .put("duck_on_voice", true)
            .put("preset", "codm")
        sendPatch(patch)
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

    private fun sendPatch(patch: JSONObject) {
        scope.launch {
            val reply = sendIpcCommand("SET $patch")
            if (reply != null) {
                applyStatusJson(reply)
            } else {
                _isDaemonRunning.value = false
                _bridgePhase.value = "OFFLINE"
                _lastError.value = "Daemon not reachable on 127.0.0.1:$IPC_PORT. Flash & enable module in fOxygen / AxManager first."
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
            _autoOnMic.value = obj.optBoolean("auto_on_mic", _autoOnMic.value)
            _targetMode.value = obj.optString("target_mode", _targetMode.value)
            _isPolicyActive.value = obj.optBoolean("policy_active", false)
            _bridgePhase.value = obj.optString(
                "bridge_phase",
                if (_isPolicyActive.value) "ROUTING" else if (_isRoutingEnabled.value && _autoOnMic.value) "WAITING_FOR_MIC" else "DISABLED",
            )
            _musicGain.value = obj.optDouble("gain", _musicGain.value.toDouble()).toFloat().coerceIn(0f, 1f)
            _voiceMicGain.value = obj.optDouble("mic_gain", _voiceMicGain.value.toDouble()).toFloat().coerceIn(0f, 2f)
            _mixRealMic.value = obj.optBoolean("mix_mic", _mixRealMic.value)
            _duckOnVoice.value = obj.optBoolean("duck_on_voice", _duckOnVoice.value)
            _preset.value = obj.optString("preset", _preset.value)
            _micInUse.value = obj.optBoolean("mic_in_use", false)
            _activeMicPkg.value = obj.optString("active_mic_pkg", "").ifBlank { null }
            _activeMicLabel.value = obj.optString("active_mic_label", "").ifBlank { null }
            _activeMicSource.value = obj.optString("active_mic_source", "").ifBlank { null }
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
