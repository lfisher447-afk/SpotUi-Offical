package com.music.spotui.ui.screens.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.spotui.data.bridge.AxModulePackager
import com.music.spotui.data.bridge.MicBridgeController
import com.music.spotui.ui.theme.AppPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioBridgeSettingsCard(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val isAxInstalled by MicBridgeController.isAxManagerInstalled.collectAsStateWithLifecycle()
    val isFoxygenInstalled by MicBridgeController.isFoxygenInstalled.collectAsStateWithLifecycle()
    val installedManagerLabel by MicBridgeController.installedManagerLabel.collectAsStateWithLifecycle()
    val isModuleInstalled by MicBridgeController.isModuleInstalled.collectAsStateWithLifecycle()
    val isDaemonRunning by MicBridgeController.isDaemonRunning.collectAsStateWithLifecycle()
    val daemonVersion by MicBridgeController.daemonVersion.collectAsStateWithLifecycle()
    val featureCount by MicBridgeController.featureCount.collectAsStateWithLifecycle()

    val isRoutingEnabled by MicBridgeController.isRoutingEnabled.collectAsStateWithLifecycle()
    val autoOnMic by MicBridgeController.autoOnMic.collectAsStateWithLifecycle()
    val targetMode by MicBridgeController.targetMode.collectAsStateWithLifecycle()
    val manualOverride by MicBridgeController.manualOverride.collectAsStateWithLifecycle()
    val manualTargetPkg by MicBridgeController.manualTargetPkg.collectAsStateWithLifecycle()
    val manualTargetLabel by MicBridgeController.manualTargetLabel.collectAsStateWithLifecycle()
    val isPolicyActive by MicBridgeController.isPolicyActive.collectAsStateWithLifecycle()
    val bridgePhase by MicBridgeController.bridgePhase.collectAsStateWithLifecycle()
    val preset by MicBridgeController.preset.collectAsStateWithLifecycle()

    val musicGain by MicBridgeController.musicGain.collectAsStateWithLifecycle()
    val voiceMicGain by MicBridgeController.voiceMicGain.collectAsStateWithLifecycle()
    val masterOutGain by MicBridgeController.masterOutGain.collectAsStateWithLifecycle()
    val mixRealMic by MicBridgeController.mixRealMic.collectAsStateWithLifecycle()
    val duckOnVoice by MicBridgeController.duckOnVoice.collectAsStateWithLifecycle()
    val duckDepth by MicBridgeController.duckDepth.collectAsStateWithLifecycle()
    val keepPlayingInVoiceChat by MicBridgeController.keepPlayingInVoiceChat.collectAsStateWithLifecycle()

    val keepAliveSilence by MicBridgeController.keepAliveSilence.collectAsStateWithLifecycle()
    val preferVoipRate by MicBridgeController.preferVoipRate.collectAsStateWithLifecycle()
    val forceMonoInject by MicBridgeController.forceMonoInject.collectAsStateWithLifecycle()
    val dualRenderSpeaker by MicBridgeController.dualRenderSpeaker.collectAsStateWithLifecycle()
    val captureGameAudio by MicBridgeController.captureGameAudio.collectAsStateWithLifecycle()
    val autoRecoverPolicy by MicBridgeController.autoRecoverPolicy.collectAsStateWithLifecycle()
    val micReleaseHoldMs by MicBridgeController.micReleaseHoldMs.collectAsStateWithLifecycle()
    val micNoiseGateEnabled by MicBridgeController.micNoiseGateEnabled.collectAsStateWithLifecycle()
    val micNoiseGateThreshold by MicBridgeController.micNoiseGateThreshold.collectAsStateWithLifecycle()
    val musicHpHz by MicBridgeController.musicHpHz.collectAsStateWithLifecycle()
    val musicLpHz by MicBridgeController.musicLpHz.collectAsStateWithLifecycle()
    val agcVoiceEnabled by MicBridgeController.agcVoiceEnabled.collectAsStateWithLifecycle()
    val limiterEnabled by MicBridgeController.limiterEnabled.collectAsStateWithLifecycle()
    val voicePresenceBoost by MicBridgeController.voicePresenceBoost.collectAsStateWithLifecycle()
    val verboseHalLogs by MicBridgeController.verboseHalLogs.collectAsStateWithLifecycle()
    val translatorCoordEnabled by MicBridgeController.translatorCoordEnabled.collectAsStateWithLifecycle()
    val inputDevicePolicy by MicBridgeController.inputDevicePolicy.collectAsStateWithLifecycle()

    val micInUse by MicBridgeController.micInUse.collectAsStateWithLifecycle()
    val activeMicPkg by MicBridgeController.activeMicPkg.collectAsStateWithLifecycle()
    val activeMicLabel by MicBridgeController.activeMicLabel.collectAsStateWithLifecycle()
    val activeMicSource by MicBridgeController.activeMicSource.collectAsStateWithLifecycle()
    val activeInputDevice by MicBridgeController.activeInputDevice.collectAsStateWithLifecycle()
    val sampleRateHz by MicBridgeController.sampleRateHz.collectAsStateWithLifecycle()
    val consumerSampleRateHz by MicBridgeController.consumerSampleRateHz.collectAsStateWithLifecycle()
    val realMicSilenced by MicBridgeController.realMicSilenced.collectAsStateWithLifecycle()
    val shellRecordOp by MicBridgeController.shellRecordOp.collectAsStateWithLifecycle()
    val daemonPid by MicBridgeController.daemonPid.collectAsStateWithLifecycle()
    val lastError by MicBridgeController.lastError.collectAsStateWithLifecycle()
    val recentLogs by MicBridgeController.recentLogs.collectAsStateWithLifecycle()
    val logFilter by MicBridgeController.logFilter.collectAsStateWithLifecycle()

    val musicRms by MicBridgeController.musicRms.collectAsStateWithLifecycle()
    val micRms by MicBridgeController.micRms.collectAsStateWithLifecycle()
    val outPeak by MicBridgeController.outPeak.collectAsStateWithLifecycle()
    val duckPct by MicBridgeController.duckPct.collectAsStateWithLifecycle()
    val framesPumped by MicBridgeController.framesPumped.collectAsStateWithLifecycle()
    val silenceFrames by MicBridgeController.silenceFrames.collectAsStateWithLifecycle()
    val underrunCount by MicBridgeController.underrunCount.collectAsStateWithLifecycle()
    val policyRebuilds by MicBridgeController.policyRebuilds.collectAsStateWithLifecycle()
    val uptimeSec by MicBridgeController.uptimeSec.collectAsStateWithLifecycle()

    val actualOutputActive by MicBridgeController.actualOutputActive.collectAsStateWithLifecycle()
    val outputHealthLabel by MicBridgeController.outputHealthLabel.collectAsStateWithLifecycle()
    val executionPrivilege by MicBridgeController.executionPrivilege.collectAsStateWithLifecycle()
    val translatorRelayEnabled by MicBridgeController.translatorRelayEnabled.collectAsStateWithLifecycle()
    val translatorRelayActive by MicBridgeController.translatorRelayActive.collectAsStateWithLifecycle()
    val translatorRelayPort by MicBridgeController.translatorRelayPort.collectAsStateWithLifecycle()
    val translatorClientCount by MicBridgeController.translatorClientCount.collectAsStateWithLifecycle()
    val teammateCaptureActive by MicBridgeController.teammateCaptureActive.collectAsStateWithLifecycle()

    val ipcHost by MicBridgeController.ipcHost.collectAsStateWithLifecycle()
    val ipcPort by MicBridgeController.ipcPort.collectAsStateWithLifecycle()
    val selectableApps by MicBridgeController.selectableApps.collectAsStateWithLifecycle()

    var isExportingZip by remember { mutableStateOf(false) }
    var lastExportedPath by remember { mutableStateOf<String?>(null) }
    var lastExportedUri by remember { mutableStateOf<Uri?>(null) }
    var showManualConnect by remember { mutableStateOf(false) }
    var showProDsp by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(true) }
    var showAppPickerDialog by remember { mutableStateOf(false) }

    var hostInput by remember(ipcHost) { mutableStateOf(ipcHost) }
    var portInput by remember(ipcPort) { mutableStateOf(ipcPort.toString()) }
    var customPkgInput by remember(manualTargetPkg) { mutableStateOf(manualTargetPkg) }
    var appSearchQuery by remember { mutableStateOf("") }

    LaunchedEffect(showDiagnostics) {
        while (isActive) {
            MicBridgeController.refreshStatus(context, includeLogs = showDiagnostics)
            delay(1_800L)
        }
    }

    val isLiveRoutingPhase = bridgePhase == "ROUTING" || bridgePhase == "MANUAL_ROUTING"
    val (badgeLabel, badgeBg, badgeFg) = when {
        isDaemonRunning && isLiveRoutingPhase && isPolicyActive -> Triple(
            if (bridgePhase == "MANUAL_ROUTING") "MANUAL · ${sampleRateHz / 1000} kHz" else "ROUTING · ${sampleRateHz / 1000} kHz",
            Color(0x2A1ED760),
            Color(0xFF1ED760),
        )
        isDaemonRunning && bridgePhase == "WAITING_FOR_MIC" -> Triple(
            "ARMED · WAIT MIC",
            Color(0x2A56CCF2),
            Color(0xFF81D4FA),
        )
        isDaemonRunning && (bridgePhase == "ERROR" || bridgePhase == "HAL_ERROR" || !lastError.isNullOrBlank()) -> Triple(
            "HAL ERROR",
            Color(0x2AFF6B6B),
            Color(0xFFFF8A8A),
        )
        isDaemonRunning -> Triple(
            "STANDBY v$daemonVersion",
            Color(0x2AFFB74D),
            Color(0xFFFFCA7A),
        )
        isFoxygenInstalled && isAxInstalled -> Triple(
            "FOXYGEN / AX READY",
            Color(0x2A64B5F6),
            Color(0xFF90CAF9),
        )
        isFoxygenInstalled -> Triple(
            "FOXYGEN READY",
            Color(0x2A64B5F6),
            Color(0xFF90CAF9),
        )
        isAxInstalled -> Triple(
            "AXMANAGER READY",
            Color(0x2A64B5F6),
            Color(0xFF90CAF9),
        )
        else -> Triple(
            "OFFLINE",
            Color(0x22FFFFFF),
            Color(0xFFB3B3B3),
        )
    }

    val managerButtonLabel = when {
        isFoxygenInstalled -> "Open fOxygen"
        isAxInstalled -> "Open AxManager"
        else -> "fOxygen / Ax"
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF161A24))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppPalette.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = "AudioMicBridge",
                    tint = AppPalette,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "CODM & fOxygen Mic Bridge v3.5",
                    color = Color.White,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
                Text(
                    text = "$featureCount engine vars · Non-Root UID 2000 · Relay :$translatorRelayPort · Pro DSP",
                    color = Color(0xFFA0A8B8),
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                )
            }
            Surface(
                color = badgeBg,
                shape = RoundedCornerShape(999.dp),
                border = BorderStroke(1.dp, badgeFg.copy(alpha = 0.45f)),
            ) {
                Text(
                    text = badgeLabel,
                    color = badgeFg,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                )
            }
        }

        // Live Telemetry Banner & Stats Strip
        Surface(
            color = if (isDaemonRunning && (micInUse || manualOverride)) Color(0x221ED760) else Color(0xFF11141D),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                1.dp,
                if (isDaemonRunning && (micInUse || manualOverride)) AppPalette.copy(alpha = 0.55f) else Color(0xFF282E3D),
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = if (micInUse || manualOverride) Icons.Default.Mic else Icons.Default.SportsEsports,
                        contentDescription = "Microphone Consumer Telemetry",
                        tint = if (isDaemonRunning && (micInUse || manualOverride)) AppPalette else Color(0xFF8C94A6),
                        modifier = Modifier.size(18.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        val teleTitle = when {
                            !isDaemonRunning -> "Bridge daemon offline ($ipcHost:$ipcPort)"
                            manualOverride && manualTargetPkg.isNotBlank() && isLiveRoutingPhase ->
                                "Manual Routing -> ${manualTargetLabel.ifBlank { manualTargetPkg }}"
                            isLiveRoutingPhase && manualOverride ->
                                "Manual Routing Active (${sampleRateHz / 1000} kHz)"
                            micInUse && isLiveRoutingPhase ->
                                "Live Routing -> ${activeMicLabel ?: activeMicPkg ?: "Active Mic App"}"
                            micInUse ->
                                "Mic Active: ${activeMicLabel ?: activeMicPkg ?: "External App"}"
                            isRoutingEnabled && autoOnMic ->
                                "Armed (${targetMode.uppercase()}) · KeepAlive=${if (keepAliveSilence) "ON" else "OFF"}"
                            else -> "Standby — open CODM voice chat or use Manual Connect"
                        }
                        val teleSub = when {
                            !isDaemonRunning ->
                                "Install ${AxModulePackager.MODULE_ZIP_FILENAME} in ${installedManagerLabel ?: "fOxygen / AxManager"} or tap Manual Connect"
                            micInUse ->
                                listOfNotNull(
                                    activeMicPkg,
                                    activeMicSource,
                                    activeInputDevice.ifBlank { null },
                                ).joinToString(" · ")
                            manualOverride && manualTargetPkg.isNotBlank() ->
                                "Pinned: $manualTargetPkg · Direct / Watchdog active"
                            else ->
                                "Frames: $framesPumped · KeepAlive: $silenceFrames · Rebuilds: $policyRebuilds · Up: ${uptimeSec}s"
                        }
                        Text(
                            text = teleTitle,
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = teleSub,
                            color = Color(0xFF9EA6B8),
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 4 Live VU / Telemetry Bars
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BridgeVuBar("Music", musicRms, AppPalette, Modifier.weight(1f))
                    BridgeVuBar("Mic", micRms, Color(0xFF81D4FA), Modifier.weight(1f))
                    BridgeVuBar("Out", outPeak, Color(0xFFFFD54F), Modifier.weight(1f))
                    BridgeVuBar("Duck", (duckPct / 100f).coerceIn(0f, 1f), Color(0xFFFF8A65), Modifier.weight(1f))
                }

                // Dual Live Status Pills: Audio Outputting? + Privilege/Relay + Probe Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = if (actualOutputActive) Color(0x281ED760) else Color(0x24FFB74D),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(
                            1.dp,
                            if (actualOutputActive) AppPalette.copy(alpha = 0.55f) else Color(0x55FFB74D),
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = "Output: $outputHealthLabel",
                            color = if (actualOutputActive) Color(0xFF9DF0BD) else Color(0xFFFFD580),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                    Surface(
                        color = Color(0xFF1A2233),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFF2D374F)),
                    ) {
                        Text(
                            text = if (executionPrivilege.contains("2000")) "UID 2000 Non-Root"
                            else if (executionPrivilege.contains("ROOT")) "UID 0 Root"
                            else "In-App Probe",
                            color = Color(0xFF90CAF9),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                }

                if (translatorRelayActive) {
                    Text(
                        text = "Teammate Translator Relay :$translatorRelayPort ACTIVE · $translatorClientCount client(s)" +
                            if (teammateCaptureActive) " · Streaming CODM/VoIP voice" else " · Standby",
                        color = Color(0xFF81D4FA),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Text(
                    text = "HAL ${if (sampleRateHz > 0) "${sampleRateHz / 1000} kHz" else "--"}" +
                        (if (consumerSampleRateHz > 0) " (Game ${consumerSampleRateHz / 1000} kHz)" else "") +
                        " · Frames $framesPumped · KeepAlive $silenceFrames · Rebuilds $policyRebuilds · Underruns $underrunCount",
                    color = Color(0xFF8892A6),
                    fontSize = 10.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            MicBridgeController.probeAudioNow(context)
                            Toast.makeText(context, "Probing active mic apps & real audio output…", Toast.LENGTH_SHORT).show()
                        },
                        border = BorderStroke(1.dp, Color(0xFF33415C)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("mic_bridge_probe_audio_button"),
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = "Probe live audio", modifier = Modifier.size(16.dp), tint = Color(0xFF81D4FA))
                        Spacer(Modifier.width(5.dp))
                        Text("Probe Audio Now", color = Color(0xFFDCE7FF), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(
                        onClick = {
                            val cmd = MicBridgeController.buildNonRootAdbCommand()
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Non-Root ADB Setup", cmd))
                            Toast.makeText(context, "Copied Non-Root ADB / UID 2000 start command!", Toast.LENGTH_SHORT).show()
                        },
                        border = BorderStroke(1.dp, Color(0xFF33415C)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("mic_bridge_nonroot_cmd_button"),
                    ) {
                        Icon(Icons.Default.Terminal, contentDescription = "Copy non-root setup command", modifier = Modifier.size(16.dp), tint = Color(0xFF8EE9C0))
                        Spacer(Modifier.width(5.dp))
                        Text("Non-Root Cmd", color = Color(0xFF8EE9C0), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // 5 Named Presets
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "One-Tap Gaming & Voice Presets",
                color = Color(0xFFD0D6E0),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val presetList = listOf(
                    "codm" to "CODM Balanced",
                    "codm_loud" to "CODM Loud",
                    "voice_priority" to "Voice Priority",
                    "music_blast" to "Music Blast",
                    "comms" to "Discord / Calls",
                )
                presetList.forEach { (id, label) ->
                    val selected = preset == id
                    FilterChip(
                        selected = selected,
                        onClick = {
                            MicBridgeController.applyNamedPreset(context, id)
                            Toast.makeText(context, "Applied $label preset", Toast.LENGTH_SHORT).show()
                        },
                        label = {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Color(0x2EFFD54F),
                            selectedLabelColor = Color(0xFFFFE57F),
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("mic_bridge_preset_$id"),
                    )
                }
            }
        }

        // Module ZIP Export + Manager Launcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                enabled = !isExportingZip,
                onClick = {
                    isExportingZip = true
                    scope.launch {
                        AxModulePackager.exportModuleZipToDownloads(context)
                            .onSuccess { exported ->
                                lastExportedPath = exported.displayPath
                                lastExportedUri = exported.contentUri
                                val targetApp = installedManagerLabel ?: "fOxygen / AxManager"
                                Toast.makeText(
                                    context,
                                    "Saved ${exported.fileName} (${exported.byteSize / 1024} KB). Flash in $targetApp.",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                            .onFailure { err ->
                                Toast.makeText(
                                    context,
                                    "Failed to export module ZIP: ${err.message}",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        isExportingZip = false
                    }
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppPalette,
                    contentColor = Color.Black,
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1.25f)
                    .heightIn(min = 48.dp)
                    .testTag("download_ax_bridge_zip_button"),
            ) {
                if (isExportingZip) {
                    CircularProgressIndicator(
                        color = Color.Black,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = "Download v3.5 CODM Module ZIP",
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isExportingZip) "Packing…" else "Download v3.5 (.ZIP)",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            OutlinedButton(
                onClick = {
                    val opened = AxModulePackager.openPreferredManager(context)
                    if (!opened) {
                        Toast.makeText(
                            context,
                            "fOxygen (${AxModulePackager.FOXYGEN_PACKAGE}) or AxManager (${AxModulePackager.AX_MANAGER_PACKAGE}) not found.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                },
                border = BorderStroke(1.dp, Color(0xFF343B4D)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("open_ax_manager_button"),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Open Manager",
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(managerButtonLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        if (isFoxygenInstalled && isAxInstalled) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { AxModulePackager.openFoxygen(context) },
                    border = BorderStroke(1.dp, Color(0xFF343B4D)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF90CAF9)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("open_foxygen_button"),
                ) {
                    Text("fOxygen", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { AxModulePackager.openAxManager(context) },
                    border = BorderStroke(1.dp, Color(0xFF343B4D)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFC5CAE9)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("open_axeron_secondary_button"),
                ) {
                    Text("AxManager", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        lastExportedPath?.let { savedPath ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Saved $savedPath — flash in ${installedManagerLabel ?: "fOxygen / AxManager"} -> Plugins.",
                    color = Color(0xFF8EE9C0),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.weight(1f),
                )
                lastExportedUri?.let { zipUri ->
                    IconButton(
                        onClick = { AxModulePackager.shareModuleZip(context, zipUri) },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("share_ax_bridge_zip_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = "Share module ZIP",
                            tint = AppPalette,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        // Manual Connect & Target App Selector Card
        Surface(
            color = Color(0xFF121622),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, if (manualOverride) AppPalette.copy(alpha = 0.55f) else Color(0xFF282F42)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { showManualConnect = !showManualConnect },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = "Manual Connect and App Selector",
                        tint = Color(0xFF90CAF9),
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Manual Connect & Target App Selector",
                            color = Color.White,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (manualTargetPkg.isNotBlank()) {
                                "Pinned: ${manualTargetLabel.ifBlank { manualTargetPkg }} · $ipcHost:$ipcPort"
                            } else {
                                "Pick CODM/Discord/any app manually if auto-connect misses"
                            },
                            color = Color(0xFF9EA8BC),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = if (showManualConnect) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showManualConnect) "Collapse manual connect" else "Expand manual connect",
                        tint = Color.White,
                    )
                }

                // Quick Target Pick + Select Installed App Dialog Trigger
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            MicBridgeController.loadSelectableApps(context)
                            showAppPickerDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF23304A),
                            contentColor = Color.White,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("mic_bridge_pick_app_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Apps,
                            contentDescription = "Choose installed app",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Select App…", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    Button(
                        onClick = {
                            val chosenPkg = customPkgInput.trim().ifBlank { manualTargetPkg }
                            val portNum = portInput.toIntOrNull() ?: ipcPort
                            MicBridgeController.manualConnect(
                                context = context,
                                targetPkg = chosenPkg,
                                targetLabel = manualTargetLabel.ifBlank { chosenPkg },
                                host = hostInput,
                                port = portNum,
                            )
                            Toast.makeText(
                                context,
                                "Manual connect dispatched (${chosenPkg.ifBlank { "Global Force-Route" }})",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1DB954),
                            contentColor = Color.Black,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("mic_bridge_manual_connect_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = "Manual connect and force route",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Manual Connect", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                    }
                }

                // Quick Target Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val quickApps = listOf(
                        "com.activision.callofduty.shooter" to "CODM Global",
                        "com.garena.game.codm" to "CODM Garena",
                        "com.tencent.ig" to "PUBG Mobile",
                        "com.discord" to "Discord",
                    )
                    quickApps.forEach { (pkg, lbl) ->
                        val selected = manualOverride && manualTargetPkg == pkg
                        FilterChip(
                            selected = selected,
                            onClick = {
                                customPkgInput = pkg
                                MicBridgeController.manualConnect(context, pkg, lbl)
                                Toast.makeText(context, "Bound bridge manually to $lbl", Toast.LENGTH_SHORT).show()
                            },
                            label = { Text(lbl, fontSize = 11.sp) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("mic_bridge_quick_app_${pkg.substringAfterLast('.')}"),
                        )
                    }
                }

                AnimatedVisibility(visible = showManualConnect) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = customPkgInput,
                            onValueChange = { customPkgInput = it },
                            singleLine = true,
                            label = { Text("Custom Target App Package (blank = force global route)", fontSize = 11.sp) },
                            placeholder = { Text("com.activision.callofduty.shooter", fontSize = 11.sp) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mic_bridge_custom_pkg_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AppPalette,
                                unfocusedBorderColor = Color(0xFF343B4D),
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                            ),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = hostInput,
                                onValueChange = { hostInput = it },
                                singleLine = true,
                                label = { Text("IPC Host", fontSize = 11.sp) },
                                modifier = Modifier
                                    .weight(1.4f)
                                    .testTag("mic_bridge_ipc_host_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AppPalette,
                                    unfocusedBorderColor = Color(0xFF343B4D),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                ),
                            )
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                label = { Text("Port", fontSize = 11.sp) },
                                modifier = Modifier
                                    .weight(0.8f)
                                    .testTag("mic_bridge_ipc_port_input"),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AppPalette,
                                    unfocusedBorderColor = Color(0xFF343B4D),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                ),
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val cmd = MicBridgeController.buildManualShellCommand()
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("fOxygen Start Command", cmd))
                                    Toast.makeText(context, "Copied fOxygen manual start command!", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFF343B4D)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mic_bridge_copy_shell_cmd_button"),
                            ) {
                                Icon(Icons.Default.Terminal, contentDescription = "Copy start command", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Copy Shell Cmd", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = {
                                    MicBridgeController.setManualOverride(false)
                                    MicBridgeController.setTargetMode("codm")
                                    Toast.makeText(context, "Switched back to automatic CODM detection", Toast.LENGTH_SHORT).show()
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, Color(0xFF343B4D)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("mic_bridge_clear_manual_override_button"),
                            ) {
                                Text("Reset to Auto", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = Color(0xFF272B38))

        // Core Arm & Routing Controls
        BridgeSwitchRow(
            title = "Arm Music-to-Mic Bridge",
            subtitle = if (isDaemonRunning) {
                if (autoOnMic) "Routes SpotUI live whenever target app opens mic"
                else "Direct mode: continuously injecting into system mic"
            } else {
                "Flash & enable v3.5 ZIP in ${installedManagerLabel ?: "fOxygen / AxManager"}"
            },
            checked = isRoutingEnabled,
            tag = "mic_bridge_routing_switch",
            onCheckedChange = {
                MicBridgeController.setRoutingEnabled(it)
                com.music.spotui.di.SongPlayer.refreshAudioOffloadPolicy(context)
            },
        )

        BridgeSwitchRow(
            title = "Only When App Requests Mic",
            subtitle = "Zero mic lock when idle; activates when CODM or VoIP opens microphone",
            checked = autoOnMic,
            tag = "mic_bridge_auto_on_mic_switch",
            onCheckedChange = { MicBridgeController.setAutoOnMic(it) },
        )

        AnimatedVisibility(visible = autoOnMic) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Trigger Target Scope",
                    color = Color(0xFFB3BAC8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    val modes = listOf(
                        "codm" to "CODM & Games",
                        "comms" to "VoIP / Chat",
                        "hybrid" to "Hybrid Game+Chat",
                        "manual" to "Manual Pin",
                        "any" to "Any Mic App",
                    )
                    modes.forEach { (key, label) ->
                        val selected = targetMode == key
                        FilterChip(
                            selected = selected,
                            onClick = { MicBridgeController.setTargetMode(key) },
                            label = {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppPalette.copy(alpha = 0.22f),
                                selectedLabelColor = AppPalette,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("mic_bridge_target_$key"),
                        )
                    }
                }
            }
        }

        BridgeSwitchRow(
            title = "Mix Hardware Voice Mic + Music",
            subtitle = "Talk cleanly to your squad while SpotUI streams in the background",
            checked = mixRealMic,
            tag = "mic_bridge_mix_mic_switch",
            onCheckedChange = { MicBridgeController.setMixRealMic(it) },
        )

        BridgeSwitchRow(
            title = "Auto-Duck Music When Speaking",
            subtitle = "Attenuates music smoothly by ${(duckDepth * 100f).roundToInt()}% while voice is detected",
            checked = duckOnVoice,
            tag = "mic_bridge_duck_voice_switch",
            onCheckedChange = { MicBridgeController.setDuckOnVoice(it) },
        )

        BridgeSwitchRow(
            title = "Keep SpotUI Playing in Voice Chat",
            subtitle = "Ignore audio focus requests so CODM voice chat never pauses SpotUI",
            checked = keepPlayingInVoiceChat,
            tag = "mic_bridge_ignore_focus_switch",
            onCheckedChange = { MicBridgeController.setKeepPlayingInVoiceChat(context, it) },
        )

        BridgeSlider(
            label = "Music Feed Volume",
            valueLabel = "${(musicGain * 100f).roundToInt()}%",
            value = musicGain,
            range = 0f..1f,
            accent = AppPalette,
            tag = "mic_bridge_gain_slider",
            onValueChange = { MicBridgeController.setMusicGain(it) },
        )

        BridgeSlider(
            label = "Hardware Voice Mic Boost",
            valueLabel = "${(voiceMicGain * 100f).roundToInt()}%",
            value = voiceMicGain,
            range = 0f..2.5f,
            accent = Color(0xFF81D4FA),
            tag = "mic_bridge_voice_gain_slider",
            onValueChange = { MicBridgeController.setVoiceMicGain(it) },
        )

        // Pro Audio, Keep-Alive & Translator Sync (53 Engine Vars)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF11141C))
                .clickable { showProDsp = !showProDsp }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = "Pro Engine and DSP Settings",
                tint = Color(0xFFFFD54F),
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Pro Audio, Keep-Alive & Engine Vars ($featureCount)",
                color = Color.White,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = if (showProDsp) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (showProDsp) "Collapse Pro DSP" else "Expand Pro DSP",
                tint = Color.White,
            )
        }

        AnimatedVisibility(
            visible = showProDsp,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0E1119))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BridgeSwitchRow(
                    title = "Pause Silence Keep-Alive Clock",
                    subtitle = "Pumps low-level dithered frames when SpotUI pauses so mic routing never drops in CODM",
                    checked = keepAliveSilence,
                    tag = "mic_bridge_keepalive_switch",
                    onCheckedChange = { MicBridgeController.setKeepAliveSilence(it) },
                )
                BridgeSwitchRow(
                    title = "CODM VoIP Sample-Rate Priority (16 / 48 kHz)",
                    subtitle = "Matches native game voice HAL clock to avoid AudioPolicy creation rejections",
                    checked = preferVoipRate,
                    tag = "mic_bridge_voip_rate_switch",
                    onCheckedChange = { MicBridgeController.setPreferVoipRate(it) },
                )
                BridgeSwitchRow(
                    title = "Force Mono Mix Injection",
                    subtitle = "Sums stereo music cleanly into mono VoIP capture channel without phase cancellation",
                    checked = forceMonoInject,
                    tag = "mic_bridge_force_mono_switch",
                    onCheckedChange = { MicBridgeController.setForceMonoInject(it) },
                )
                BridgeSwitchRow(
                    title = "Dual-Render Local Speaker Monitor",
                    subtitle = "Keep hearing music on headphones/speakers while injecting into squad mic",
                    checked = dualRenderSpeaker,
                    tag = "mic_bridge_dual_render_switch",
                    onCheckedChange = { MicBridgeController.setDualRenderSpeaker(it) },
                )
                BridgeSwitchRow(
                    title = "Self-Healing AudioPolicy Auto-Recover",
                    subtitle = "Automatically rebuilds HAL AudioMix on AudioRecord/AudioTrack underrun or stall",
                    checked = autoRecoverPolicy,
                    tag = "mic_bridge_auto_recover_switch",
                    onCheckedChange = { MicBridgeController.setAutoRecoverPolicy(it) },
                )
                BridgeSwitchRow(
                    title = "Capture Game Audio Loopback",
                    subtitle = "Include USAGE_GAME PCM alongside SpotUI media stream when feeding virtual mix",
                    checked = captureGameAudio,
                    tag = "mic_bridge_capture_game_switch",
                    onCheckedChange = { MicBridgeController.setCaptureGameAudio(it) },
                )
                BridgeSwitchRow(
                    title = "Hardware Mic Noise Gate",
                    subtitle = "Cuts fan/breathing hum below ${micNoiseGateThreshold.roundToInt()} RMS while you aren't talking",
                    checked = micNoiseGateEnabled,
                    tag = "mic_bridge_noise_gate_switch",
                    onCheckedChange = { MicBridgeController.setMicNoiseGateEnabled(it) },
                )
                if (micNoiseGateEnabled) {
                    BridgeSlider(
                        label = "Noise Gate Threshold",
                        valueLabel = "${micNoiseGateThreshold.roundToInt()} RMS",
                        value = micNoiseGateThreshold,
                        range = 50f..2000f,
                        accent = Color(0xFF90CAF9),
                        tag = "mic_bridge_noise_gate_slider",
                        onValueChange = { MicBridgeController.setMicNoiseGateThreshold(it) },
                    )
                }
                BridgeSwitchRow(
                    title = "Voice Auto Gain Control (AGC)",
                    subtitle = "Lifts quiet whispers automatically toward balanced squad level",
                    checked = agcVoiceEnabled,
                    tag = "mic_bridge_agc_switch",
                    onCheckedChange = { MicBridgeController.setAgcVoiceEnabled(it) },
                )
                BridgeSwitchRow(
                    title = "Soft-Knee Output Limiter + TPDF Dither",
                    subtitle = "Prevents harsh clipping when shouting over high-volume music drops",
                    checked = limiterEnabled,
                    tag = "mic_bridge_limiter_switch",
                    onCheckedChange = { MicBridgeController.setLimiterEnabled(it) },
                )
                BridgeSwitchRow(
                    title = "Translator <-> Bridge Auto-Coordination",
                    subtitle = "Broadcasts active game session state directly to SpotUI Live Translator",
                    checked = translatorCoordEnabled,
                    tag = "mic_bridge_translator_coord_switch",
                    onCheckedChange = { MicBridgeController.setTranslatorCoordEnabled(it) },
                )
                BridgeSwitchRow(
                    title = "Teammate Voice Translator Relay (:$translatorRelayPort)",
                    subtitle = "Streams 16 kHz mono teammate voice from CODM/VoIP to Translator without root",
                    checked = translatorRelayEnabled,
                    tag = "mic_bridge_translator_relay_switch",
                    onCheckedChange = { MicBridgeController.setTranslatorRelayEnabled(it) },
                )
                BridgeSwitchRow(
                    title = "Verbose HAL & Watchdog Tracing",
                    subtitle = "Logs fine-grained dumpsys/HAL telemetry frames into diagnostics buffer",
                    checked = verboseHalLogs,
                    tag = "mic_bridge_verbose_logs_switch",
                    onCheckedChange = { MicBridgeController.setVerboseHalLogs(it) },
                )

                BridgeSlider(
                    label = "Auto-Duck Depth",
                    valueLabel = "${(duckDepth * 100f).roundToInt()}%",
                    value = duckDepth,
                    range = 0.10f..0.90f,
                    accent = Color(0xFFFF8A65),
                    tag = "mic_bridge_duck_depth_slider",
                    onValueChange = { MicBridgeController.setDuckDepth(it) },
                )
                BridgeSlider(
                    label = "Vocal Presence Boost",
                    valueLabel = "+${(voicePresenceBoost * 100f).roundToInt()}%",
                    value = voicePresenceBoost,
                    range = 0f..0.80f,
                    accent = Color(0xFF80CBC4),
                    tag = "mic_bridge_presence_slider",
                    onValueChange = { MicBridgeController.setVoicePresenceBoost(it) },
                )
                BridgeSlider(
                    label = "Master Virtual Mic Out Gain",
                    valueLabel = "${(masterOutGain * 100f).roundToInt()}%",
                    value = masterOutGain,
                    range = 0.10f..1.50f,
                    accent = Color(0xFFFFD54F),
                    tag = "mic_bridge_master_out_slider",
                    onValueChange = { MicBridgeController.setMasterOutGain(it) },
                )
                BridgeSlider(
                    label = "Music High-Pass Cutoff (Reduce Mud)",
                    valueLabel = if (musicHpHz <= 0) "Off" else "$musicHpHz Hz",
                    value = musicHpHz.toFloat(),
                    range = 0f..250f,
                    accent = AppPalette,
                    tag = "mic_bridge_hpf_slider",
                    onValueChange = { MicBridgeController.setMusicHpHz(it.roundToInt()) },
                )
                BridgeSlider(
                    label = "Music Low-Pass Cutoff (VoIP Polish)",
                    valueLabel = if (musicLpHz <= 0) "Full Band" else "$musicLpHz Hz",
                    value = musicLpHz.toFloat(),
                    range = 0f..16000f,
                    accent = AppPalette,
                    tag = "mic_bridge_lpf_slider",
                    onValueChange = { MicBridgeController.setMusicLpHz(it.roundToInt()) },
                )
                BridgeSlider(
                    label = "Mic Release Hold Tail",
                    valueLabel = "$micReleaseHoldMs ms",
                    value = micReleaseHoldMs.toFloat(),
                    range = 500f..8000f,
                    accent = Color(0xFFCE93D8),
                    tag = "mic_bridge_hold_ms_slider",
                    onValueChange = { MicBridgeController.setMicReleaseHoldMs(it.roundToInt()) },
                )

                Text(
                    text = "Hardware Mic Input Route Policy",
                    color = Color(0xFFB3BAC8),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "auto_headset" to "Auto Headset",
                        "builtin_mic" to "Phone Mic",
                        "sco_bt" to "Bluetooth SCO",
                        "usb_headset" to "USB DAC/Mic",
                    ).forEach { (policyKey, policyLabel) ->
                        FilterChip(
                            selected = inputDevicePolicy == policyKey,
                            onClick = { MicBridgeController.setInputDevicePolicy(policyKey) },
                            label = { Text(policyLabel, fontSize = 11.sp) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("mic_bridge_device_policy_$policyKey"),
                        )
                    }
                }
            }
        }

        // Diagnostics, Categorized Logs & 1-Tap Copy Drawer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF11141C))
                .clickable {
                    showDiagnostics = !showDiagnostics
                    MicBridgeController.refreshStatus(context, includeLogs = !showDiagnostics)
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isDaemonRunning) {
                    "Logs & HAL Diagnostics (PID $daemonPid · $bridgePhase)"
                } else if (isModuleInstalled) {
                    "Module detected · Daemon stopped (Tap to inspect)"
                } else {
                    "Logs & HAL Diagnostics"
                },
                color = Color(0xFFD0D6E0),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            IconButton(
                onClick = {
                    val copied = MicBridgeController.copyLogsToClipboard(context)
                    Toast.makeText(
                        context,
                        if (copied) "Copied full v3.0 bridge diagnostics & logs!" else "Failed to copy logs",
                        Toast.LENGTH_SHORT,
                    ).show()
                },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("mic_bridge_copy_logs_icon_btn"),
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy bridge logs",
                    tint = Color(0xFF8EE9C0),
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(
                onClick = { MicBridgeController.refreshStatus(context, includeLogs = true) },
                modifier = Modifier
                    .size(48.dp)
                    .testTag("mic_bridge_refresh_button"),
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = "Refresh Bridge Status",
                    tint = AppPalette,
                    modifier = Modifier.size(18.dp),
                )
            }
            Icon(
                imageVector = if (showDiagnostics) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (showDiagnostics) "Collapse diagnostics" else "Expand diagnostics",
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }

        AnimatedVisibility(
            visible = showDiagnostics,
            enter = expandVertically(),
            exit = shrinkVertically(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xFF0C0E14))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (realMicSilenced) {
                    Surface(
                        color = Color(0x28FFB74D),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0x55FFCA7A)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Android background mic policy silenced shell mic" +
                                (if (shellRecordOp.isNotBlank()) " ($shellRecordOp)" else "") +
                                ". Music still injects cleanly; for voice overlay run: cmd appops set com.android.shell RECORD_AUDIO allow",
                            color = Color(0xFFFFCA7A),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            lineHeight = 14.sp,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }
                lastError?.let { err ->
                    Surface(
                        color = Color(0x28FF5252),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0x55FF8A8A)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            color = Color(0xFFFF8A8A),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(8.dp),
                        )
                    }
                }

                // Log Category Filter Pills
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("ALL", "HAL", "DSP", "WATCHER", "IPC", "WARN", "ERR").forEach { cat ->
                        FilterChip(
                            selected = logFilter == cat,
                            onClick = { MicBridgeController.setLogFilter(cat) },
                            label = { Text(cat, fontSize = 10.5.sp, fontWeight = FontWeight.Bold) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("mic_bridge_log_filter_${cat.lowercase()}"),
                        )
                    }
                }

                // Log Actions Row: Copy Logs + Clear Logs + Rebuild Policy
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = {
                            val copied = MicBridgeController.copyLogsToClipboard(context)
                            Toast.makeText(
                                context,
                                if (copied) "Full diagnostics & logs copied to clipboard!" else "Clipboard unavailable",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFF1C2B25),
                            contentColor = Color(0xFF8EE9C0),
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("mic_bridge_copy_logs_button"),
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = "Copy all logs", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Copy Logs", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = { MicBridgeController.clearDaemonLogs() },
                        border = BorderStroke(1.dp, Color(0xFF2E3446)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(0.9f)
                            .heightIn(min = 48.dp)
                            .testTag("mic_bridge_clear_logs_button"),
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Clear logs", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Clear", fontSize = 11.5.sp)
                    }

                    if (isDaemonRunning) {
                        OutlinedButton(
                            onClick = {
                                MicBridgeController.restartAudioPolicy()
                                Toast.makeText(context, "Rebuilding HAL AudioPolicy…", Toast.LENGTH_SHORT).show()
                            },
                            border = BorderStroke(1.dp, AppPalette.copy(alpha = 0.55f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1.1f)
                                .heightIn(min = 48.dp)
                                .testTag("mic_bridge_rebuild_policy_button"),
                        ) {
                            Text("Rebuild HAL", color = AppPalette, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                val logBody = if (recentLogs.isEmpty()) {
                    "No daemon IPC logs ($logFilter) yet. Flash ${AxModulePackager.MODULE_ZIP_FILENAME} in fOxygen / AxManager and tap Manual Connect or arm bridge."
                } else {
                    recentLogs.takeLast(30).joinToString("\n")
                }
                Text(
                    text = logBody,
                    color = Color(0xFFC8D0DF),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 14.sp,
                    modifier = Modifier.testTag("mic_bridge_log_output"),
                )
            }
        }
    }

    if (showAppPickerDialog) {
        val filteredApps = remember(selectableApps, appSearchQuery) {
            val q = appSearchQuery.trim().lowercase()
            if (q.isEmpty()) selectableApps
            else selectableApps.filter {
                it.label.lowercase().contains(q) || it.packageName.lowercase().contains(q)
            }
        }

        AlertDialog(
            onDismissRequest = { showAppPickerDialog = false },
            containerColor = Color(0xFF151923),
            title = {
                Text(
                    text = "Select App to Bridge Mic",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = appSearchQuery,
                        onValueChange = { appSearchQuery = it },
                        singleLine = true,
                        label = { Text("Filter installed apps / games", fontSize = 11.sp) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mic_bridge_app_picker_search"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = AppPalette,
                            unfocusedBorderColor = Color(0xFF343B4D),
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                        ),
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(290.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(filteredApps, key = { it.packageName }) { app ->
                            Surface(
                                color = if (manualTargetPkg == app.packageName) AppPalette.copy(alpha = 0.20f) else Color(0xFF1C2130),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (manualTargetPkg == app.packageName) AppPalette else Color(0xFF2B3246),
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 50.dp)
                                    .clickable {
                                        customPkgInput = app.packageName
                                        MicBridgeController.manualConnect(
                                            context = context,
                                            targetPkg = app.packageName,
                                            targetLabel = app.label,
                                            host = hostInput,
                                            port = portInput.toIntOrNull() ?: ipcPort,
                                        )
                                        showAppPickerDialog = false
                                        Toast.makeText(context, "Manual route locked -> ${app.label}", Toast.LENGTH_SHORT).show()
                                    }
                                    .testTag("mic_bridge_pick_item_${app.packageName}"),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = if (app.isGame) Icons.Default.SportsEsports else Icons.Default.Mic,
                                        contentDescription = app.label,
                                        tint = if (app.isGame) Color(0xFFFFD54F) else Color(0xFF90CAF9),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.label,
                                            color = Color.White,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = app.packageName,
                                            color = Color(0xFF9EA8BC),
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (app.isGame) {
                                        Surface(
                                            color = Color(0x28FFD54F),
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text(
                                                text = "GAME",
                                                color = Color(0xFFFFD54F),
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showAppPickerDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text("Close", color = AppPalette, fontWeight = FontWeight.Bold)
                }
            },
        )
    }
}

@Composable
private fun BridgeVuBar(
    label: String,
    level: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, color = Color(0xFFA0A8B8), fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold)
            Text("${(level.coerceIn(0f, 1f) * 100f).roundToInt()}%", color = color, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
        }
        LinearProgressIndicator(
            progress = { level.coerceIn(0.02f, 1f) },
            color = color,
            trackColor = Color(0xFF1D2230),
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(CircleShape),
        )
    }
}

@Composable
private fun BridgeSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = Color(0xFF9EA6B8), fontSize = 11.sp, lineHeight = 14.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AppPalette,
                uncheckedThumbColor = Color(0xFFB3B3B3),
                uncheckedTrackColor = Color(0xFF333333),
            ),
        )
    }
}

@Composable
private fun BridgeSlider(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    tag: String,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            Text(valueLabel, color = accent, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = Color(0xFF2D3242),
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag),
        )
    }
}
