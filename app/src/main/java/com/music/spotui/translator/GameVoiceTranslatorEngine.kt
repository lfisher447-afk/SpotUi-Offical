package com.music.spotui.translator

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import com.music.spotui.accessibility.GameTranslatorEngine
import com.music.spotui.data.bridge.MicBridgeController
import com.music.spotui.util.DevConsoleManager
import com.music.spotui.util.DevConsoleManager.LogLevel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.vosk.LibVosk
import org.vosk.LogLevel as VoskLogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.io.EOFException
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.sqrt

data class CaptionHistoryEntry(
    val originalText: String,
    val translatedText: String,
    val detectedLangCode: String,
    val targetLangCode: String,
    val engineBadge: String,
    val latencyMs: Long,
    val timestampMs: Long,
)

data class CaptionState(
    val originalText: String = "",
    val translatedText: String = "",
    val detectedLangCode: String = "auto",
    val targetLangCode: String = "en",
    val engineUsed: TranslationEngineBackend = TranslationEngineBackend.HYBRID_CASCADE,
    val latencyMs: Long = 0L,
    val captureActive: Boolean = false,
    val captureModeLabel: String = "Idle",
    val voskReady: Boolean = false,
    val rmsLevel: Float = 0f,
    val speechBandActive: Boolean = false,
    val zcrHzEstimate: Int = 0,
    val recentCaptions: List<CaptionHistoryEntry> = emptyList(),
    val captionVisible: Boolean = false,
    val lastSpeechAtMs: Long = 0L,
    val captureSourceId: String = VoiceCaptureSource.AUTO_SMART.id,
    val usingFoxygenRelay: Boolean = false,
    val statusMessage: String = "Ready · Auto Smart Capture",
    val lastError: String? = null,
)

/**
 * Low-latency, zero-mic-locking Live Game Voice Translator pipeline.
 *
 * Captures teammate voice chat & internal game audio either via:
 * 1) **f0xygen Non-Root TCP PCM Relay** (`127.0.0.1:8766`, 16 kHz mono s16le from `MicBridgeDaemon`), or
 * 2) **AudioPlaybackCaptureConfiguration + MediaProjection** (excluding SpotUI's own UID),
 * then transcribes speech locally on [Dispatchers.IO] via Vosk, auto-detects teammate language,
 * routes translation through [MultiEngineTranslationRouter], and hides captions automatically
 * after configurable silence (default 4,000 ms).
 */
object GameVoiceTranslatorEngine {
    private const val TAG = "GameVoiceTranslator"
    private const val SAMPLE_RATE_HZ = 16_000
    private const val PARTIAL_DEBOUNCE_MS = 380L
    private const val TEAMMATE_DUCK_HOLD_MS = 1_500L
    private const val SPEECH_HANGOVER_MS = 420L
    private const val MAX_RECENT_CAPTIONS = 20

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _captionState = MutableStateFlow(CaptionState())
    val captionState: StateFlow<CaptionState> = _captionState.asStateFlow()

    private val _teammateSpeaking = MutableStateFlow(false)
    val teammateSpeaking: StateFlow<Boolean> = _teammateSpeaking.asStateFlow()

    @Volatile
    private var mediaProjection: MediaProjection? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var relaySocket: Socket? = null

    @Volatile
    private var voskModel: Model? = null

    @Volatile
    private var voskRecognizer: Recognizer? = null

    private var captureJob: Job? = null
    private var silenceWatchdogJob: Job? = null
    private var partialTranslateJob: Job? = null
    private var finalTranslateJob: Job? = null

    @Volatile
    private var lastPartialTranslatedAtMs: Long = 0L

    @Volatile
    private var lastPartialKey: String = ""

    @Volatile
    private var lastFinalKey: String = ""

    @Volatile
    private var lastVoiceEnergyAtMs: Long = 0L

    @Volatile
    private var lastNoVoskNoticeAtMs: Long = 0L

    fun isCaptureActive(): Boolean = _captionState.value.captureActive

    fun startSmartCapture(context: Context) {
        val app = context.applicationContext
        val config = TranslationEnginePreferences.hydrateIfNeeded(app)
        val daemonRunning = MicBridgeController.isDaemonRunning.value
        val useRelay = config.captureSource == VoiceCaptureSource.FOXYGEN_DAEMON ||
            (config.captureSource == VoiceCaptureSource.AUTO_SMART && daemonRunning)

        if (useRelay) {
            DevConsoleManager.logTranslator("Smart Capture routing -> f0xygen Teammate Relay (source=${config.captureSource.id}, daemon=$daemonRunning)")
            startWithFoxygenRelay(app)
        } else if (config.captureSource == VoiceCaptureSource.MICROPHONE_FALLBACK) {
            DevConsoleManager.logTranslator("Smart Capture routing -> Mic Speech Fallback")
            GameTranslatorEngine.startListening(app)
        } else {
            DevConsoleManager.logTranslator("Smart Capture routing -> MediaProjection Internal Game Audio")
            requestInternalCapture(app)
        }
    }

    fun requestInternalCapture(context: Context) {
        MediaProjectionPermissionActivity.launch(context.applicationContext)
    }

    fun startWithFoxygenRelay(context: Context) {
        val app = context.applicationContext
        stopCaptureInternal(app, notifyService = false)

        val config = TranslationEnginePreferences.hydrateIfNeeded(app)
        val targetCode = GameTranslatorEngine.targetLangFlow.value
        val voskDir = TranslatorModelManager.voskModelDir(app)
        val hasVosk = TranslatorModelManager.isVoskModelValid(voskDir)
        val port = MicBridgeController.translatorRelayPort.value

        MicBridgeController.setTranslatorRelayEnabled(true)

        _captionState.value = _captionState.value.copy(
            captureActive = true,
            captureSourceId = VoiceCaptureSource.FOXYGEN_DAEMON.id,
            usingFoxygenRelay = true,
            captureModeLabel = if (hasVosk) "f0xygen Relay :$port · Vosk" else "f0xygen Relay :$port (Pack Needed)",
            voskReady = hasVosk,
            targetLangCode = targetCode,
            engineUsed = config.engineBackend,
            lastError = null,
            statusMessage = if (hasVosk) {
                "Connected to f0xygen Teammate Relay (:$port) · Mic unlocked"
            } else {
                "f0xygen Relay (:$port) active · Download Vosk speech pack below for transcription"
            },
        )

        com.music.spotui.di.PlaybackAutomationManager.ensureStarted(app)
        ensureSilenceWatchdog(app)

        captureJob = engineScope.launch {
            runFoxygenRelayLoop(app, port)
        }
    }

    fun startWithMediaProjection(
        context: Context,
        resultCode: Int,
        resultData: Intent,
    ) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            _captionState.value = _captionState.value.copy(
                captureActive = false,
                lastError = "Internal game audio capture requires Android 10 or newer",
                statusMessage = "Android 10+ required for internal game capture",
            )
            return
        }

        val hasRecordPerm = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasRecordPerm) {
            _captionState.value = _captionState.value.copy(
                captureActive = false,
                lastError = "RECORD_AUDIO permission missing",
                statusMessage = "Microphone API permission needed for AudioPlaybackCapture",
            )
            return
        }

        stopCaptureInternal(app, notifyService = false)

        val projectionManager = app.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val projection = runCatching {
            projectionManager?.getMediaProjection(resultCode, resultData)
        }.onFailure { err ->
            DevConsoleManager.log(LogLevel.ERROR, TAG, "getMediaProjection failed: ${err.message}", err)
            _captionState.value = _captionState.value.copy(
                captureActive = false,
                lastError = err.message ?: "MediaProjection blocked by Android",
                statusMessage = "Could not bind MediaProjection (${err.message ?: "retry"})",
            )
        }.getOrNull() ?: return

        val projectionCallback = object : MediaProjection.Callback() {
            override fun onStop() {
                DevConsoleManager.log(LogLevel.INFO, TAG, "MediaProjection stopped by system")
                stopCapture(app)
            }
        }
        runCatching { projection.registerCallback(projectionCallback, null) }
        mediaProjection = projection

        val config = TranslationEnginePreferences.hydrateIfNeeded(app)
        val targetCode = GameTranslatorEngine.targetLangFlow.value
        val voskDir = TranslatorModelManager.voskModelDir(app)
        val hasVosk = TranslatorModelManager.isVoskModelValid(voskDir)

        _captionState.value = _captionState.value.copy(
            captureActive = true,
            captureSourceId = VoiceCaptureSource.INTERNAL_GAME_AUDIO.id,
            usingFoxygenRelay = false,
            captureModeLabel = if (hasVosk) "Internal Game Audio · Vosk" else "Internal Audio (Model Needed)",
            voskReady = hasVosk,
            targetLangCode = targetCode,
            engineUsed = config.engineBackend,
            lastError = null,
            statusMessage = if (hasVosk) {
                "Capturing internal game audio (Mic free)"
            } else {
                "Internal capture active · Download Vosk speech pack in Settings → Translations"
            },
        )

        com.music.spotui.di.PlaybackAutomationManager.ensureStarted(app)
        ensureSilenceWatchdog(app)

        captureJob = engineScope.launch {
            runInternalCaptureLoop(app, projection)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun runInternalCaptureLoop(
        app: Context,
        projection: MediaProjection,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return

        var agcGain = 1.0f
        try {
            val config = TranslationEnginePreferences.hydrateIfNeeded(app)
            val playbackConfigBuilder = AudioPlaybackCaptureConfiguration.Builder(projection)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            if (config.excludeOwnMusicUid) {
                playbackConfigBuilder.excludeUid(Process.myUid())
            }
            val playbackConfig = playbackConfigBuilder.build()

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()

            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(3200)
            val bufferBytes = (minBuf * 2).coerceAtLeast(4096)

            val record = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setAudioPlaybackCaptureConfig(playbackConfig)
                .build()
            audioRecord = record

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                throw IllegalStateException("AudioRecord failed to initialize for AudioPlaybackCapture")
            }

            val modelDir = TranslatorModelManager.voskModelDir(app)
            loadVoskModelIfAvailable(modelDir, "Internal Game Audio · Vosk")

            record.startRecording()
            DevConsoleManager.logTranslator("AudioPlaybackCapture active at ${SAMPLE_RATE_HZ}Hz mono")

            val readShorts = ShortArray(bufferBytes / 2)
            val byteBuf = ByteBuffer.allocate(readShorts.size * 2).order(ByteOrder.LITTLE_ENDIAN)

            while (engineScope.isActive && _captionState.value.captureActive) {
                val count = record.read(readShorts, 0, readShorts.size)
                if (count < 0) {
                    if (count == AudioRecord.ERROR_INVALID_OPERATION || count == AudioRecord.ERROR_DEAD_OBJECT) {
                        throw IllegalStateException("AudioRecord stream ended ($count)")
                    }
                    delay(20L)
                    continue
                }
                if (count == 0) {
                    delay(10L)
                    continue
                }
                agcGain = processCapturedPcmSamples(
                    app = app,
                    samples = readShorts,
                    count = count,
                    byteBuf = byteBuf,
                    modelDir = modelDir,
                    currentAgcGain = agcGain,
                    voskLabel = "Internal Game Audio · Vosk",
                )
            }
        } catch (_: CancellationException) {
            // Expected on clean stop
        } catch (t: Throwable) {
            DevConsoleManager.logTranslator("Internal audio capture loop error: ${t.message}", LogLevel.ERROR)
            _captionState.value = _captionState.value.copy(
                captureActive = false,
                usingFoxygenRelay = false,
                lastError = t.message ?: t.javaClass.simpleName,
                statusMessage = "Internal audio stopped: ${t.message ?: "permission/device error"}",
            )
        } finally {
            _teammateSpeaking.value = false
            releaseCaptureResources()
        }
    }

    private suspend fun runFoxygenRelayLoop(
        app: Context,
        port: Int,
    ) {
        val modelDir = TranslatorModelManager.voskModelDir(app)
        loadVoskModelIfAvailable(modelDir, "f0xygen Relay :$port · Vosk")

        val rawBytes = ByteArray(3_200) // 100 ms of 16 kHz mono s16le PCM
        val shorts = ShortArray(rawBytes.size / 2)
        val byteBuf = ByteBuffer.allocate(rawBytes.size).order(ByteOrder.LITTLE_ENDIAN)
        var agcGain = 1.0f
        var reconnectAttempt = 0

        try {
            while (engineScope.isActive && _captionState.value.captureActive) {
                var socket: Socket? = null
                try {
                    socket = Socket().apply {
                        tcpNoDelay = true
                        soTimeout = 3_000
                        connect(InetSocketAddress("127.0.0.1", port), 2_500)
                    }
                    relaySocket = socket
                    reconnectAttempt = 0
                    DevConsoleManager.logTranslator("Connected to f0xygen PCM relay at 127.0.0.1:$port (16kHz mono s16le)")

                    val input = socket.getInputStream()
                    var leftover = false
                    var leftoverByte = 0

                    while (engineScope.isActive && _captionState.value.captureActive) {
                        val read = try {
                            input.read(rawBytes)
                        } catch (_: SocketTimeoutException) {
                            // Normal idle silence when teammates/game aren't emitting packets
                            val now = System.currentTimeMillis()
                            if (_teammateSpeaking.value && now - lastVoiceEnergyAtMs >= TEAMMATE_DUCK_HOLD_MS) {
                                _teammateSpeaking.value = false
                            }
                            _captionState.value = _captionState.value.copy(rmsLevel = 0f, speechBandActive = false)
                            GameTranslatorEngine.updateExternalRms(0f)
                            continue
                        }
                        if (read < 0) throw EOFException("f0xygen relay closed")
                        if (read == 0) continue

                        var offset = 0
                        var sampleCount = 0
                        if (leftover) {
                            val hi = rawBytes[0].toInt()
                            val lo = leftoverByte and 0xFF
                            shorts[sampleCount++] = ((hi shl 8) or lo).toShort()
                            leftover = false
                            offset = 1
                        }
                        while (offset + 1 < read) {
                            val lo = rawBytes[offset].toInt() and 0xFF
                            val hi = rawBytes[offset + 1].toInt()
                            shorts[sampleCount++] = ((hi shl 8) or lo).toShort()
                            offset += 2
                        }
                        if (offset < read) {
                            leftover = true
                            leftoverByte = rawBytes[offset].toInt()
                        }

                        if (sampleCount > 0) {
                            agcGain = processCapturedPcmSamples(
                                app = app,
                                samples = shorts,
                                count = sampleCount,
                                byteBuf = byteBuf,
                                modelDir = modelDir,
                                currentAgcGain = agcGain,
                                voskLabel = "f0xygen Relay :$port · Vosk",
                            )
                        }
                    }
                } catch (_: CancellationException) {
                    throw CancellationException("Relay stopped")
                } catch (err: Throwable) {
                    runCatching { socket?.close() }
                    relaySocket = null
                    reconnectAttempt++
                    DevConsoleManager.logTranslator(
                        "f0xygen relay stream retry #$reconnectAttempt: ${err.message}",
                        LogLevel.WARNING,
                    )
                    if (reconnectAttempt > 3) {
                        throw err
                    }
                    _captionState.value = _captionState.value.copy(
                        statusMessage = "Reconnecting f0xygen Relay :$port ($reconnectAttempt/3)…",
                    )
                    delay(850L)
                }
            }
        } catch (_: CancellationException) {
            // Clean shutdown
        } catch (t: Throwable) {
            DevConsoleManager.logTranslator("f0xygen Relay stopped: ${t.message}", LogLevel.ERROR)
            _captionState.value = _captionState.value.copy(
                captureActive = false,
                usingFoxygenRelay = false,
                lastError = t.message ?: "f0xygen Relay unavailable",
                statusMessage = "f0xygen Relay offline (${t.message ?: "start daemon in Bridge tab"})",
            )
        } finally {
            _teammateSpeaking.value = false
            releaseCaptureResources()
        }
    }

    private fun loadVoskModelIfAvailable(modelDir: File, activeLabel: String) {
        if (!TranslatorModelManager.isVoskModelValid(modelDir)) return
        runCatching {
            LibVosk.setLogLevel(VoskLogLevel.WARNINGS)
            val loaded = Model(modelDir.absolutePath)
            voskModel = loaded
            voskRecognizer = Recognizer(loaded, SAMPLE_RATE_HZ.toFloat())
            _captionState.value = _captionState.value.copy(
                voskReady = true,
                captureModeLabel = activeLabel,
            )
            DevConsoleManager.logTranslator("Vosk ASR model loaded ($activeLabel)")
        }.onFailure { err ->
            DevConsoleManager.logTranslator("Vosk model init failed: ${err.message}", LogLevel.WARNING)
            _captionState.value = _captionState.value.copy(
                voskReady = false,
                lastError = "Vosk init failed: ${err.message}",
            )
        }
    }

    private fun processCapturedPcmSamples(
        app: Context,
        samples: ShortArray,
        count: Int,
        byteBuf: ByteBuffer,
        modelDir: File,
        currentAgcGain: Float,
        voskLabel: String,
    ): Float {
        val liveConfig = TranslationEnginePreferences.state.value
        var agcGain = currentAgcGain

        var sumSq = 0.0
        for (i in 0 until count) {
            val s = samples[i] / 32768.0
            sumSq += s * s
        }
        val rms = sqrt(sumSq / count.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
        val now = System.currentTimeMillis()
        val (isSpeechFrame, zcrHz) = isSpeechLikeFrame(samples, count, rms, liveConfig.noiseGateLevel)

        if (isSpeechFrame) {
            lastVoiceEnergyAtMs = now
            if (!_teammateSpeaking.value) _teammateSpeaking.value = true
        } else if (_teammateSpeaking.value && now - lastVoiceEnergyAtMs >= TEAMMATE_DUCK_HOLD_MS) {
            _teammateSpeaking.value = false
        }
        val aboveGate = isSpeechFrame || (now - lastVoiceEnergyAtMs <= SPEECH_HANGOVER_MS && rms >= liveConfig.noiseGateLevel * 0.55f)

        if (liveConfig.internalAgcEnabled && aboveGate && rms > 0.004f) {
            val desiredGain = (0.15f / rms).coerceIn(0.75f, 4.8f)
            agcGain = agcGain * 0.85f + desiredGain * 0.15f
        } else if (!aboveGate) {
            agcGain = agcGain * 0.92f + 1.0f * 0.08f
        }

        byteBuf.clear()
        for (i in 0 until count) {
            val sample = if (!aboveGate) {
                0
            } else {
                (samples[i] * agcGain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            }
            byteBuf.putShort(sample.toShort())
        }
        val pcmBytes = byteBuf.array()
        val pcmByteCount = count * 2

        _captionState.value = _captionState.value.copy(
            rmsLevel = (rms * 3.5f).coerceIn(0f, 1f),
            speechBandActive = aboveGate,
            zcrHzEstimate = zcrHz,
        )
        GameTranslatorEngine.updateExternalRms((rms * 3.5f).coerceIn(0f, 1f))

        val rec = voskRecognizer
        if (rec != null) {
            val isFinal = rec.acceptWaveForm(pcmBytes, pcmByteCount)
            if (isFinal) {
                val spoken = GamingCalloutLexicon.cleanAsrTranscript(extractVoskField(rec.result, "text"))
                if (spoken.isNotBlank()) {
                    lastPartialKey = ""
                    submitRecognizedPhrase(app, spoken, isFinal = true)
                }
            } else {
                val partial = GamingCalloutLexicon.cleanAsrTranscript(extractVoskField(rec.partialResult, "partial"))
                val partialKey = GamingCalloutLexicon.normalizeComparisonKey(partial)
                if (
                    (partial.length >= 5 || ' ' in partial) &&
                    partialKey != lastPartialKey &&
                    now - lastPartialTranslatedAtMs >= PARTIAL_DEBOUNCE_MS
                ) {
                    lastPartialKey = partialKey
                    lastPartialTranslatedAtMs = now
                    submitRecognizedPhrase(app, partial, isFinal = false)
                }
            }
        } else if (TranslatorModelManager.isVoskModelValid(modelDir)) {
            loadVoskModelIfAvailable(modelDir, voskLabel)
        } else if (isSpeechFrame && now - lastNoVoskNoticeAtMs > 6_000L) {
            lastNoVoskNoticeAtMs = now
            _captionState.value = _captionState.value.copy(
                statusMessage = "Speech audio detected (${zcrHz}Hz) · Download Vosk pack in Translations settings to transcribe",
            )
        }
        return agcGain
    }

    internal fun extractVoskField(jsonText: String?, key: String): String {
        if (jsonText.isNullOrBlank()) return ""
        return runCatching {
            JSONObject(jsonText).optString(key).trim()
        }.getOrDefault("")
    }

    fun translateManualText(
        context: Context,
        rawText: String,
        sourceHint: String = GameTranslatorEngine.sourceLangFlow.value,
        targetLang: String = GameTranslatorEngine.targetLangFlow.value,
        recordHistory: Boolean = true,
    ) {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return
        val app = context.applicationContext
        ensureSilenceWatchdog(app)
        partialTranslateJob?.cancel()
        finalTranslateJob?.cancel()
        finalTranslateJob = engineScope.launch {
            executeTranslationAndPublish(
                context = app,
                phrase = cleaned,
                sourceHint = sourceHint,
                targetLang = targetLang,
                isFinal = recordHistory,
            )
        }
    }

    private fun submitRecognizedPhrase(
        app: Context,
        phrase: String,
        isFinal: Boolean,
    ) {
        val sourceHint = GameTranslatorEngine.sourceLangFlow.value
        val targetLang = GameTranslatorEngine.targetLangFlow.value
        val normKey = GamingCalloutLexicon.normalizeComparisonKey(phrase)
        if (isFinal) {
            partialTranslateJob?.cancel()
            if (normKey.isNotEmpty() && normKey == lastFinalKey) return
            lastFinalKey = normKey
            finalTranslateJob?.cancel()
            finalTranslateJob = engineScope.launch {
                executeTranslationAndPublish(
                    context = app,
                    phrase = phrase,
                    sourceHint = sourceHint,
                    targetLang = targetLang,
                    isFinal = true,
                )
            }
        } else {
            partialTranslateJob?.cancel()
            partialTranslateJob = engineScope.launch {
                delay(140L)
                if (finalTranslateJob?.isActive == true) return@launch
                executeTranslationAndPublish(
                    context = app,
                    phrase = phrase,
                    sourceHint = sourceHint,
                    targetLang = targetLang,
                    isFinal = false,
                )
            }
        }
    }

    private suspend fun executeTranslationAndPublish(
        context: Context,
        phrase: String,
        sourceHint: String,
        targetLang: String,
        isFinal: Boolean,
    ) {
        val routed = MultiEngineTranslationRouter.translate(
            context = context,
            rawText = phrase,
            sourceHint = sourceHint,
            targetLang = targetLang,
        )
        val now = System.currentTimeMillis()
        val prevState = _captionState.value
        val updatedHistory = if (isFinal && routed.translatedText.isNotBlank()) {
            val entry = CaptionHistoryEntry(
                originalText = routed.originalText,
                translatedText = routed.translatedText,
                detectedLangCode = routed.detectedSourceLang,
                targetLangCode = routed.targetLang,
                engineBadge = routed.engineUsed.badge,
                latencyMs = routed.latencyMs,
                timestampMs = now,
            )
            val head = prevState.recentCaptions.firstOrNull()
            if (head != null && head.originalText.equals(entry.originalText, ignoreCase = true) && now - head.timestampMs < 2_500L) {
                prevState.recentCaptions
            } else {
                (listOf(entry) + prevState.recentCaptions).take(MAX_RECENT_CAPTIONS)
            }
        } else {
            prevState.recentCaptions
        }
        _captionState.value = prevState.copy(
            originalText = routed.originalText,
            translatedText = routed.translatedText,
            detectedLangCode = routed.detectedSourceLang,
            targetLangCode = routed.targetLang,
            engineUsed = routed.engineUsed,
            latencyMs = routed.latencyMs,
            recentCaptions = updatedHistory,
            captionVisible = true,
            lastSpeechAtMs = now,
            statusMessage = "${routed.engineUsed.badge} · ${routed.detectedSourceLang.uppercase(Locale.US)} → ${routed.targetLang.uppercase(Locale.US)} (${routed.latencyMs}ms)",
            lastError = null,
        )
        GameTranslatorEngine.publishExternalTranslation(
            original = routed.originalText,
            translated = routed.translatedText,
            detectedLang = routed.detectedSourceLang,
            targetLang = routed.targetLang,
            statusHint = "${routed.engineUsed.badge} · ${routed.detectedSourceLang.uppercase(Locale.US)} → ${routed.targetLang.uppercase(Locale.US)}",
            recordHistory = isFinal,
        )
    }

    internal fun isSpeechLikeFrame(
        samples: ShortArray,
        count: Int,
        rms: Float,
        noiseGateLevel: Float,
    ): Pair<Boolean, Int> {
        if (count <= 1 || rms < noiseGateLevel) return false to 0
        var crossings = 0
        var prevSign = samples[0] >= 0
        for (i in 1 until count) {
            val sign = samples[i] >= 0
            if (sign != prevSign) {
                crossings++
                prevSign = sign
            }
        }
        val zcrHz = ((crossings.toLong() * SAMPLE_RATE_HZ) / (2L * count)).toInt()
        val inSpeechBand = zcrHz in 140..3_800
        val highEnergySpeech = rms >= noiseGateLevel * 2.5f && zcrHz in 90..4_500
        return (inSpeechBand || highEnergySpeech) to zcrHz
    }

    fun clearRecentHistory() {
        _captionState.value = _captionState.value.copy(recentCaptions = emptyList())
    }

    private fun ensureSilenceWatchdog(context: Context) {
        if (silenceWatchdogJob?.isActive == true) return
        silenceWatchdogJob = engineScope.launch {
            while (isActive) {
                delay(350L)
                val snap = _captionState.value
                val autoHideMs = TranslationEnginePreferences.hydrateIfNeeded(context).autoHideSilenceMs
                if (snap.captionVisible && snap.lastSpeechAtMs > 0L) {
                    val silenceAge = System.currentTimeMillis() - snap.lastSpeechAtMs
                    if (silenceAge >= autoHideMs) {
                        _captionState.value = _captionState.value.copy(captionVisible = false)
                    }
                }
                if (!snap.captureActive && !snap.captionVisible) {
                    break
                }
            }
        }
    }

    fun shouldHideCaptionAfterSilence(
        lastSpeechAtMs: Long,
        nowMs: Long,
        autoHideSilenceMs: Long,
    ): Boolean = lastSpeechAtMs > 0L && (nowMs - lastSpeechAtMs) >= autoHideSilenceMs

    fun stopCapture(context: Context) {
        stopCaptureInternal(context.applicationContext, notifyService = true)
    }

    private fun stopCaptureInternal(app: Context, notifyService: Boolean) {
        captureJob?.cancel()
        captureJob = null
        partialTranslateJob?.cancel()
        partialTranslateJob = null
        finalTranslateJob?.cancel()
        finalTranslateJob = null
        _teammateSpeaking.value = false
        releaseCaptureResources()
        _captionState.value = _captionState.value.copy(
            captureActive = false,
            usingFoxygenRelay = false,
            rmsLevel = 0f,
            speechBandActive = false,
            captureModeLabel = "Idle",
            statusMessage = "Game audio translator paused",
        )
        if (notifyService) {
            runCatching {
                com.music.spotui.ui.notification.PlaybackService.demoteMediaProjection(app)
            }
        }
    }

    private fun releaseCaptureResources() {
        runCatching { relaySocket?.close() }
        relaySocket = null

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null

        runCatching { voskRecognizer?.close() }
        voskRecognizer = null

        runCatching { voskModel?.close() }
        voskModel = null

        runCatching { mediaProjection?.stop() }
        mediaProjection = null
    }
}
