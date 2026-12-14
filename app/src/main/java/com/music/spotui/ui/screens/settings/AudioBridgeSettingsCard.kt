package com.music.spotui.ui.screens.settings

import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
    val isRoutingEnabled by MicBridgeController.isRoutingEnabled.collectAsStateWithLifecycle()
    val autoOnMic by MicBridgeController.autoOnMic.collectAsStateWithLifecycle()
    val targetMode by MicBridgeController.targetMode.collectAsStateWithLifecycle()
    val isPolicyActive by MicBridgeController.isPolicyActive.collectAsStateWithLifecycle()
    val bridgePhase by MicBridgeController.bridgePhase.collectAsStateWithLifecycle()
    val musicGain by MicBridgeController.musicGain.collectAsStateWithLifecycle()
    val voiceMicGain by MicBridgeController.voiceMicGain.collectAsStateWithLifecycle()
    val mixRealMic by MicBridgeController.mixRealMic.collectAsStateWithLifecycle()
    val duckOnVoice by MicBridgeController.duckOnVoice.collectAsStateWithLifecycle()
    val micInUse by MicBridgeController.micInUse.collectAsStateWithLifecycle()
    val activeMicPkg by MicBridgeController.activeMicPkg.collectAsStateWithLifecycle()
    val activeMicLabel by MicBridgeController.activeMicLabel.collectAsStateWithLifecycle()
    val activeMicSource by MicBridgeController.activeMicSource.collectAsStateWithLifecycle()
    val keepPlayingInVoiceChat by MicBridgeController.keepPlayingInVoiceChat.collectAsStateWithLifecycle()
    val sampleRateHz by MicBridgeController.sampleRateHz.collectAsStateWithLifecycle()
    val daemonPid by MicBridgeController.daemonPid.collectAsStateWithLifecycle()
    val lastError by MicBridgeController.lastError.collectAsStateWithLifecycle()
    val recentLogs by MicBridgeController.recentLogs.collectAsStateWithLifecycle()

    var isExportingZip by remember { mutableStateOf(false) }
    var lastExportedPath by remember { mutableStateOf<String?>(null) }
    var lastExportedUri by remember { mutableStateOf<Uri?>(null) }
    var showDiagnostics by remember { mutableStateOf(false) }

    LaunchedEffect(showDiagnostics) {
        while (isActive) {
            MicBridgeController.refreshStatus(context, includeLogs = showDiagnostics)
            delay(2_200L)
        }
    }

    val (badgeLabel, badgeBg, badgeFg) = when {
        isDaemonRunning && bridgePhase == "ROUTING" && isPolicyActive -> Triple(
            "ROUTING · ${sampleRateHz / 1000} kHz",
            Color(0x2A1ED760),
            Color(0xFF1ED760),
        )
        isDaemonRunning && bridgePhase == "WAITING_FOR_MIC" -> Triple(
            "ARMED · WAIT MIC",
            Color(0x2A56CCF2),
            Color(0xFF81D4FA),
        )
        isDaemonRunning && !lastError.isNullOrBlank() -> Triple(
            "HAL ERROR",
            Color(0x2AFF6B6B),
            Color(0xFFFF8A8A),
        )
        isDaemonRunning -> Triple(
            "STANDBY",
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
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF181B24))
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
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AppPalette.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.GraphicEq,
                    contentDescription = "AudioMicBridge",
                    tint = AppPalette,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "CODM & fOxygen Mic Bridge v2",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "Plays music into squad mic only when CODM or an app opens microphone",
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

        // Live External Mic Consumer Telemetry Banner
        Surface(
            color = if (isDaemonRunning && micInUse) Color(0x221ED760) else Color(0xFF12151D),
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(
                1.dp,
                if (isDaemonRunning && micInUse) AppPalette.copy(alpha = 0.55f) else Color(0xFF282E3D),
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (micInUse) Icons.Default.Mic else Icons.Default.SportsEsports,
                    contentDescription = "Microphone Consumer Telemetry",
                    tint = if (isDaemonRunning && micInUse) AppPalette else Color(0xFF8C94A6),
                    modifier = Modifier.size(18.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    val teleTitle = when {
                        !isDaemonRunning -> "Bridge daemon not connected yet"
                        micInUse && bridgePhase == "ROUTING" ->
                            "Live Routing -> ${activeMicLabel ?: activeMicPkg ?: "Active Mic App"}"
                        micInUse ->
                            "Mic Active: ${activeMicLabel ?: activeMicPkg ?: "External App"}"
                        isRoutingEnabled && autoOnMic ->
                            "Armed (${targetMode.uppercase()}) · Zero mic lock held"
                        else -> "Standby — open CODM voice chat to trigger"
                    }
                    val teleSub = when {
                        !isDaemonRunning ->
                            "Install ${AxModulePackager.MODULE_ZIP_FILENAME} in ${installedManagerLabel ?: "fOxygen / AxManager"}"
                        micInUse ->
                            listOfNotNull(activeMicPkg, activeMicSource).joinToString(" · ")
                                .ifBlank { "External microphone capture session active" }
                        isRoutingEnabled && autoOnMic ->
                            "Waiting for CODM or an app to request microphone"
                        else ->
                            "Tap 1-Tap CODM Preset below to arm talk + music routing"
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
        }

        // 1-Tap CODM Talk + Music Preset Action
        Surface(
            onClick = {
                MicBridgeController.applyCodmPreset(context)
                Toast.makeText(
                    context,
                    "CODM Talk + Music armed! Music stays unlocked during squad voice chat.",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            color = Color(0x28FFD54F),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, Color(0x66FFD54F)),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .testTag("codm_preset_button"),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.SportsEsports,
                    contentDescription = "Apply CODM Talk and Music Preset",
                    tint = Color(0xFFFFD54F),
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "1-Tap CODM Talk + Music Preset",
                        color = Color(0xFFFFF3C4),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Text(
                        text = "Arms Auto-On-Mic · CODM Mode · 45% Music / 130% Voice · Ignore Focus",
                        color = Color(0xFFE6D590),
                        fontSize = 10.5.sp,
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
                                    "Saved ${exported.fileName} to Downloads (${exported.byteSize / 1024} KB). Flash in $targetApp.",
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
                        contentDescription = "Download CODM Module ZIP",
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isExportingZip) "Packing…" else "Download v2 (.ZIP)",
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
                    text = "Saved $savedPath — flash inside ${installedManagerLabel ?: "fOxygen / AxManager"} -> Plugins.",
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

        HorizontalDivider(color = Color(0xFF272B38))

        // Master Arm Switch
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = null,
                tint = if (isRoutingEnabled) AppPalette else Color(0xFF8C94A6),
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Arm Music-to-Mic Bridge", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = if (isDaemonRunning) {
                        if (autoOnMic) "Activates live only while another app uses mic"
                        else "Direct mode: continuously injecting into system mic"
                    } else {
                        "Flash & enable v2 ZIP in ${installedManagerLabel ?: "fOxygen / AxManager"}"
                    },
                    color = Color(0xFF9EA6B8),
                    fontSize = 11.sp,
                )
            }
            Switch(
                checked = isRoutingEnabled,
                onCheckedChange = { MicBridgeController.setRoutingEnabled(it) },
                modifier = Modifier.testTag("mic_bridge_routing_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AppPalette,
                    uncheckedThumbColor = Color(0xFFB3B3B3),
                    uncheckedTrackColor = Color(0xFF333333),
                ),
            )
        }

        // Auto-Activate Only When App Uses Mic
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Only When App Requests Mic", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Auto-starts when CODM or VoIP opens mic; zero mic lock when idle",
                    color = Color(0xFF9EA6B8),
                    fontSize = 11.sp,
                )
            }
            Switch(
                checked = autoOnMic,
                onCheckedChange = { MicBridgeController.setAutoOnMic(it) },
                modifier = Modifier.testTag("mic_bridge_auto_on_mic_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AppPalette,
                    uncheckedThumbColor = Color(0xFFB3B3B3),
                    uncheckedTrackColor = Color(0xFF333333),
                ),
            )
        }

        // Target Mode Filter Chips (when Auto-On-Mic enabled)
        AnimatedVisibility(visible = autoOnMic) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Trigger Target Apps",
                    color = Color(0xFFB3BAC8),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val modes = listOf(
                        "codm" to "CODM & Games",
                        "comms" to "VoIP / Chat",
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
                                    maxLines = 1,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AppPalette.copy(alpha = 0.22f),
                                selectedLabelColor = AppPalette,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("mic_bridge_target_$key"),
                        )
                    }
                }
            }
        }

        // Mix Real Mic + Auto-Duck + Ignore Audio Focus
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Mix Hardware Voice Mic + Music", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Talk simultaneously in CODM while playing SpotUI tracks",
                    color = Color(0xFF9EA6B8),
                    fontSize = 11.sp,
                )
            }
            Switch(
                checked = mixRealMic,
                onCheckedChange = { MicBridgeController.setMixRealMic(it) },
                modifier = Modifier.testTag("mic_bridge_mix_mic_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AppPalette,
                    uncheckedThumbColor = Color(0xFFB3B3B3),
                    uncheckedTrackColor = Color(0xFF333333),
                ),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Auto-Duck Music When Speaking", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Smoothly lowers music volume while your voice is detected",
                    color = Color(0xFF9EA6B8),
                    fontSize = 11.sp,
                )
            }
            Switch(
                checked = duckOnVoice,
                onCheckedChange = { MicBridgeController.setDuckOnVoice(it) },
                modifier = Modifier.testTag("mic_bridge_duck_voice_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AppPalette,
                    uncheckedThumbColor = Color(0xFFB3B3B3),
                    uncheckedTrackColor = Color(0xFF333333),
                ),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Keep SpotUI Playing in Voice Chat", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "Ignore audio focus requests so CODM voice chat doesn't pause music",
                    color = Color(0xFF9EA6B8),
                    fontSize = 11.sp,
                )
            }
            Switch(
                checked = keepPlayingInVoiceChat,
                onCheckedChange = { MicBridgeController.setKeepPlayingInVoiceChat(context, it) },
                modifier = Modifier.testTag("mic_bridge_ignore_focus_switch"),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AppPalette,
                    uncheckedThumbColor = Color(0xFFB3B3B3),
                    uncheckedTrackColor = Color(0xFF333333),
                ),
            )
        }

        // Music Feed Volume Slider
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Music Feed Volume", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "${(musicGain * 100f).roundToInt()}%",
                    color = AppPalette,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Slider(
                value = musicGain,
                onValueChange = { MicBridgeController.setMusicGain(it) },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = AppPalette,
                    activeTrackColor = AppPalette,
                    inactiveTrackColor = Color(0xFF2D3242),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mic_bridge_gain_slider"),
            )
        }

        // Hardware Voice Mic Boost Slider
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Voice Mic Boost", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    text = "${(voiceMicGain * 100f).roundToInt()}%",
                    color = Color(0xFF81D4FA),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Slider(
                value = voiceMicGain,
                onValueChange = { MicBridgeController.setVoiceMicGain(it) },
                valueRange = 0f..2f,
                colors = SliderDefaults.colors(
                    thumbColor = Color(0xFF81D4FA),
                    activeTrackColor = Color(0xFF81D4FA),
                    inactiveTrackColor = Color(0xFF2D3242),
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("mic_bridge_voice_gain_slider"),
            )
        }

        // Diagnostics & Live Log Drawer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFF12141C))
                .clickable {
                    showDiagnostics = !showDiagnostics
                    MicBridgeController.refreshStatus(context, includeLogs = !showDiagnostics)
                }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isDaemonRunning) {
                    "Daemon PID $daemonPid · Phase: $bridgePhase"
                } else if (isModuleInstalled) {
                    "Module files found · Daemon stopped"
                } else {
                    "Daemon status & HAL diagnostics"
                },
                color = Color(0xFFB3BAC8),
                fontSize = 12.sp,
                modifier = Modifier.weight(1f),
            )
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
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF0E1016))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                lastError?.let { err ->
                    Text(
                        text = err,
                        color = Color(0xFFFF8A8A),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                if (isDaemonRunning) {
                    TextButton(
                        onClick = { MicBridgeController.restartAudioPolicy() },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("mic_bridge_rebuild_policy_button"),
                    ) {
                        Text("Rebuild AudioPolicy Pipeline", color = AppPalette, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
                val logBody = if (recentLogs.isEmpty()) {
                    "No daemon IPC logs yet. Flash ${AxModulePackager.MODULE_ZIP_FILENAME} in fOxygen / AxManager and arm the bridge."
                } else {
                    recentLogs.takeLast(14).joinToString("\n")
                }
                Text(
                    text = logBody,
                    color = Color(0xFFC0C8D6),
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 14.sp,
                )
            }
        }
    }
}
