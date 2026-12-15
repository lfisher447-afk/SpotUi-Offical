package com.music.spotui.data.bridge

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import com.music.spotui.data.preferences.AudioFocusMode
import com.music.spotui.data.preferences.getAudioFocusMode
import com.music.spotui.data.preferences.setAudioFocusMode
import com.music.spotui.di.SongPlayer
import com.music.spotui.util.DevConsoleManager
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
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import kotlin.math.roundToInt

/**
 * Controls the privileged MicBridgeDaemon (com.spotui.bridge.MicBridgeDaemon v3.0.0) running under
 * fOxygen / AxManager / Shizuku shell UID 2000 or root UID 0 via local loopback socket (default 127.0.0.1:8765).
 */
object MicBridgeController {
    private const val DEFAULT_IPC_HOST = "127.0.0.1"
    private const val DEFAULT_IPC_PORT = 8765
    private const val DEFAULT_TRANSLATOR_PORT = 8766
    private const val SOCKET_TIMEOUT_MS = 1_750

    data class SelectableBridgeApp(
        val packageName: String,
        val label: String,
        val isGame: Boolean = false,
        val uid: Int = -1,
    )

    private val builtInTargetApps = listOf(
        SelectableBridgeApp("com.activision.callofduty.shooter", "Call of Duty: Mobile (Global)", isGame = true),
        SelectableBridgeApp("com.garena.game.codm", "Call of Duty: Mobile (Garena)", isGame = true),
        SelectableBridgeApp("com.vng.codmvn", "Call of Duty: Mobile (VNG)", isGame = true),
        SelectableBridgeApp("com.activision.callofduty.warzone", "Call of Duty: Warzone Mobile", isGame = true),
        SelectableBridgeApp("com.tencent.ig", "PUBG Mobile", isGame = true),
        SelectableBridgeApp("com.discord", "Discord", isGame = false),
        SelectableBridgeApp("com.whatsapp", "WhatsApp", isGame = false),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _ipcHost = MutableStateFlow(DEFAULT_IPC_HOST)
    val ipcHost: StateFlow<String> = _ipcHost.asStateFlow()

    private val _ipcPort = MutableStateFlow(DEFAULT_IPC_PORT)
    val ipcPort: StateFlow<Int> = _ipcPort.asStateFlow()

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

    private val _daemonVersion = MutableStateFlow("3.5.0")
    val daemonVersion: StateFlow<String> = _daemonVersion.asStateFlow()

    private val _featureCount = MutableStateFlow(57)
    val featureCount: StateFlow<Int> = _featureCount.asStateFlow()

    private val _isRoutingEnabled = MutableStateFlow(false)
    val isRoutingEnabled: StateFlow<Boolean> = _isRoutingEnabled.asStateFlow()

    private val _autoOnMic = MutableStateFlow(true)
    val autoOnMic: StateFlow<Boolean> = _autoOnMic.asStateFlow()

    private val _targetMode = MutableStateFlow("codm")
    val targetMode: StateFlow<String> = _targetMode.asStateFlow()

    private val _manualOverride = MutableStateFlow(false)
    val manualOverride: StateFlow<Boolean> = _manualOverride.asStateFlow()

    private val _manualTargetPkg = MutableStateFlow("")
    val manualTargetPkg: StateFlow<String> = _manualTargetPkg.asStateFlow()

    private val _manualTargetLabel = MutableStateFlow("")
    val manualTargetLabel: StateFlow<String> = _manualTargetLabel.asStateFlow()

    private val _isPolicyActive = MutableStateFlow(false)
    val isPolicyActive: StateFlow<Boolean> = _isPolicyActive.asStateFlow()

    private val _bridgePhase = MutableStateFlow("OFFLINE")
    val bridgePhase: StateFlow<String> = _bridgePhase.asStateFlow()

    private val _musicGain = MutableStateFlow(0.45f)
    val musicGain: StateFlow<Float> = _musicGain.asStateFlow()

    private val _voiceMicGain = MutableStateFlow(1.30f)
    val voiceMicGain: StateFlow<Float> = _voiceMicGain.asStateFlow()

    private val _masterOutGain = MutableStateFlow(1.0f)
    val masterOutGain: StateFlow<Float> = _masterOutGain.asStateFlow()

    private val _mixRealMic = MutableStateFlow(true)
    val mixRealMic: StateFlow<Boolean> = _mixRealMic.asStateFlow()

    private val _duckOnVoice = MutableStateFlow(true)
    val duckOnVoice: StateFlow<Boolean> = _duckOnVoice.asStateFlow()

    private val _duckDepth = MutableStateFlow(0.38f)
    val duckDepth: StateFlow<Float> = _duckDepth.asStateFlow()

    private val _preset = MutableStateFlow("codm")
    val preset: StateFlow<String> = _preset.asStateFlow()

    // v3.0 Engine & DSP Controls
    private val _keepAliveSilence = MutableStateFlow(true)
    val keepAliveSilence: StateFlow<Boolean> = _keepAliveSilence.asStateFlow()

    private val _preferVoipRate = MutableStateFlow(true)
    val preferVoipRate: StateFlow<Boolean> = _preferVoipRate.asStateFlow()

    private val _forceMonoInject = MutableStateFlow(true)
    val forceMonoInject: StateFlow<Boolean> = _forceMonoInject.asStateFlow()

    private val _dualRenderSpeaker = MutableStateFlow(true)
    val dualRenderSpeaker: StateFlow<Boolean> = _dualRenderSpeaker.asStateFlow()

    private val _captureGameAudio = MutableStateFlow(false)
    val captureGameAudio: StateFlow<Boolean> = _captureGameAudio.asStateFlow()

    private val _autoRecoverPolicy = MutableStateFlow(true)
    val autoRecoverPolicy: StateFlow<Boolean> = _autoRecoverPolicy.asStateFlow()

    private val _micReleaseHoldMs = MutableStateFlow(2200)
    val micReleaseHoldMs: StateFlow<Int> = _micReleaseHoldMs.asStateFlow()

    private val _micNoiseGateEnabled = MutableStateFlow(true)
    val micNoiseGateEnabled: StateFlow<Boolean> = _micNoiseGateEnabled.asStateFlow()

    private val _micNoiseGateThreshold = MutableStateFlow(200f)
    val micNoiseGateThreshold: StateFlow<Float> = _micNoiseGateThreshold.asStateFlow()

    private val _musicHpHz = MutableStateFlow(75)
    val musicHpHz: StateFlow<Int> = _musicHpHz.asStateFlow()

    private val _musicLpHz = MutableStateFlow(9000)
    val musicLpHz: StateFlow<Int> = _musicLpHz.asStateFlow()

    private val _agcVoiceEnabled = MutableStateFlow(false)
    val agcVoiceEnabled: StateFlow<Boolean> = _agcVoiceEnabled.asStateFlow()

    private val _limiterEnabled = MutableStateFlow(true)
    val limiterEnabled: StateFlow<Boolean> = _limiterEnabled.asStateFlow()

    private val _voicePresenceBoost = MutableStateFlow(0.20f)
    val voicePresenceBoost: StateFlow<Float> = _voicePresenceBoost.asStateFlow()

    private val _verboseHalLogs = MutableStateFlow(false)
    val verboseHalLogs: StateFlow<Boolean> = _verboseHalLogs.asStateFlow()

    private val _translatorCoordEnabled = MutableStateFlow(true)
    val translatorCoordEnabled: StateFlow<Boolean> = _translatorCoordEnabled.asStateFlow()

    private val _inputDevicePolicy = MutableStateFlow("auto_headset")
    val inputDevicePolicy: StateFlow<String> = _inputDevicePolicy.asStateFlow()

    // Live Telemetry & VU Metrics
    private val _micInUse = MutableStateFlow(false)
    val micInUse: StateFlow<Boolean> = _micInUse.asStateFlow()

    private val _activeMicPkg = MutableStateFlow<String?>(null)
    val activeMicPkg: StateFlow<String?> = _activeMicPkg.asStateFlow()

    private val _activeMicLabel = MutableStateFlow<String?>(null)
    val activeMicLabel: StateFlow<String?> = _activeMicLabel.asStateFlow()

    private val _activeMicSource = MutableStateFlow<String?>(null)
    val activeMicSource: StateFlow<String?> = _activeMicSource.asStateFlow()

    private val _activeInputDevice = MutableStateFlow("")
    val activeInputDevice: StateFlow<String> = _activeInputDevice.asStateFlow()

    private val _keepPlayingInVoiceChat = MutableStateFlow(false)
    val keepPlayingInVoiceChat: StateFlow<Boolean> = _keepPlayingInVoiceChat.asStateFlow()

    private val _sampleRateHz = MutableStateFlow(0)
    val sampleRateHz: StateFlow<Int> = _sampleRateHz.asStateFlow()

    private val _consumerSampleRateHz = MutableStateFlow(0)
    val consumerSampleRateHz: StateFlow<Int> = _consumerSampleRateHz.asStateFlow()

    private val _realMicSilenced = MutableStateFlow(false)
    val realMicSilenced: StateFlow<Boolean> = _realMicSilenced.asStateFlow()

    private val _shellRecordOp = MutableStateFlow("")
    val shellRecordOp: StateFlow<String> = _shellRecordOp.asStateFlow()

    private val _commDevice = MutableStateFlow("")
    val commDevice: StateFlow<String> = _commDevice.asStateFlow()

    private val _spotuiUid = MutableStateFlow(-1)
    val spotuiUid: StateFlow<Int> = _spotuiUid.asStateFlow()

    private val _daemonPid = MutableStateFlow(0)
    val daemonPid: StateFlow<Int> = _daemonPid.asStateFlow()

    private val _musicRms = MutableStateFlow(0f)
    val musicRms: StateFlow<Float> = _musicRms.asStateFlow()

    private val _micRms = MutableStateFlow(0f)
    val micRms: StateFlow<Float> = _micRms.asStateFlow()

    private val _outPeak = MutableStateFlow(0f)
    val outPeak: StateFlow<Float> = _outPeak.asStateFlow()

    private val _duckPct = MutableStateFlow(0)
    val duckPct: StateFlow<Int> = _duckPct.asStateFlow()

    private val _framesPumped = MutableStateFlow(0L)
    val framesPumped: StateFlow<Long> = _framesPumped.asStateFlow()

    private val _silenceFrames = MutableStateFlow(0L)
    val silenceFrames: StateFlow<Long> = _silenceFrames.asStateFlow()

    private val _underrunCount = MutableStateFlow(0L)
    val underrunCount: StateFlow<Long> = _underrunCount.asStateFlow()

    private val _policyRebuilds = MutableStateFlow(0L)
    val policyRebuilds: StateFlow<Long> = _policyRebuilds.asStateFlow()

    private val _uptimeSec = MutableStateFlow(0L)
    val uptimeSec: StateFlow<Long> = _uptimeSec.asStateFlow()

    private val _actualOutputActive = MutableStateFlow(false)
    val actualOutputActive: StateFlow<Boolean> = _actualOutputActive.asStateFlow()

    private val _outputHealthLabel = MutableStateFlow("IDLE / NO OUTPUT")
    val outputHealthLabel: StateFlow<String> = _outputHealthLabel.asStateFlow()

    private val _playbackActiveCount = MutableStateFlow(0)
    val playbackActiveCount: StateFlow<Int> = _playbackActiveCount.asStateFlow()

    private val _musicStreamActive = MutableStateFlow(false)
    val musicStreamActive: StateFlow<Boolean> = _musicStreamActive.asStateFlow()

    private val _nonRootUid = MutableStateFlow(-1)
    val nonRootUid: StateFlow<Int> = _nonRootUid.asStateFlow()

    private val _executionPrivilege = MutableStateFlow("IN_APP_NON_ROOT")
    val executionPrivilege: StateFlow<String> = _executionPrivilege.asStateFlow()

    private val _translatorRelayEnabled = MutableStateFlow(true)
    val translatorRelayEnabled: StateFlow<Boolean> = _translatorRelayEnabled.asStateFlow()

    private val _translatorRelayActive = MutableStateFlow(false)
    val translatorRelayActive: StateFlow<Boolean> = _translatorRelayActive.asStateFlow()

    private val _translatorRelayPort = MutableStateFlow(DEFAULT_TRANSLATOR_PORT)
    val translatorRelayPort: StateFlow<Int> = _translatorRelayPort.asStateFlow()

    private val _translatorClientCount = MutableStateFlow(0)
    val translatorClientCount: StateFlow<Int> = _translatorClientCount.asStateFlow()

    private val _teammateCaptureActive = MutableStateFlow(false)
    val teammateCaptureActive: StateFlow<Boolean> = _teammateCaptureActive.asStateFlow()

    private val _translatorRms = MutableStateFlow(0f)
    val translatorRms: StateFlow<Float> = _translatorRms.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val _recentLogs = MutableStateFlow<List<String>>(emptyList())
    val recentLogs: StateFlow<List<String>> = _recentLogs.asStateFlow()

    private val _logFilter = MutableStateFlow("ALL")
    val logFilter: StateFlow<String> = _logFilter.asStateFlow()

    private val _selectableApps = MutableStateFlow(builtInTargetApps)
    val selectableApps: StateFlow<List<SelectableBridgeApp>> = _selectableApps.asStateFlow()

    private var lastMirroredPhase: String = ""
    private var lastMirroredError: String = ""
    private var lastMirroredOutputHealth: String = ""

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
                    val filter = _logFilter.value
                    val cmd = if (filter == "ALL") "LOGS" else "LOGS $filter"
                    sendIpcCommand(cmd)?.let(::applyLogsJson)
                }
            } else {
                _isDaemonRunning.value = false
                _isPolicyActive.value = false
                _bridgePhase.value = "OFFLINE"
                _translatorRelayActive.value = false
                _translatorClientCount.value = 0
                _teammateCaptureActive.value = false
                _translatorRms.value = 0f
                _musicRms.value = 0f
                _micRms.value = 0f
                _outPeak.value = 0f
                _duckPct.value = 0
                _isModuleInstalled.value = probeModuleInstalledOnDisk()
                if (context != null) {
                    probeLocalAudioEnvironment(context)
                } else {
                    _micInUse.value = false
                    _activeMicPkg.value = null
                    _activeMicLabel.value = null
                    _activeMicSource.value = null
                    _actualOutputActive.value = false
                    _outputHealthLabel.value = "DAEMON OFFLINE"
                    _executionPrivilege.value = "IN_APP_NON_ROOT"
                }
            }
        }
    }

    fun probeAudioNow(context: Context) {
        scope.launch {
            val reply = sendIpcCommand("DETECT_AUDIO")
            if (reply != null) {
                applyStatusJson(reply)
                sendIpcCommand(if (_logFilter.value == "ALL") "LOGS" else "LOGS ${_logFilter.value}")?.let(::applyLogsJson)
                DevConsoleManager.logFoxygen(
                    "Live HAL probe: micInUse=${_micInUse.value} (${_activeMicPkg.value ?: "none"}), output=${_outputHealthLabel.value}",
                )
            } else {
                probeLocalAudioEnvironment(context)
                DevConsoleManager.logFoxygen(
                    "Non-root local probe (daemon offline): micInUse=${_micInUse.value} (${_activeMicSource.value ?: "none"}), output=${_outputHealthLabel.value}",
                )
            }
        }
    }

    private fun probeLocalAudioEnvironment(context: Context) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            val mode = am?.mode ?: AudioManager.MODE_NORMAL
            val inVoiceComm = mode == AudioManager.MODE_IN_COMMUNICATION || mode == AudioManager.MODE_IN_CALL
            var recDetected = false
            var recSource: String? = null
            var recPkg: String? = null

            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val recs = runCatching { am.activeRecordingConfigurations }.getOrNull().orEmpty()
                for (cfg in recs) {
                    if (cfg == null) continue
                    val src = cfg.clientAudioSource
                    if (src == MediaRecorder.AudioSource.REMOTE_SUBMIX) continue
                    recDetected = true
                    recSource = when (src) {
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "VOICE_COMMUNICATION"
                        MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
                        MediaRecorder.AudioSource.MIC -> "MIC"
                        else -> "SRC_$src"
                    }
                    break
                }
            }

            if (recDetected || inVoiceComm) {
                _micInUse.value = true
                _activeMicSource.value = recSource ?: if (mode == AudioManager.MODE_IN_CALL) "VOICE_CALL" else "VOICE_COMMUNICATION"
                val manual = _manualTargetPkg.value
                _activeMicPkg.value = manual.ifBlank { null }
                _activeMicLabel.value = _manualTargetLabel.value.ifBlank { if (inVoiceComm) "Active VoIP / Game Chat" else "External Mic App" }
            } else {
                _micInUse.value = false
                _activeMicPkg.value = null
                _activeMicLabel.value = null
                _activeMicSource.value = null
            }

            val musicActive = am?.isMusicActive == true
            var playbackCount = 0
            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                playbackCount = runCatching { am.activePlaybackConfigurations.size }.getOrDefault(0)
            }
            val playerPlaying = runCatching { SongPlayer.isPlaying.value }.getOrDefault(false)
            _musicStreamActive.value = musicActive || playerPlaying
            _playbackActiveCount.value = playbackCount
            _actualOutputActive.value = musicActive || playerPlaying || playbackCount > 0
            _nonRootUid.value = Process.myUid()
            _executionPrivilege.value = "IN_APP_NON_ROOT (UID ${Process.myUid()})"
            _outputHealthLabel.value = when {
                playerPlaying -> "LOCAL SPOTUI PLAYING (BRIDGE OFFLINE)"
                musicActive -> "LOCAL MEDIA ACTIVE (BRIDGE OFFLINE)"
                playbackCount > 0 -> "PLAYBACK STREAM ($playbackCount) · BRIDGE OFFLINE"
                else -> "IDLE / NO OUTPUT"
            }
        }
    }

    fun setLogFilter(filter: String) {
        val norm = filter.trim().uppercase().ifBlank { "ALL" }
        _logFilter.value = norm
        scope.launch {
            val cmd = if (norm == "ALL") "LOGS" else "LOGS $norm"
            sendIpcCommand(cmd)?.let(::applyLogsJson)
        }
    }

    fun clearDaemonLogs() {
        scope.launch {
            sendIpcCommand("CLEAR_LOGS")?.let(::applyLogsJson)
            DevConsoleManager.logInfo("MicBridge", "Cleared daemon log ring buffer")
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
            "codm", "comms", "hybrid", "manual", "any" -> mode.lowercase()
            else -> "any"
        }
        _targetMode.value = normalized
        if (normalized == "manual") _manualOverride.value = true
        _preset.value = if (normalized == "codm") _preset.value else "custom"
        sendPatch(
            JSONObject()
                .put("target_mode", normalized)
                .put("manual_override", _manualOverride.value)
                .put("preset", _preset.value),
        )
    }

    fun setManualOverride(override: Boolean) {
        _manualOverride.value = override
        if (override) _targetMode.value = "manual"
        sendPatch(
            JSONObject()
                .put("manual_override", override)
                .put("target_mode", if (override) "manual" else _targetMode.value),
        )
    }

    fun setMusicGain(gain: Float) {
        val clamped = gain.coerceIn(0f, 1f)
        _musicGain.value = clamped
        _preset.value = "custom"
        val rounded = (clamped * 100f).roundToInt() / 100.0
        sendPatch(JSONObject().put("gain", rounded).put("preset", "custom"))
    }

    fun setVoiceMicGain(gain: Float) {
        val clamped = gain.coerceIn(0f, 2.5f)
        _voiceMicGain.value = clamped
        _preset.value = "custom"
        val rounded = (clamped * 100f).roundToInt() / 100.0
        sendPatch(JSONObject().put("mic_gain", rounded).put("preset", "custom"))
    }

    fun setMasterOutGain(gain: Float) {
        val clamped = gain.coerceIn(0.1f, 1.5f)
        _masterOutGain.value = clamped
        val rounded = (clamped * 100f).roundToInt() / 100.0
        sendPatch(JSONObject().put("master_out_gain", rounded))
    }

    fun setMixRealMic(mix: Boolean) {
        _mixRealMic.value = mix
        sendPatch(JSONObject().put("mix_mic", mix))
    }

    fun setDuckOnVoice(duck: Boolean) {
        _duckOnVoice.value = duck
        sendPatch(JSONObject().put("duck_on_voice", duck))
    }

    fun setDuckDepth(depth: Float) {
        val clamped = depth.coerceIn(0.10f, 0.90f)
        _duckDepth.value = clamped
        val rounded = (clamped * 100f).roundToInt() / 100.0
        sendPatch(JSONObject().put("duck_depth", rounded))
    }

    fun setKeepAliveSilence(enabled: Boolean) {
        _keepAliveSilence.value = enabled
        sendPatch(JSONObject().put("keepalive_silence", enabled))
    }

    fun setPreferVoipRate(enabled: Boolean) {
        _preferVoipRate.value = enabled
        sendPatch(JSONObject().put("prefer_voip_rate", enabled))
    }

    fun setForceMonoInject(enabled: Boolean) {
        _forceMonoInject.value = enabled
        sendPatch(JSONObject().put("force_mono_inject", enabled))
    }

    fun setDualRenderSpeaker(enabled: Boolean) {
        _dualRenderSpeaker.value = enabled
        sendPatch(JSONObject().put("dual_render_speaker", enabled))
    }

    fun setCaptureGameAudio(enabled: Boolean) {
        _captureGameAudio.value = enabled
        sendPatch(JSONObject().put("capture_game_audio", enabled))
    }

    fun setAutoRecoverPolicy(enabled: Boolean) {
        _autoRecoverPolicy.value = enabled
        sendPatch(JSONObject().put("auto_recover_policy", enabled))
    }

    fun setMicReleaseHoldMs(ms: Int) {
        val clamped = ms.coerceIn(500, 8000)
        _micReleaseHoldMs.value = clamped
        sendPatch(JSONObject().put("mic_release_hold_ms", clamped))
    }

    fun setMicNoiseGateEnabled(enabled: Boolean) {
        _micNoiseGateEnabled.value = enabled
        sendPatch(JSONObject().put("mic_noise_gate_enabled", enabled))
    }

    fun setMicNoiseGateThreshold(rms: Float) {
        val clamped = rms.coerceIn(50f, 2000f)
        _micNoiseGateThreshold.value = clamped
        sendPatch(JSONObject().put("mic_noise_gate_threshold", clamped.roundToInt()))
    }

    fun setMusicHpHz(hz: Int) {
        val clamped = hz.coerceIn(0, 250)
        _musicHpHz.value = clamped
        sendPatch(JSONObject().put("music_hp_hz", clamped))
    }

    fun setMusicLpHz(hz: Int) {
        val clamped = hz.coerceIn(0, 16000)
        _musicLpHz.value = clamped
        sendPatch(JSONObject().put("music_lp_hz", clamped))
    }

    fun setAgcVoiceEnabled(enabled: Boolean) {
        _agcVoiceEnabled.value = enabled
        sendPatch(JSONObject().put("agc_voice_enabled", enabled))
    }

    fun setLimiterEnabled(enabled: Boolean) {
        _limiterEnabled.value = enabled
        sendPatch(JSONObject().put("limiter_enabled", enabled).put("dither_enabled", enabled))
    }

    fun setVoicePresenceBoost(boost: Float) {
        val clamped = boost.coerceIn(0f, 0.8f)
        _voicePresenceBoost.value = clamped
        val rounded = (clamped * 100f).roundToInt() / 100.0
        sendPatch(JSONObject().put("voice_presence_boost", rounded))
    }

    fun setVerboseHalLogs(verbose: Boolean) {
        _verboseHalLogs.value = verbose
        sendPatch(JSONObject().put("verbose_hal_logs", verbose))
    }

    fun setTranslatorCoordEnabled(enabled: Boolean) {
        _translatorCoordEnabled.value = enabled
        sendPatch(JSONObject().put("translator_coord_enabled", enabled))
    }

    fun setTranslatorRelayEnabled(enabled: Boolean) {
        _translatorRelayEnabled.value = enabled
        scope.launch {
            val reply = sendIpcCommand("TRANSLATOR_RELAY ${if (enabled) 1 else 0}")
            if (reply != null) {
                applyStatusJson(reply)
                DevConsoleManager.logFoxygen(
                    "Translator PCM relay ${if (enabled) "ENABLED on :${_translatorRelayPort.value}" else "DISABLED"}",
                )
            } else {
                sendPatch(JSONObject().put("translator_relay_enabled", enabled))
            }
        }
    }

    fun setTranslatorRelayPort(port: Int) {
        val clamped = port.coerceIn(1024, 65535)
        _translatorRelayPort.value = clamped
        sendPatch(JSONObject().put("translator_relay_port", clamped))
    }

    fun setInputDevicePolicy(policy: String) {
        _inputDevicePolicy.value = policy
        sendPatch(JSONObject().put("input_device_policy", policy))
    }

    fun setKeepPlayingInVoiceChat(context: Context, keepPlaying: Boolean) {
        val mode = if (keepPlaying) AudioFocusMode.MIX_IGNORE_FOCUS else AudioFocusMode.PAUSE_AND_DUCK
        setAudioFocusMode(context, mode)
        _keepPlayingInVoiceChat.value = keepPlaying
        SongPlayer.refreshAudioFocusPolicy(context)
        SongPlayer.refreshAudioOffloadPolicy(context)
    }

    fun applyCodmPreset(context: Context) {
        applyNamedPreset(context, "codm")
    }

    fun applyNamedPreset(context: Context, presetId: String) {
        setKeepPlayingInVoiceChat(context, true)
        _preset.value = presetId
        scope.launch {
            val reply = sendIpcCommand("PRESET $presetId")
            if (reply != null) {
                applyStatusJson(reply)
                DevConsoleManager.logInfo("MicBridge", "Applied bridge preset: $presetId")
            } else {
                _lastError.value = "Daemon not reachable on ${_ipcHost.value}:${_ipcPort.value}"
            }
        }
    }

    /**
     * Manual connect + app override: updates target IPC endpoint (default 127.0.0.1:8765),
     * locks onto the selected package (e.g. CODM, PUBG, Discord) or force-routes directly,
     * and forces immediate AudioPolicy sync.
     */
    fun manualConnect(
        context: Context,
        targetPkg: String,
        targetLabel: String = "",
        host: String = _ipcHost.value,
        port: Int = _ipcPort.value,
    ) {
        val cleanHost = host.trim().ifBlank { DEFAULT_IPC_HOST }
        val cleanPort = port.coerceIn(1024, 65535)
        val cleanPkg = targetPkg.trim()
        _ipcHost.value = cleanHost
        _ipcPort.value = cleanPort
        _manualTargetPkg.value = cleanPkg
        if (targetLabel.isNotBlank()) _manualTargetLabel.value = targetLabel
        _manualOverride.value = true
        _targetMode.value = "manual"
        _isRoutingEnabled.value = true
        setKeepPlayingInVoiceChat(context, true)

        scope.launch {
            val cmd = if (cleanPkg.isNotEmpty()) "MANUAL_CONNECT $cleanPkg" else "MANUAL_CONNECT"
            val reply = sendIpcCommand(cmd)
            if (reply != null) {
                applyStatusJson(reply)
                sendIpcCommand("LOGS")?.let(::applyLogsJson)
                DevConsoleManager.logInfo(
                    "MicBridge",
                    "Manual connect linked ($cleanHost:$cleanPort -> ${cleanPkg.ifBlank { "FORCE_GLOBAL" }})",
                )
            } else {
                _isDaemonRunning.value = false
                _bridgePhase.value = "OFFLINE"
                _lastError.value = "Manual connect failed on $cleanHost:$cleanPort — start module in fOxygen or run manual shell command."
                DevConsoleManager.logWarning("MicBridge", _lastError.value ?: "Manual connect failed")
            }
        }
    }

    fun updateEndpoint(host: String, port: Int) {
        _ipcHost.value = host.trim().ifBlank { DEFAULT_IPC_HOST }
        _ipcPort.value = port.coerceIn(1024, 65535)
        refreshStatus()
    }

    fun loadSelectableApps(context: Context) {
        scope.launch {
            val merged = LinkedHashMap<String, SelectableBridgeApp>()
            builtInTargetApps.forEach { merged[it.packageName] = it }

            // 1) Try daemon LIST_PACKAGES (sees full UID 2000 package list even across profiles)
            val daemonPkgJson = sendIpcCommand("LIST_PACKAGES")
            if (daemonPkgJson != null) {
                runCatching {
                    val arr = JSONObject(daemonPkgJson).optJSONArray("packages")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val item = arr.optJSONObject(i) ?: continue
                            val pkg = item.optString("pkg", "").trim()
                            if (pkg.isEmpty() || pkg == context.packageName) continue
                            val lbl = item.optString("label", pkg).ifBlank { pkg }
                            val isGame = item.optBoolean("is_game", false) ||
                                pkg.contains("callofduty", ignoreCase = true) ||
                                pkg.contains("codm", ignoreCase = true)
                            val uid = item.optInt("uid", -1)
                            merged[pkg] = SelectableBridgeApp(pkg, lbl, isGame, uid)
                        }
                    }
                }
            }

            // 2) Fallback / augment via Play-compliant MAIN+LAUNCHER package query
            runCatching {
                val pm = context.packageManager
                val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(launcherIntent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(launcherIntent, 0)
                }
                for (ri in resolved) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    if (pkg == context.packageName || merged.containsKey(pkg)) continue
                    val appInfo = ri.activityInfo?.applicationInfo
                    val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
                    val isGame = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                        appInfo?.category == ApplicationInfo.CATEGORY_GAME
                    merged[pkg] = SelectableBridgeApp(pkg, label, isGame, appInfo?.uid ?: -1)
                }
            }

            val sorted = merged.values.sortedWith(
                compareByDescending<SelectableBridgeApp> {
                    it.packageName.contains("callofduty", ignoreCase = true) ||
                        it.packageName.contains("codm", ignoreCase = true)
                }.thenByDescending { it.isGame }
                    .thenBy { it.label.lowercase() },
            )
            _selectableApps.value = sorted
        }
    }

    fun restartAudioPolicy() {
        scope.launch {
            val reply = sendIpcCommand("RESTART_AUDIO")
            if (reply != null) {
                applyStatusJson(reply)
                sendIpcCommand("LOGS")?.let(::applyLogsJson)
            } else {
                _lastError.value = "Daemon not reachable on ${_ipcHost.value}:${_ipcPort.value}"
            }
        }
    }

    fun buildManualShellCommand(): String =
        "MODDIR=\"/data/user_de/0/com.foxygen.manager/files/plugins/spotui_mic_bridge\"; " +
            "[ -d \"\$MODDIR\" ] || MODDIR=\"/data/user_de/0/com.android.shell/axeron/plugins/spotui_mic_bridge\"; " +
            "MODPATH=\"\$MODDIR\" sh \"\$MODDIR/service.sh\""

    fun buildNonRootAdbCommand(): String = AxModulePackager.buildNonRootAdbCommand()

    fun buildFullBridgeReport(context: Context): String = buildString {
        appendLine("=== SPOTUI x CODM MIC BRIDGE v${_daemonVersion.value} DIAGNOSTICS ===")
        appendLine("Endpoint: ${_ipcHost.value}:${_ipcPort.value} | DaemonRunning=${_isDaemonRunning.value} (PID=${_daemonPid.value}) | Privilege=${_executionPrivilege.value}")
        appendLine("Phase=${_bridgePhase.value} | PolicyActive=${_isPolicyActive.value} | Preset=${_preset.value}")
        appendLine("OutputHealth=${_outputHealthLabel.value} | ActualOutputActive=${_actualOutputActive.value} | PlaybackStreams=${_playbackActiveCount.value}")
        appendLine("TranslatorRelay=:${_translatorRelayPort.value} (enabled=${_translatorRelayEnabled.value}, active=${_translatorRelayActive.value}, clients=${_translatorClientCount.value}, teammateCapture=${_teammateCaptureActive.value})")
        appendLine("TargetMode=${_targetMode.value} | AutoOnMic=${_autoOnMic.value} | ManualOverride=${_manualOverride.value}")
        if (_manualTargetPkg.value.isNotBlank()) {
            appendLine("ManualTarget=${_manualTargetLabel.value.ifBlank { _manualTargetPkg.value }} (${_manualTargetPkg.value})")
        }
        appendLine("ActiveMic=${_activeMicLabel.value ?: "none"} (${_activeMicPkg.value ?: "-"}) [${_activeMicSource.value ?: "-"}]")
        appendLine("HAL=${_sampleRateHz.value}Hz (Consumer=${_consumerSampleRateHz.value}Hz) | CommDev=${_commDevice.value.ifBlank { "auto" }} | InputDevice=${_activeInputDevice.value.ifBlank { _inputDevicePolicy.value }}")
        appendLine("RealMicSilenced=${_realMicSilenced.value} | ShellRecordAudioOp=${_shellRecordOp.value.ifBlank { "unknown" }}")
        appendLine("KeepAliveSilence=${_keepAliveSilence.value} | PreferVoipRate=${_preferVoipRate.value} | ForceMono=${_forceMonoInject.value} | DualRender=${_dualRenderSpeaker.value}")
        appendLine("DSP: music=${(_musicGain.value * 100).roundToInt()}% mic=${(_voiceMicGain.value * 100).roundToInt()}% duck=${_duckOnVoice.value}(${(_duckDepth.value * 100).roundToInt()}%) gate=${_micNoiseGateEnabled.value}(${_micNoiseGateThreshold.value.roundToInt()}) hp=${_musicHpHz.value}Hz lp=${_musicLpHz.value}Hz agc=${_agcVoiceEnabled.value} limiter=${_limiterEnabled.value}")
        appendLine("Telemetry: frames=${_framesPumped.value} silence=${_silenceFrames.value} rebuilds=${_policyRebuilds.value} underruns=${_underrunCount.value} uptime=${_uptimeSec.value}s")
        appendLine("LastError: ${_lastError.value ?: "none"}")
        appendLine("ModuleZip: ${AxModulePackager.MODULE_ZIP_FILENAME} | Manager=${_installedManagerLabel.value ?: "none"}")
        appendLine()
        appendLine("=== DAEMON LOGS (${_logFilter.value}: ${_recentLogs.value.size} lines) ===")
        if (_recentLogs.value.isEmpty()) {
            appendLine("(no daemon logs fetched yet)")
        } else {
            _recentLogs.value.forEach { appendLine(it) }
        }
    }

    fun copyLogsToClipboard(context: Context): Boolean {
        return runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                ?: return@runCatching false
            cm.setPrimaryClip(ClipData.newPlainText("SpotUI CODM Bridge Logs", buildFullBridgeReport(context)))
            DevConsoleManager.logInfo("MicBridge", "Copied full bridge diagnostics & logs to clipboard")
            true
        }.getOrDefault(false)
    }

    private fun sendPatch(patch: JSONObject) {
        scope.launch {
            val reply = sendIpcCommand("SET $patch")
            if (reply != null) {
                applyStatusJson(reply)
            } else {
                _isDaemonRunning.value = false
                _bridgePhase.value = "OFFLINE"
                _lastError.value = "Daemon not reachable on ${_ipcHost.value}:${_ipcPort.value}. Flash & enable module in fOxygen / AxManager or use Manual Connect."
            }
        }
    }

    private fun applyStatusJson(raw: String) {
        runCatching {
            val obj = JSONObject(raw)
            val running = obj.optBoolean("running", false)
            _isDaemonRunning.value = running
            if (running) _isModuleInstalled.value = true
            _daemonVersion.value = obj.optString("version", _daemonVersion.value)
            _featureCount.value = obj.optInt("feature_count", _featureCount.value)
            _isRoutingEnabled.value = obj.optBoolean("enabled", _isRoutingEnabled.value)
            _autoOnMic.value = obj.optBoolean("auto_on_mic", _autoOnMic.value)
            _targetMode.value = obj.optString("target_mode", _targetMode.value)
            _manualOverride.value = obj.optBoolean("manual_override", _manualOverride.value)
            _manualTargetPkg.value = obj.optString("manual_target_pkg", _manualTargetPkg.value)
            _manualTargetLabel.value = obj.optString("manual_target_label", _manualTargetLabel.value)
            _isPolicyActive.value = obj.optBoolean("policy_active", false)

            val newPhase = obj.optString(
                "bridge_phase",
                if (_isPolicyActive.value) "ROUTING" else if (_isRoutingEnabled.value && _autoOnMic.value) "WAITING_FOR_MIC" else "DISABLED",
            )
            _bridgePhase.value = newPhase
            _musicGain.value = obj.optDouble("gain", _musicGain.value.toDouble()).toFloat().coerceIn(0f, 1f)
            _voiceMicGain.value = obj.optDouble("mic_gain", _voiceMicGain.value.toDouble()).toFloat().coerceIn(0f, 2.5f)
            _masterOutGain.value = obj.optDouble("master_out_gain", _masterOutGain.value.toDouble()).toFloat().coerceIn(0.1f, 1.5f)
            _mixRealMic.value = obj.optBoolean("mix_mic", _mixRealMic.value)
            _duckOnVoice.value = obj.optBoolean("duck_on_voice", _duckOnVoice.value)
            _duckDepth.value = obj.optDouble("duck_depth", _duckDepth.value.toDouble()).toFloat().coerceIn(0.1f, 0.9f)
            _preset.value = obj.optString("preset", _preset.value)

            _keepAliveSilence.value = obj.optBoolean("keepalive_silence", _keepAliveSilence.value)
            _preferVoipRate.value = obj.optBoolean("prefer_voip_rate", _preferVoipRate.value)
            _forceMonoInject.value = obj.optBoolean("force_mono_inject", _forceMonoInject.value)
            _dualRenderSpeaker.value = obj.optBoolean("dual_render_speaker", _dualRenderSpeaker.value)
            _captureGameAudio.value = obj.optBoolean("capture_game_audio", _captureGameAudio.value)
            _autoRecoverPolicy.value = obj.optBoolean("auto_recover_policy", _autoRecoverPolicy.value)
            _micReleaseHoldMs.value = obj.optInt("mic_release_hold_ms", _micReleaseHoldMs.value)
            _micNoiseGateEnabled.value = obj.optBoolean("mic_noise_gate_enabled", _micNoiseGateEnabled.value)
            _micNoiseGateThreshold.value = obj.optDouble("mic_noise_gate_threshold", _micNoiseGateThreshold.value.toDouble()).toFloat()
            _musicHpHz.value = obj.optInt("music_hp_hz", _musicHpHz.value)
            _musicLpHz.value = obj.optInt("music_lp_hz", _musicLpHz.value)
            _agcVoiceEnabled.value = obj.optBoolean("agc_voice_enabled", _agcVoiceEnabled.value)
            _limiterEnabled.value = obj.optBoolean("limiter_enabled", _limiterEnabled.value)
            _voicePresenceBoost.value = obj.optDouble("voice_presence_boost", _voicePresenceBoost.value.toDouble()).toFloat()
            _verboseHalLogs.value = obj.optBoolean("verbose_hal_logs", _verboseHalLogs.value)
            _translatorCoordEnabled.value = obj.optBoolean("translator_coord_enabled", _translatorCoordEnabled.value)
            _inputDevicePolicy.value = obj.optString("input_device_policy", _inputDevicePolicy.value)

            _micInUse.value = obj.optBoolean("mic_in_use", false)
            _activeMicPkg.value = obj.optString("active_mic_pkg", "").ifBlank { null }
            _activeMicLabel.value = obj.optString("active_mic_label", "").ifBlank { null }
            _activeMicSource.value = obj.optString("active_mic_source", "").ifBlank { null }
            _activeInputDevice.value = obj.optString("active_input_device", "")
            _realMicSilenced.value = obj.optBoolean("real_mic_silenced", false)
            _shellRecordOp.value = obj.optString("shell_record_op", "")
            _commDevice.value = obj.optString("comm_device", "")
            _sampleRateHz.value = obj.optInt("sample_rate", 0)
            _consumerSampleRateHz.value = obj.optInt("consumer_sample_rate", 0)
            _spotuiUid.value = obj.optInt("spotui_uid", -1)
            _daemonPid.value = obj.optInt("pid", 0)

            _musicRms.value = obj.optDouble("music_rms", 0.0).toFloat().coerceIn(0f, 1f)
            _micRms.value = obj.optDouble("mic_rms", 0.0).toFloat().coerceIn(0f, 1f)
            _outPeak.value = obj.optDouble("out_peak", 0.0).toFloat().coerceIn(0f, 1f)
            _duckPct.value = obj.optInt("duck_pct", 0).coerceIn(0, 100)
            _actualOutputActive.value = obj.optBoolean("actual_output_active", false)
            val health = obj.optString("output_health_label", "").ifBlank {
                if (_actualOutputActive.value) "LIVE OUTPUT" else "IDLE"
            }
            _outputHealthLabel.value = health
            _playbackActiveCount.value = obj.optInt("playback_active_count", 0)
            _musicStreamActive.value = obj.optBoolean("music_stream_active", false)
            _nonRootUid.value = obj.optInt("non_root_uid", -1)
            _executionPrivilege.value = obj.optString("execution_privilege", "SHELL_UID_2000_NON_ROOT")
            _translatorRelayEnabled.value = obj.optBoolean("translator_relay_enabled", _translatorRelayEnabled.value)
            _translatorRelayActive.value = obj.optBoolean("translator_relay_active", false)
            _translatorRelayPort.value = obj.optInt("translator_relay_port", _translatorRelayPort.value)
            _translatorClientCount.value = obj.optInt("translator_clients", 0)
            _teammateCaptureActive.value = obj.optBoolean("teammate_capture_active", false)
            _translatorRms.value = obj.optDouble("translator_rms", 0.0).toFloat().coerceIn(0f, 1f)
            _framesPumped.value = obj.optLong("frames_pumped", 0L)
            _silenceFrames.value = obj.optLong("silence_frames", 0L)
            _underrunCount.value = obj.optLong("underrun_count", 0L)
            _policyRebuilds.value = obj.optLong("policy_rebuilds", 0L)
            _uptimeSec.value = obj.optLong("uptime_sec", 0L)

            val errStr = obj.optString("last_error", "")
            _lastError.value = errStr.ifBlank { null }

            if (newPhase != lastMirroredPhase) {
                lastMirroredPhase = newPhase
                DevConsoleManager.logFoxygen(
                    "Phase -> $newPhase (target=${_activeMicPkg.value ?: _targetMode.value}, sr=${_sampleRateHz.value}Hz, out=$health)",
                )
            }
            if (health != lastMirroredOutputHealth) {
                lastMirroredOutputHealth = health
                if (_actualOutputActive.value || _micInUse.value) {
                    DevConsoleManager.logFoxygen("Output health -> $health (mic=${_activeMicPkg.value ?: "none"})")
                }
            }
            if (errStr.isNotBlank() && errStr != lastMirroredError) {
                lastMirroredError = errStr
                DevConsoleManager.logFoxygen("HAL error: $errStr", DevConsoleManager.LogLevel.WARNING)
            }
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
                socket.connect(InetSocketAddress(_ipcHost.value, _ipcPort.value), SOCKET_TIMEOUT_MS)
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
            runCatching { File(path).exists() }.getOrDefault(false)
        }
    }
}
