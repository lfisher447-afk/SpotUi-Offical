package com.music.spotui.echo.audio

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn as MediaOptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import com.music.spotui.di.SongPlayer
import com.music.spotui.echo.theme.NothingCard
import com.music.spotui.echo.theme.NothingPillButton
import com.music.spotui.echo.theme.NothingStatusPill
import com.music.spotui.echo.theme.NothingTokens
import echo.music.dsp.core.BiquadFilter
import echo.music.dsp.core.models.FilterType
import echo.music.dsp.core.models.ParametricEQ
import echo.music.dsp.core.models.ParametricEQBand
import echo.music.dsp.core.models.SavedEQProfile
import echo.music.dsp.core.parser.ParametricEQParser
import echo.music.usbaudio.DacDeviceState
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

@Composable
fun BitPerfectBadge(
    isBitPerfect: Boolean,
    label: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = if (isBitPerfect) Color(0xFFF59E0B).copy(alpha = 0.20f) else MaterialTheme.colorScheme.surfaceContainerHighest,
        border = BorderStroke(1.dp, if (isBitPerfect) Color(0xFFF59E0B) else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                Icons.Rounded.Usb,
                contentDescription = null,
                tint = if (isBitPerfect) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                fontFamily = NothingTokens.JetBrainsMonoFont,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = if (isBitPerfect) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@MediaOptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioLabScreen(
    onBack: () -> Unit,
    onOpenAxionEq: () -> Unit,
    onOpenTransitions: () -> Unit,
) {
    val context = LocalContext.current
    val dspState by EchoAudioEngineHolder.dspController.state.collectAsStateWithLifecycle()
    val usbManager = remember { EchoAudioEngineHolder.usbDac(context) }
    val dacState by usbManager.state.collectAsStateWithLifecycle()
    val btRoute by BluetoothAudioTracker.route.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        BluetoothAudioTracker.refresh(context)
        usbManager.scanExistingDevices()
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Echo Audio Lab") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("audio_lab_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            BluetoothAudioTracker.refresh(context)
                            usbManager.scanExistingDevices()
                        },
                        modifier = Modifier.testTag("audio_lab_refresh_dac"),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh Audio Route")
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
            // Live Signal Path Card
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("LIVE SIGNAL PATH", fontFamily = NothingTokens.DotMatrixFont, fontSize = 14.sp)
                            BitPerfectBadge(
                                isBitPerfect = dacState is DacDeviceState.Connected,
                                label = when (val d = dacState) {
                                    is DacDeviceState.Connected -> "BIT-PERFECT • ${d.activeFormat.label}"
                                    is DacDeviceState.PermissionRequired -> "USB DAC • TAP TO GRANT"
                                    else -> "${btRoute.routeType} • ${btRoute.sampleRateHz / 1000} kHz"
                                },
                            )
                        }
                        SignalPathStep("1. Source", "${SongPlayer.currentSource} ${SongPlayer.currentQuality}".trim())
                        SignalPathStep("2. Parametric EQ", if (dspState.eqEnabled) "ACTIVE (${dspState.currentEq.bands.count { it.enabled }} bands)" else "BYPASSED")
                        SignalPathStep("3. Stereo & Spatial", buildString {
                            if (dspState.stereoWidenerEnabled) append("Width ${(dspState.stereoWidth * 100).toInt()}% ")
                            if (dspState.spatialReverbEnabled) append("Reverb ${(dspState.reverbWetMix * 100).toInt()}% ")
                            if (dspState.orbit8DEnabled) append("8D Orbit ")
                            if (isEmpty()) append("DIRECT PASS-THROUGH")
                        })
                        SignalPathStep("4. Peak Limiter", if (dspState.limiterEnabled) "PROTECTED (${"%.1f".format(dspState.gainReductionDb)} dB GR)" else "OFF")
                        SignalPathStep("5. Output Device", btRoute.deviceName)

                        if (dacState is DacDeviceState.PermissionRequired) {
                            val req = dacState as DacDeviceState.PermissionRequired
                            NothingPillButton(
                                text = "Grant USB DAC Access (${req.name})",
                                onClick = { usbManager.requestPermission(req.device) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            // Quick launch cards
            item {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        onClick = onOpenAxionEq,
                        modifier = Modifier.weight(1f).testTag("open_axion_eq_btn"),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.Equalizer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Axion & Parametric EQ", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Circular dial, 10-band PEQ & AutoEQ import", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Surface(
                        onClick = onOpenTransitions,
                        modifier = Modifier.weight(1f).testTag("open_transitions_btn"),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.35f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Rounded.AutoGraph, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                            Text("Mix (Beta) & Sleep", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text("Smart Crossmix, Camelot BPM & SponsorBlock", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Stereo Widener controls
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("Mid/Side Stereo Widener", fontWeight = FontWeight.Bold)
                                Text("Expand soundstage width (${(dspState.stereoWidth * 100).toInt()}%)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = dspState.stereoWidenerEnabled,
                                onCheckedChange = { EchoAudioEngineHolder.dspController.setStereoWidener(it, dspState.stereoWidth) },
                            )
                        }
                        Slider(
                            value = dspState.stereoWidth,
                            onValueChange = { EchoAudioEngineHolder.dspController.setStereoWidener(dspState.stereoWidenerEnabled, it) },
                            valueRange = 0f..2f,
                        )
                    }
                }
            }

            // Spatial Reverb & 8D Orbit controls
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column {
                                Text("Spatial Room Reverb", fontWeight = FontWeight.Bold)
                                Text("Acoustic hall reflections (${(dspState.reverbWetMix * 100).toInt()}% wet)", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = dspState.spatialReverbEnabled,
                                onCheckedChange = {
                                    EchoAudioEngineHolder.dspController.setSpatialReverb(it, dspState.reverbWetMix, dspState.reverbRoomSize, dspState.orbit8DEnabled)
                                },
                            )
                        }
                        Slider(
                            value = dspState.reverbWetMix,
                            onValueChange = {
                                EchoAudioEngineHolder.dspController.setSpatialReverb(dspState.spatialReverbEnabled, it, dspState.reverbRoomSize, dspState.orbit8DEnabled)
                            },
                            valueRange = 0f..0.75f,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("8D Orbital Surround Panning", fontWeight = FontWeight.Medium)
                            Switch(
                                checked = dspState.orbit8DEnabled,
                                onCheckedChange = {
                                    EchoAudioEngineHolder.dspController.setSpatialReverb(dspState.spatialReverbEnabled, dspState.reverbWetMix, dspState.reverbRoomSize, it)
                                },
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Transparent Peak Limiter (Anti-Clip)", fontWeight = FontWeight.Medium)
                            Switch(
                                checked = dspState.limiterEnabled,
                                onCheckedChange = { EchoAudioEngineHolder.dspController.setLimiterEnabled(it) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SignalPathStep(stage: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(stage, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@MediaOptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AxionEqScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val repo = remember { EchoAudioEngineHolder.eqRepository(context) }
    val profiles by repo.profiles.collectAsStateWithLifecycle()
    val activeProfileId by repo.activeProfileId.collectAsStateWithLifecycle()
    val dspState by EchoAudioEngineHolder.dspController.state.collectAsStateWithLifecycle()

    var workingEq by remember(dspState.currentEq) {
        mutableStateOf(
            if (dspState.currentEq.bands.isNotEmpty()) dspState.currentEq
            else repo.getActiveProfile()?.eq ?: echo.music.dsp.data.EQProfileRepository.builtInProfiles().first().eq,
        )
    }
    var bassOrb by remember { mutableFloatStateOf(0f) }
    var trebleOrb by remember { mutableFloatStateOf(0f) }
    var showAutoEqSheet by remember { mutableStateOf(false) }
    var showSaveDialog by remember { mutableStateOf(false) }
    var saveName by remember { mutableStateOf("") }

    val applyEq: (ParametricEQ) -> Unit = { eq ->
        workingEq = eq
        EchoAudioEngineHolder.dspController.applyParametricEQ(eq)
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val parsed = context.contentResolver.openInputStream(uri)?.use { ParametricEQParser.parseFile(it) }?.getOrNull()
            if (parsed != null && parsed.bands.isNotEmpty()) {
                val prof = SavedEQProfile(
                    id = "autoeq_${System.currentTimeMillis()}",
                    name = "Imported AutoEQ",
                    description = "${parsed.bands.size} bands • Preamp ${"%.1f".format(parsed.preamp)} dB",
                    eq = parsed,
                )
                repo.saveProfile(prof)
                repo.setActiveProfile(prof.id)
                EchoAudioEngineHolder.dspController.setEqEnabled(true)
                applyEq(parsed)
                Toast.makeText(context, "Imported AutoEQ (${parsed.bands.size} bands)", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not parse ParametricEQ file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Axion & Parametric EQ") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("axion_eq_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showAutoEqSheet = true }, modifier = Modifier.testTag("autoeq_import_btn")) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = "Import AutoEQ")
                    }
                    IconButton(onClick = { showSaveDialog = true }, modifier = Modifier.testTag("eq_save_profile_btn")) {
                        Icon(Icons.Rounded.Save, contentDescription = "Save Profile")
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
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text("Master Parametric DSP", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text("Preamp ${"%.1f".format(workingEq.preamp)} dB • ${workingEq.bands.size} IIR Biquad Filters", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = dspState.eqEnabled,
                        onCheckedChange = { EchoAudioEngineHolder.dspController.setEqEnabled(it) },
                        modifier = Modifier.testTag("axion_eq_master_switch"),
                    )
                }
            }

            // Preset chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(profiles, key = { it.id }) { prof ->
                        FilterChip(
                            selected = prof.id == activeProfileId,
                            onClick = {
                                repo.setActiveProfile(prof.id)
                                EchoAudioEngineHolder.dspController.setEqEnabled(true)
                                applyEq(prof.eq)
                            },
                            label = { Text(prof.name) },
                        )
                    }
                }
            }

            // Live Frequency Response Curve Canvas
            item {
                FrequencyResponseCanvas(eq = workingEq, enabled = dspState.eqEnabled)
            }

            // Axion Circular Orbital EQ Control (Bass X / Treble Y)
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("AXION ORBITAL TONE PAD", fontFamily = NothingTokens.DotMatrixFont, fontSize = 13.sp)
                        CircularEqControl(
                            xValue = bassOrb,
                            yValue = trebleOrb,
                            onChange = { nx, ny ->
                                bassOrb = nx
                                trebleOrb = ny
                                val updatedBands = workingEq.bands.map { b ->
                                    when {
                                        b.frequency <= 180.0 -> b.copy(gain = (nx * 8.0).coerceIn(-12.0, 12.0))
                                        b.frequency >= 4000.0 -> b.copy(gain = (ny * 8.0).coerceIn(-12.0, 12.0))
                                        else -> b
                                    }
                                }
                                EchoAudioEngineHolder.dspController.setEqEnabled(true)
                                applyEq(workingEq.copy(bands = updatedBands))
                            },
                        )
                        Text(
                            "Bass: ${"%+.1f".format(bassOrb * 8f)} dB  •  Treble Air: ${"%+.1f".format(trebleOrb * 8f)} dB",
                            fontFamily = NothingTokens.JetBrainsMonoFont,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // Preamp slider
            item {
                Column {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Preamp Gain", fontWeight = FontWeight.SemiBold)
                        Text("${"%+.1f".format(workingEq.preamp)} dB", fontFamily = NothingTokens.JetBrainsMonoFont)
                    }
                    Slider(
                        value = workingEq.preamp.toFloat(),
                        onValueChange = { applyEq(workingEq.copy(preamp = it.toDouble())) },
                        valueRange = -12f..12f,
                    )
                }
            }

            // Band sliders
            items(workingEq.bands.indices.toList()) { idx ->
                val band = workingEq.bands[idx]
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        val freqLabel = if (band.frequency >= 1000.0) "${"%.1f".format(band.frequency / 1000.0)} kHz" else "${band.frequency.toInt()} Hz"
                        Text("$freqLabel (${band.filterType.name}, Q=${"%.2f".format(band.q)})", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Text("${"%+.1f".format(band.gain)} dB", fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = band.gain.toFloat(),
                        onValueChange = { newGain ->
                            val list = workingEq.bands.toMutableList()
                            list[idx] = band.copy(gain = newGain.toDouble())
                            applyEq(workingEq.copy(bands = list))
                        },
                        valueRange = -12f..12f,
                    )
                }
            }
        }
    }

    if (showAutoEqSheet) {
        var rawText by remember {
            mutableStateOf("Preamp: -4.0 dB\nFilter 1: ON LSC Fc 105 Hz Gain 4.0 dB Q 0.71\nFilter 2: ON PK Fc 2500 Hz Gain 2.5 dB Q 1.40")
        }
        ModalBottomSheet(onDismissRequest = { showAutoEqSheet = false }) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("AutoEQ / ParametricEQ Importer", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                OutlinedButton(
                    onClick = { filePicker.launch("text/*") },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Pick AutoEQ .txt File")
                }
                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    label = { Text("Or Paste EqualizerAPO Text") },
                    minLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                NothingPillButton(
                    text = "Parse & Apply AutoEQ",
                    onClick = {
                        val parsed = ParametricEQParser.parseText(rawText)
                        if (parsed.bands.isNotEmpty()) {
                            EchoAudioEngineHolder.dspController.setEqEnabled(true)
                            applyEq(parsed)
                            showAutoEqSheet = false
                            Toast.makeText(context, "Applied ${parsed.bands.size} AutoEQ bands", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save EQ Profile") },
            text = {
                OutlinedTextField(
                    value = saveName,
                    onValueChange = { saveName = it },
                    label = { Text("Profile Name (e.g. Sony WH-1000XM5)") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (saveName.isNotBlank()) {
                        val p = SavedEQProfile(
                            id = "custom_${System.currentTimeMillis()}",
                            name = saveName.trim(),
                            description = "${workingEq.bands.size} bands",
                            eq = workingEq,
                        )
                        repo.saveProfile(p)
                        repo.setActiveProfile(p.id)
                        showSaveDialog = false
                        saveName = ""
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun FrequencyResponseCanvas(eq: ParametricEQ, enabled: Boolean) {
    val lineColor = if (enabled) MaterialTheme.colorScheme.primary else Color.Gray
    val filters = remember(eq) {
        eq.bands.filter { it.enabled }.map {
            BiquadFilter.calculateCoefficients(it.filterType, 48_000.0, it.frequency, it.gain, it.q)
        }
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF0A0D14)),
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(12.dp)) {
            val midY = size.height / 2f
            drawLine(Color.White.copy(alpha = 0.14f), Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1.dp.toPx())
            val path = Path()
            val steps = 64
            for (i in 0..steps) {
                val frac = i / steps.toDouble()
                val freq = 20.0 * 1000.0.pow(frac) // 20 Hz .. 20 kHz log scale
                var db = eq.preamp
                for (f in filters) db += f.magnitudeDbAt(freq, 48_000.0)
                val x = (frac * size.width).toFloat()
                val y = (midY - (db.coerceIn(-15.0, 15.0) / 15.0) * (size.height * 0.44)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
fun CircularEqControl(
    xValue: Float,
    yValue: Float,
    onChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = MaterialTheme.colorScheme.primary
    Box(
        modifier = modifier
            .size(196.dp)
            .clip(CircleShape)
            .background(Brush.radialGradient(listOf(accent.copy(alpha = 0.18f), Color(0xFF0A0D14))))
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val r = (minOf(cx, cy) * 0.85f).coerceAtLeast(1f)
                    val dx = ((change.position.x - cx) / r).coerceIn(-1f, 1f)
                    val dy = (-(change.position.y - cy) / r).coerceIn(-1f, 1f)
                    onChange(dx, dy)
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val r = minOf(cx, cy) * 0.85f
            drawCircle(Color.White.copy(alpha = 0.12f), radius = r, center = Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
            drawCircle(Color.White.copy(alpha = 0.08f), radius = r * 0.5f, center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
            val px = cx + xValue * r
            val py = cy - yValue * r
            drawLine(accent.copy(alpha = 0.5f), Offset(cx, cy), Offset(px, py), strokeWidth = 2.dp.toPx())
            drawCircle(accent, radius = 12.dp.toPx(), center = Offset(px, py))
            drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(px, py))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransitionsSettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var mixCfg by remember { mutableStateOf(SmartCrossmixController.load(context)) }
    val activePlan by SmartCrossmixController.activePlan.collectAsStateWithLifecycle()
    val diagLogs by MixDiagLog.entries.collectAsStateWithLifecycle()
    val sleepState by EchoSleepTimer.state.collectAsStateWithLifecycle()

    val saveMix: (MixConfig) -> Unit = {
        mixCfg = it
        SmartCrossmixController.save(context, it)
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        topBar = {
            TopAppBar(
                title = { Text("Mix (Beta) & Transitions") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("transitions_back")) {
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Smart Crossmix (Beta)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text("Harmonic Camelot key & BPM-aligned DJ transitions", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = mixCfg.smartMixEnabled,
                                onCheckedChange = { saveMix(mixCfg.copy(smartMixEnabled = it)) },
                                modifier = Modifier.testTag("smart_mix_toggle"),
                            )
                        }
                        if (activePlan != null) {
                            NothingStatusPill(label = activePlan!!.summary, active = true)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(CrossmixStyle.entries) { style ->
                                FilterChip(
                                    selected = mixCfg.style == style,
                                    onClick = { saveMix(mixCfg.copy(style = style, overlapSeconds = style.defaultOverlapSec)) },
                                    label = { Text(style.label) },
                                )
                            }
                        }
                        Text("Transition Overlap: ${"%.1f".format(mixCfg.overlapSeconds)}s", fontWeight = FontWeight.Medium)
                        Slider(
                            value = mixCfg.overlapSeconds,
                            onValueChange = { saveMix(mixCfg.copy(overlapSeconds = it)) },
                            valueRange = 2f..14f,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Smooth Transition on Manual Skip", fontWeight = FontWeight.Medium)
                            Switch(
                                checked = mixCfg.smoothManualSkip,
                                onCheckedChange = { saveMix(mixCfg.copy(smoothManualSkip = it)) },
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Play Next Song That Mixes Best", fontWeight = FontWeight.Medium)
                                Text("Harmonic & BPM queue reordering", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = mixCfg.playBestMixingNext,
                                onCheckedChange = { saveMix(mixCfg.copy(playBestMixingNext = it)) },
                            )
                        }
                    }
                }
            }

            // Sleep Timer card
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text("Sleep Timer", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                        if (sleepState.active) {
                            val label = if (sleepState.pauseAtEndOfSong) "Armed: Pause at End of Track"
                            else "Remaining: ${sleepState.remainingMs / 60_000}m ${(sleepState.remainingMs / 1000) % 60}s"
                            NothingStatusPill(label = label, active = true)
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(listOf(15, 30, 45, 60)) { mins ->
                                FilterChip(
                                    selected = false,
                                    onClick = {
                                        EchoSleepTimer.startMinutes(mins) { SongPlayer.pause() }
                                        Toast.makeText(context, "Sleep timer set for $mins min", Toast.LENGTH_SHORT).show()
                                    },
                                    label = { Text("${mins}m") },
                                )
                            }
                            item {
                                FilterChip(
                                    selected = sleepState.pauseAtEndOfSong,
                                    onClick = { EchoSleepTimer.armEndOfTrack() },
                                    label = { Text("End of Track") },
                                )
                            }
                            if (sleepState.active) {
                                item {
                                    FilterChip(
                                        selected = false,
                                        onClick = { EchoSleepTimer.cancel() },
                                        label = { Text("Cancel") },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Mix Diagnostics Log
            item {
                NothingCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("MIX ENGINE DIAGNOSTICS", fontFamily = NothingTokens.DotMatrixFont, fontSize = 13.sp)
                            TextButton(onClick = { MixDiagLog.clear() }) { Text("Clear") }
                        }
                        if (diagLogs.isEmpty()) {
                            Text("No transition events logged yet.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            diagLogs.take(10).forEach { entry ->
                                Text(entry, fontFamily = NothingTokens.JetBrainsMonoFont, fontSize = 11.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
